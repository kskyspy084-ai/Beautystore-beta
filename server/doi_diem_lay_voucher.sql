-- Đổi điểm lấy voucher giảm giá (100k / 50k / 30k) ở app khách; quét & CỘNG DỒN nhiều voucher ở web quản lý.
-- Chạy SAU server/schema.sql (đã gộp post_vouchers). Chạy lại nhiều lần không sao.
begin;

-- 1) post_vouchers giờ có thể do khách ĐỔI ĐIỂM tạo ra (không gắn bài đăng nào) --------------------
alter table public.post_vouchers alter column post_id drop not null;
alter table public.post_vouchers add column if not exists source text not null default 'POST';
alter table public.post_vouchers drop constraint if exists post_vouchers_source_check;
alter table public.post_vouchers add constraint post_vouchers_source_check check (source in ('POST', 'POINTS'));

-- 2) Danh sách voucher của khách: hiện cả voucher đổi điểm (post_id null) ---------------------------
drop function if exists public.my_post_vouchers();
create function public.my_post_vouchers()
returns table (
  id bigint, post_id bigint, code text, post_title text, discount_type text, discount_value bigint,
  min_order bigint, max_discount bigint, start_at bigint, end_at bigint, created_at bigint,
  used_at bigint, order_id bigint, voucher_mode text, source text
)
language sql stable security definer set search_path = public as $$
  select v.id, v.post_id, v.code,
         coalesce(p.title, 'Voucher ' || to_char(v.discount_value, 'FM999,999,999') || 'đ (đổi điểm)') as post_title,
         v.discount_type, v.discount_value, v.min_order, v.max_discount, v.start_at, v.end_at, v.created_at,
         v.used_at, v.order_id, v.voucher_mode, v.source
  from public.post_vouchers v
  left join public.posts p on p.id = v.post_id
  where v.auth_id = auth.uid()
  order by v.created_at desc
$$;
grant execute on function public.my_post_vouchers() to authenticated;
revoke all on function public.my_post_vouchers() from public, anon;

-- 3) Khách đổi điểm lấy voucher: 100đ→100k, 50đ→50k, 30đ→30k (1 điểm = 1.000đ, không đổi phần lẻ) ---
create or replace function public.redeem_points_voucher(p_value bigint)
returns jsonb
language plpgsql security definer set search_path = public as $$
declare
  a public.customer_accounts;
  c public.customers;
  v public.post_vouchers;
  v_cid bigint;
  v_cost int;
  v_days int;
  v_end bigint;
  n bigint := public.now_ms();
begin
  if coalesce((public.loyalty_cfg()->>'enabled')::boolean, true) = false then
    raise exception 'Chức năng tích điểm đang tắt';
  end if;
  if p_value not in (30000, 50000, 100000) then
    raise exception 'Mệnh giá voucher không hợp lệ';
  end if;

  select * into a from public.customer_accounts where auth_id = auth.uid();
  if not found or a.customer_id is null then
    raise exception 'Hãy xác minh tài khoản khách tại shop trước khi đổi voucher';
  end if;
  v_cid := a.customer_id;
  v_cost := (p_value / 1000)::int;                 -- 100k→100đ, 50k→50đ, 30k→30đ

  select * into c from public.customers where id = v_cid for update;
  if not found then raise exception 'Không tìm thấy khách hàng'; end if;
  if c.points < v_cost then
    raise exception 'Bạn đang có % điểm, cần % điểm để đổi', c.points, v_cost;
  end if;

  v_days := coalesce((public.loyalty_cfg()->>'voucherDays')::int, 30);
  v_end  := n + (case when v_days > 0 then v_days else 36500 end)::bigint * 86400000;

  insert into public.post_vouchers(
    post_id, auth_id, customer_id, code, voucher_mode, discount_type, discount_value,
    min_order, max_discount, start_at, end_at, source
  )
  values (
    null, auth.uid(), v_cid,
    'BV-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 16)),
    'PRIVATE', 'AMOUNT', p_value, 0, 0, n, v_end, 'POINTS'
  )
  returning * into v;

  update public.customers set points = points - v_cost where id = v_cid;
  perform public.log_points(v_cid, 'REDEEM_VOUCHER', -v_cost,
    'Đổi voucher ' || to_char(p_value, 'FM999,999,999') || 'đ', 'App khách', null, null);

  return jsonb_build_object('id', v.id, 'code', v.code, 'discount_value', v.discount_value,
                            'end_at', v.end_at, 'points', v_cost);
end $$;
grant execute on function public.redeem_points_voucher(bigint) to authenticated;
revoke all on function public.redeem_points_voucher(bigint) from public, anon;

