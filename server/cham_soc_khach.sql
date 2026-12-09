-- Chăm sóc khách hàng (web quản lý) + giao diện web khách do shop chọn.
-- Cách chạy: Supabase -> SQL Editor -> dán toàn bộ file -> Run. Chạy lại nhiều lần không sao.

-- ---------- 1. Nhật ký đã liên hệ khách ----------
-- kind: BIRTHDAY (ref = năm) | AFTER (hỏi thăm sau mua, ref = mã đơn) | REFILL (sắp dùng hết, ref = dòng hàng) | LAPSED (lâu chưa quay lại, ref = đơn cuối)
create table if not exists public.care_logs (
  id bigint generated always as identity primary key,
  customer_id bigint not null,
  kind text not null,
  ref text not null default '',
  note text not null default '',
  user_name text not null default '',
  created_at bigint not null default public.now_ms()
);
create index if not exists care_logs_lookup on public.care_logs (kind, customer_id, ref);
alter table public.care_logs enable row level security;
drop policy if exists p_read on public.care_logs;
create policy p_read on public.care_logs for select to authenticated using (public.is_member());

create or replace function public.care_mark(p_customer_id bigint, p_kind text, p_ref text, p_note text default '') returns void
language plpgsql security definer set search_path = public as $$
declare v_user text;
begin
  if not public.is_member() then raise exception 'Tài khoản không có quyền'; end if;
  if p_kind not in ('BIRTHDAY', 'AFTER', 'REFILL', 'LAPSED') then raise exception 'Loại chăm sóc không hợp lệ'; end if;
  select coalesce(nullif(full_name, ''), username) into v_user from public.users where auth_id = auth.uid();
  insert into public.care_logs (customer_id, kind, ref, note, user_name)
  values (p_customer_id, p_kind, coalesce(p_ref, ''), left(coalesce(p_note, ''), 500), coalesce(v_user, ''));
end $$;

