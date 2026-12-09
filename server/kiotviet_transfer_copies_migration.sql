-- Bản sao chỉ đọc các hóa đơn mới bán trên BeautyStore bằng chuyển khoản.
-- Không thêm dòng vào orders/order_items, không tác động doanh thu, kho hoặc điểm.

create table if not exists public.kiotviet_transfer_copies (
  source_order_id bigint primary key,
  code text not null,
  created_at bigint not null,
  copied_at bigint not null default public.now_ms(),
  customer_name text not null default 'Khách lẻ',
  customer_phone text not null default '',
  user_name text not null default '',
  subtotal bigint not null default 0,
  discount bigint not null default 0,
  points_used int not null default 0,
  points_earned int not null default 0,
  total bigint not null default 0,
  total_cost bigint not null default 0,
  amount_paid bigint not null default 0,
  payment_method text not null default 'Chuyển khoản',
  status text not null default 'COMPLETED',
  note text not null default '',
  items jsonb not null default '[]'::jsonb
);
create index if not exists idx_kiotviet_transfer_copies_created
  on public.kiotviet_transfer_copies (created_at desc);

alter table public.kiotviet_transfer_copies enable row level security;
drop policy if exists p_select on public.kiotviet_transfer_copies;
create policy p_select on public.kiotviet_transfer_copies
  for select to authenticated using (public.has_perm('import'));
grant select on public.kiotviet_transfer_copies to authenticated;
revoke insert, update, delete, truncate, references, trigger on public.kiotviet_transfer_copies from anon, authenticated;

create or replace function public.save_kiotviet_transfer_copy(p_order_id bigint) returns void
language plpgsql security definer set search_path = public as $$
declare
  v_o public.orders;
  v_items jsonb;
begin
  select * into v_o from public.orders where id = p_order_id;
  if not found or v_o.status <> 'COMPLETED' or v_o.payment_method <> 'Chuyển khoản' then return; end if;

  select coalesce(jsonb_agg(jsonb_build_object(
      'product_id', i.product_id, 'product_name', i.product_name,
      'quantity', i.quantity, 'unit_name', i.unit_name, 'unit_id', i.unit_id,
      'unit_price', i.unit_price, 'unit_cost', i.unit_cost, 'discount_share', i.discount_share,
      'lot_number', i.lot_number, 'expiry_date', i.expiry_date,
      'supplier_name', i.supplier_name
    ) order by i.id), '[]'::jsonb)
    into v_items from public.order_items i where i.order_id = p_order_id;

  insert into public.kiotviet_transfer_copies (
    source_order_id, code, created_at, customer_name, customer_phone, user_name,
    subtotal, discount, points_used, points_earned, total, total_cost, amount_paid,
    payment_method, status, note, items
  ) values (
    v_o.id, v_o.code, v_o.created_at, v_o.customer_name, v_o.customer_phone, v_o.user_name,
    v_o.subtotal, v_o.discount, v_o.points_used, v_o.points_earned, v_o.total, v_o.total_cost, v_o.amount_paid,
    v_o.payment_method, v_o.status, v_o.note, v_items
  ) on conflict (source_order_id) do nothing;
end $$;
revoke all on function public.save_kiotviet_transfer_copy(bigint) from public, anon, authenticated;

-- Thao tác thủ công: lưu bản sao các hóa đơn chuyển khoản trong khoảng ngày chọn.
create or replace function public.archive_kiotviet_transfer_copies(p_from bigint, p_to bigint) returns integer
language plpgsql security definer set search_path = public as $$
declare v_id bigint; v_count integer := 0;
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền lưu bản sao hóa đơn'; end if;
  if p_from is null or p_to is null or p_from > p_to then raise exception 'Khoảng ngày không hợp lệ'; end if;
  for v_id in
    select o.id from public.orders o
    where o.created_at between p_from and p_to
      and o.payment_method = 'Chuyển khoản' and o.status = 'COMPLETED'
      and not exists (select 1 from public.kiotviet_transfer_copies c where c.source_order_id = o.id)
    order by o.created_at, o.id
  loop
    perform public.save_kiotviet_transfer_copy(v_id);
    v_count := v_count + 1;
  end loop;
  return v_count;
end $$;
revoke all on function public.archive_kiotviet_transfer_copies(bigint, bigint) from public, anon;
grant execute on function public.archive_kiotviet_transfer_copies(bigint, bigint) to authenticated;

create or replace function public.sync_kiotviet_transfer_copy_status() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if new.status is distinct from old.status then
    update public.kiotviet_transfer_copies set status = new.status where source_order_id = new.id;
  end if;
  return new;
end $$;
revoke all on function public.sync_kiotviet_transfer_copy_status() from public, anon, authenticated;
drop trigger if exists trg_sync_kiotviet_transfer_copy_status on public.orders;
create trigger trg_sync_kiotviet_transfer_copy_status
  after update of status on public.orders
  for each row execute function public.sync_kiotviet_transfer_copy_status();

notify pgrst, 'reload schema';