-- 4) Khách HỦY voucher đổi điểm (chưa dùng, trong 3 ngày) để hoàn điểm -----------------------------
create or replace function public.cancel_points_voucher(p_id bigint)
returns void
language plpgsql security definer set search_path = public as $$
declare v public.post_vouchers; v_cost int; n bigint := public.now_ms();
begin
  select * into v from public.post_vouchers where id = p_id and auth_id = auth.uid() for update;
  if not found then raise exception 'Không tìm thấy voucher'; end if;
  if v.source <> 'POINTS' then raise exception 'Chỉ hủy được voucher đổi từ điểm'; end if;
  if v.used_at is not null then raise exception 'Voucher đã sử dụng, không thể hủy'; end if;
  if n - v.created_at > 3 * 86400000 then raise exception 'Chỉ hủy được trong 3 ngày kể từ khi đổi'; end if;

  v_cost := (v.discount_value / 1000)::int;
  delete from public.post_vouchers where id = v.id;
  update public.customers set points = points + v_cost where id = v.customer_id;
  perform public.log_points(v.customer_id, 'VOUCHER_REFUND', v_cost,
    'Hủy voucher ' || to_char(v.discount_value, 'FM999,999,999') || 'đ', 'App khách', null, null);
end $$;
grant execute on function public.cancel_points_voucher(bigint) to authenticated;
revoke all on function public.cancel_points_voucher(bigint) from public, anon;

-- 5) POS: quét & CỘNG DỒN nhiều voucher trong một hóa đơn ------------------------------------------
create or replace function public.checkout_post_vouchers(p jsonb, p_codes text[])
returns jsonb
language plpgsql security definer set search_path = public as $$
declare
  v public.post_vouchers;
  v_cid bigint := (p->>'customer_id')::bigint;
  v_subtotal bigint;
  v_sum bigint := 0;
  v_d bigint;
  v_manual bigint;
  v_order_id bigint;
  n bigint := public.now_ms();
  v_code text;
  seen text[] := '{}';
begin
  if not public.is_member() then raise exception 'Tài khoản không có quyền'; end if;
  if v_cid is null then raise exception 'Hãy chọn khách sở hữu voucher'; end if;

  select coalesce(sum((x->>'unit_price')::bigint * (x->>'quantity')::int), 0)::bigint
    into v_subtotal
    from jsonb_array_elements(coalesce(p->'lines', '[]'::jsonb)) x;

  -- khóa & kiểm tra từng voucher (bỏ mã trùng)
  foreach v_code in array p_codes loop
    v_code := upper(trim(v_code));
    if v_code = '' or v_code = any(seen) then continue; end if;
    seen := seen || v_code;

    select * into v from public.post_vouchers where code = v_code and customer_id = v_cid for update;
    if not found then
      if exists (select 1 from public.post_vouchers where code = v_code) then
        raise exception 'Voucher % thuộc về khách khác (hoặc khách chưa lưu)', v_code;
      else
        raise exception 'Không tìm thấy voucher %', v_code;
      end if;
    end if;
    if v.used_at is not null then raise exception 'Voucher % đã sử dụng', v_code; end if;
    if n < v.start_at or n > v.end_at then raise exception 'Voucher % đã hết hạn', v_code; end if;
    if v_subtotal < v.min_order then raise exception 'Voucher % cần đơn từ %đ', v_code, v.min_order; end if;

    v_d := case when v.discount_type = 'AMOUNT'
                then v.discount_value
                else floor(v_subtotal::numeric * v.discount_value / 100)::bigint end;
    if v.max_discount > 0 then v_d := least(v_d, v.max_discount); end if;
    v_sum := v_sum + v_d;
  end loop;

  v_manual := coalesce((p->>'discount')::bigint, 0);
  if v_manual > 0 and not public.has_perm('discount') then
    raise exception 'Tài khoản không có quyền giảm giá thủ công';
  end if;

  -- gọi checkout lõi với tổng giảm = giảm thủ công + tổng voucher (không vượt quá tạm tính)
  perform set_config('app.voucher_checkout', '1', true);
  v_order_id := public.checkout(jsonb_set(p, '{discount}', to_jsonb(least(v_subtotal, v_manual + v_sum)), true));
  perform set_config('app.voucher_checkout', '', true);

  update public.post_vouchers set used_at = n, order_id = v_order_id
    where customer_id = v_cid and code = any(seen) and used_at is null;

  return jsonb_build_object('order_id', v_order_id, 'voucher_discount', v_sum);
end $$;
grant execute on function public.checkout_post_vouchers(jsonb, text[]) to authenticated;
revoke all on function public.checkout_post_vouchers(jsonb, text[]) from public, anon;

commit;