-- Bỏ đánh dấu (bấm nhầm)
create or replace function public.care_unmark(p_customer_id bigint, p_kind text, p_ref text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not public.is_member() then raise exception 'Tài khoản không có quyền'; end if;
  delete from public.care_logs where customer_id = p_customer_id and kind = p_kind and ref = coalesce(p_ref, '');
end $$;

-- Số ngày khách thường dùng hết một món, đoán theo tên sản phẩm + danh mục (null = không nhắc)
create or replace function public.care_cycle_days(p_text text) returns int
language sql immutable as $$
  select case
    when t ~ '(chống nắng|chong nang|sunscreen|sun cream|spf)' then 45
    when t ~ '(bông tẩy|bong tay|cotton pad)' then 45
    when t ~ '(tẩy trang|tay trang|micellar|cleansing water|cleansing oil)' then 45
    when t ~ '(sữa rửa mặt|sua rua mat|rửa mặt|rua mat|cleanser|cleansing foam|srm)' then 60
    when t ~ '(nước hoa hồng|nuoc hoa hong|toner)' then 60
    when t ~ '(serum|tinh chất|tinh chat|ampoule|essence)' then 45
    when t ~ '(kem dưỡng|kem duong|dưỡng ẩm|duong am|moistur|cream)' then 60
    when t ~ '(dầu gội|dau goi|dầu xả|dau xa|shampoo|conditioner)' then 45
    when t ~ '(sữa tắm|sua tam|body wash|shower)' then 45
    when t ~ '(mặt nạ|mat na|mask)' then 30
    when t ~ '(kem nền|kem nen|cushion|phấn nước|phan nuoc|foundation)' then 90
    when t ~ '(^| )(son|lip)' then 120
    else null end
  from (select lower(coalesce(p_text, '')) as t) x
$$;

-- Danh sách cần chăm sóc hôm nay (giờ Việt Nam)
create or replace function public.care_lists() returns jsonb
language plpgsql stable security definer set search_path = public as $$
declare
  v_today date := (now() at time zone 'Asia/Ho_Chi_Minh')::date;
  v_now bigint := public.now_ms();
  v_day bigint := 86400000;
  v_start bigint := (extract(epoch from (v_today::timestamp at time zone 'Asia/Ho_Chi_Minh')) * 1000)::bigint;   -- 0h hôm nay
  r jsonb := '{}'::jsonb;
begin
  if not public.is_member() then raise exception 'Tài khoản không có quyền'; end if;

  -- Sinh nhật hôm nay và 3 ngày tới
  r := r || jsonb_build_object('birthday', coalesce((
    select jsonb_agg(x order by x->>'days', x->>'name') from (
      select jsonb_build_object('customer_id', c.id, 'name', c.name, 'phone', c.phone, 'birthday', c.birthday,
               'days', d.n, 'ref', extract(year from v_today)::text, 'points', c.points,
               'done', exists (select 1 from public.care_logs l where l.customer_id = c.id and l.kind = 'BIRTHDAY' and l.ref = extract(year from v_today)::text)) as x
      from public.customers c
      join generate_series(0, 3) d(n) on right(c.birthday, 5) = to_char(v_today + d.n, 'MM-DD')
      where c.birthday ~ '^\d{4}-\d{2}-\d{2}$'
      limit 200) s), '[]'::jsonb));

  -- Hỏi thăm sau khi mua: đơn từ 3 đến 7 ngày trước
  r := r || jsonb_build_object('after', coalesce((
    select jsonb_agg(x order by (x->>'at')::bigint desc) from (
      select jsonb_build_object('customer_id', c.id, 'name', c.name, 'phone', c.phone, 'ref', o.id::text,
               'order_id', o.id, 'code', o.code, 'at', o.created_at, 'total', o.total,
               'items', (select string_agg(i.product_name, ', ' order by i.id) from public.order_items i where i.order_id = o.id),
               'done', exists (select 1 from public.care_logs l where l.customer_id = c.id and l.kind = 'AFTER' and l.ref = o.id::text)) as x
      from public.orders o join public.customers c on c.id = o.customer_id
      where o.status = 'COMPLETED' and o.created_at >= v_start - 7 * v_day and o.created_at < v_start - 2 * v_day
      limit 200) s), '[]'::jsonb));

  -- Sắp dùng hết: món mua lần trước, đến hạn dùng hết trong khoảng 7 ngày trước tới 7 ngày sau, chưa mua lại
  r := r || jsonb_build_object('refill', coalesce((
    select jsonb_agg(x order by (x->>'due')::bigint) from (
      select jsonb_build_object('customer_id', c.id, 'name', c.name, 'phone', c.phone, 'ref', i.id::text,
               'product_id', i.product_id, 'product', i.product_name, 'qty', i.quantity, 'at', o.created_at,
               'due', o.created_at + z.cycle::bigint * greatest(i.quantity, 1) * v_day,
               'done', exists (select 1 from public.care_logs l where l.customer_id = c.id and l.kind = 'REFILL' and l.ref = i.id::text)) as x
      from public.order_items i
      join public.orders o on o.id = i.order_id and o.status = 'COMPLETED' and o.customer_id is not null
      join public.customers c on c.id = o.customer_id
      left join public.products p on p.id = i.product_id
      left join public.categories g on g.id = p.category_id
      cross join lateral (select public.care_cycle_days(i.product_name || ' ' || coalesce(g.name, '')) as cycle) z
      where z.cycle is not null
        and o.created_at >= v_now - 400 * v_day
        and o.created_at + z.cycle::bigint * greatest(i.quantity, 1) * v_day between v_start - 7 * v_day and v_start + 8 * v_day
        and not exists (select 1 from public.order_items i2 join public.orders o2 on o2.id = i2.order_id
                        where o2.customer_id = o.customer_id and o2.status = 'COMPLETED' and i2.product_id = i.product_id and o2.created_at > o.created_at)
      limit 300) s), '[]'::jsonb));

  -- Lâu chưa quay lại: lần mua cuối cách đây 60 ngày đến 1 năm, khách chi nhiều xếp trước
  r := r || jsonb_build_object('lapsed', coalesce((
    select jsonb_agg(x order by (x->>'spend')::bigint desc) from (
      select jsonb_build_object('customer_id', c.id, 'name', c.name, 'phone', c.phone, 'ref', s.last_id::text,
               'last_at', s.last_at, 'orders', s.n, 'spend', s.spend, 'points', c.points,
               'done', exists (select 1 from public.care_logs l where l.customer_id = c.id and l.kind = 'LAPSED' and l.ref = s.last_id::text)) as x
      from (select o.customer_id, max(o.created_at) as last_at, (array_agg(o.id order by o.created_at desc))[1] as last_id,
                   count(*) as n, sum(o.total) as spend
            from public.orders o where o.status = 'COMPLETED' and o.customer_id is not null
            group by o.customer_id) s
      join public.customers c on c.id = s.customer_id
      where s.last_at between v_now - 365 * v_day and v_now - 60 * v_day
      order by s.spend desc
      limit 150) s2), '[]'::jsonb));

  return r;
end $$;

grant execute on function public.care_mark(bigint, text, text, text) to authenticated;
grant execute on function public.care_unmark(bigint, text, text) to authenticated;
grant execute on function public.care_lists() to authenticated;

-- ---------- 2. Giao diện web khách do shop chọn ----------
-- Web quản lý lưu vào store_settings key 'web_theme'; trang khách đọc qua v_store
create or replace view public.v_store as
  select key, value from public.store_settings where key in ('store_info', 'bill', 'loyalty', 'image_server', 'web_theme');
grant select on public.v_store to anon, authenticated;

-- Kiểm tra: phải ra 3 dòng
select proname from pg_proc where proname in ('care_lists', 'care_mark', 'care_unmark') order by 1;
