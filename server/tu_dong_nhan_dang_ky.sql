-- Tự động nhận đăng ký app khách (không cần nhân viên quét mã xác minh).
-- Bật/tắt ở web quản lý › Mã app khách (lưu store_settings.auto_link_customers = 'true'/'false').
-- Khi BẬT: lần khách mở app, nếu tài khoản chưa xác minh sẽ tự gắn vào hồ sơ khách theo số điện thoại.
-- Chạy SAU server/schema.sql. Chạy lại nhiều lần không sao.
begin;

-- Cờ bật/tắt (mặc định TẮT = vẫn cần nhân viên quét mã xác minh)
create or replace function public.auto_link_enabled() returns boolean
language sql stable security definer set search_path = public as $$
  select coalesce((select value from public.store_settings where key = 'auto_link_customers'), 'false') = 'true'
$$;
grant execute on function public.auto_link_enabled() to authenticated;
revoke all on function public.auto_link_enabled() from public, anon;

-- Tài khoản app của khách: tự gắn vào hồ sơ khách (theo SĐT) nếu shop đã bật tự động nhận.
-- Trả về bản ghi customer_accounts mới nhất (đã gắn hoặc giữ nguyên).
create or replace function public.auto_link_account(a public.customer_accounts) returns public.customer_accounts
language plpgsql security definer set search_path = public as $$
declare c public.customers;
begin
  if a.customer_id is not null then return a; end if;
  if not public.auto_link_enabled() then return a; end if;
  if coalesce(a.phone, '') = '' then return a; end if;
  -- đã có tài khoản app khác chiếm số này -> để nhân viên xử lý thủ công
  if exists (select 1 from public.customers cc
               join public.customer_accounts xx on xx.customer_id = cc.id
             where cc.phone = a.phone) then
    return a;
  end if;
  select * into c from public.customers where phone = a.phone for update;
  if not found then
    insert into public.customers (name, phone, birthday, gender)
    values (coalesce(nullif(a.full_name, ''), 'Khách ' || a.phone), a.phone, a.birthday, a.gender)
    returning * into c;
  else
    update public.customers set
      birthday = case when birthday = '' then a.birthday else birthday end,
      gender   = case when gender   = '' then a.gender   else gender   end
    where id = c.id;
  end if;
  update public.customer_accounts set customer_id = c.id, verified_at = public.now_ms(), link_code = null, link_expires = null
    where auth_id = a.auth_id;
  select * into a from public.customer_accounts where auth_id = a.auth_id;
  return a;
end $$;
revoke all on function public.auto_link_account(public.customer_accounts) from public, anon;

-- my_account: thêm bước tự động nhận đăng ký ở đầu hàm (phần còn lại giữ nguyên)
create or replace function public.my_account() returns jsonb
language plpgsql security definer set search_path = public as $$
declare a public.customer_accounts; c public.customers; v_spend bigint; t public.loyalty_tiers; n public.loyalty_tiers; v_cfg jsonb;
begin
  select * into a from public.customer_accounts where auth_id = auth.uid();
  if not found then raise exception 'Không phải tài khoản khách hàng'; end if;
  a := public.auto_link_account(a);         -- tự gắn vào hồ sơ khách nếu shop bật tự động nhận
  v_cfg := public.loyalty_cfg();
  if a.customer_id is null then
    return jsonb_build_object('phone', a.phone, 'full_name', a.full_name, 'linked', false,
                              'birthday', a.birthday, 'gender', a.gender,
                              'loyalty_enabled', coalesce((v_cfg->>'enabled')::boolean, true));
  end if;
  select * into c from public.customers where id = a.customer_id;
  v_spend := public.customer_spend(c.id, public.now_ms() + 1);
  t := public.tier_for_spend(v_spend);
  select * into n from public.loyalty_tiers where min_spend > v_spend order by min_spend limit 1;
  return jsonb_build_object(
    'phone', a.phone, 'full_name', a.full_name, 'linked', true,
    'birthday', case when c.birthday <> '' then c.birthday else a.birthday end,
    'gender', case when c.gender <> '' then c.gender else a.gender end,
    'customer', jsonb_build_object('id', c.id, 'name', c.name, 'phone', c.phone, 'points', c.points, 'since', c.created_at),
    'spend', v_spend,
    'tier', case when t.id is null then null else jsonb_build_object('name', t.name, 'multiplier', t.multiplier, 'color', t.color, 'min_spend', t.min_spend) end,
    'next_tier', case when n.id is null then null else jsonb_build_object('name', n.name, 'multiplier', n.multiplier, 'min_spend', n.min_spend) end,
    'to_next', case when n.id is null then 0 else greatest(0, n.min_spend - v_spend) end,
    'loyalty_enabled', coalesce((v_cfg->>'enabled')::boolean, true),
    'point_value', coalesce((v_cfg->>'pointValue')::bigint, 1000),
    'earn_step', coalesce((v_cfg->>'earnStep')::bigint, 100000));
end $$;
grant execute on function public.my_account() to authenticated;
revoke all on function public.my_account() from public, anon;

commit;
