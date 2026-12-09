-- Chọn hóa đơn trong danh sách Đơn hàng, lưu/xóa bản sao và đưa bản sao vào hàng chờ KiotViet.
-- Chạy một lần trong Supabase SQL Editor sau khi đã có kiotviet_transfer_copies.

alter table public.kiotviet_transfer_copies
  add column if not exists kiotviet_status text not null default 'READY';
alter table public.kiotviet_transfer_copies
  add column if not exists kiotviet_invoice_code text not null default '',
  add column if not exists kiotviet_transferred_at bigint,
  add column if not exists kiotviet_transfer_log jsonb not null default '[]'::jsonb;

create or replace function public.save_kiotviet_transfer_copy(p_order_id bigint) returns void
language plpgsql security definer set search_path = public as $$
declare v_o public.orders; v_items jsonb;
begin
  select * into v_o from public.orders where id = p_order_id;
  if not found or v_o.status <> 'COMPLETED' or v_o.payment_method not in ('Chuyển khoản', 'Tiền mặt') then return; end if;
  select coalesce(jsonb_agg(jsonb_build_object(
      'product_id', i.product_id, 'product_name', i.product_name,
      'quantity', i.quantity, 'unit_name', i.unit_name, 'unit_id', i.unit_id,
      'unit_price', i.unit_price, 'unit_cost', i.unit_cost, 'discount_share', i.discount_share,
      'lot_number', i.lot_number, 'expiry_date', i.expiry_date, 'supplier_name', i.supplier_name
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

create or replace function public.archive_kiotviet_transfer_copies_by_ids(p_order_ids bigint[]) returns integer
language plpgsql security definer set search_path = public as $$
declare v_id bigint; v_count integer := 0;
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền lưu bản sao hóa đơn'; end if;
  for v_id in
    select distinct o.id from public.orders o
    where o.id = any(coalesce(p_order_ids, '{}'::bigint[]))
      and o.status = 'COMPLETED' and o.payment_method in ('Chuyển khoản', 'Tiền mặt')
      and not exists (select 1 from public.kiotviet_transfer_copies c where c.source_order_id = o.id)
    order by o.id
  loop
    perform public.save_kiotviet_transfer_copy(v_id);
    v_count := v_count + 1;
  end loop;
  return v_count;
end $$;
revoke all on function public.archive_kiotviet_transfer_copies_by_ids(bigint[]) from public, anon;
grant execute on function public.archive_kiotviet_transfer_copies_by_ids(bigint[]) to authenticated;

create or replace function public.delete_kiotviet_transfer_copies(p_source_order_ids bigint[]) returns integer
language plpgsql security definer set search_path = public as $$
declare v_count integer;
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền xóa bản sao hóa đơn'; end if;
  delete from public.kiotviet_transfer_copies
    where source_order_id = any(coalesce(p_source_order_ids, '{}'::bigint[]));
  get diagnostics v_count = row_count;
  return v_count;
end $$;
revoke all on function public.delete_kiotviet_transfer_copies(bigint[]) from public, anon;
grant execute on function public.delete_kiotviet_transfer_copies(bigint[]) to authenticated;

create or replace function public.queue_kiotviet_transfer_copies(p_source_order_ids bigint[]) returns integer
language plpgsql security definer set search_path = public as $$
declare v_count integer;
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền chuyển hóa đơn'; end if;
  update public.kiotviet_transfer_copies set kiotviet_status = 'QUEUED'
    where source_order_id = any(coalesce(p_source_order_ids, '{}'::bigint[]))
      and status = 'COMPLETED' and kiotviet_status = 'READY';   -- hóa đơn đã chuyển (DONE) không được chuyển lại
  get diagnostics v_count = row_count;
  return v_count;
end $$;
revoke all on function public.queue_kiotviet_transfer_copies(bigint[]) from public, anon;
grant execute on function public.queue_kiotviet_transfer_copies(bigint[]) to authenticated;

-- Đưa hóa đơn đang "chờ chuyển" về "chưa chuyển" (phiên trong tiện ích bị hủy / kẹt) để chọn chuyển lại
create or replace function public.unqueue_kiotviet_transfer_copies(p_source_order_ids bigint[]) returns integer
language plpgsql security definer set search_path = public as $$
declare v_count integer;
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền chuyển hóa đơn'; end if;
  update public.kiotviet_transfer_copies
    set kiotviet_status = 'READY',
        kiotviet_transfer_log = coalesce(kiotviet_transfer_log, '[]'::jsonb) || jsonb_build_array(jsonb_build_object('at', public.now_ms(), 'result', 'UNQUEUED'))
    where source_order_id = any(coalesce(p_source_order_ids, '{}'::bigint[])) and kiotviet_status = 'QUEUED';
  get diagnostics v_count = row_count;
  return v_count;
end $$;
revoke all on function public.unqueue_kiotviet_transfer_copies(bigint[]) from public, anon;
grant execute on function public.unqueue_kiotviet_transfer_copies(bigint[]) to authenticated;

create or replace function public.record_kiotviet_transfer_result(p_source_order_id bigint, p_invoice_code text default '') returns void
language plpgsql security definer set search_path = public as $$
begin
  if not public.has_perm('import') then raise exception 'Tài khoản không có quyền ghi nhật ký KiotViet'; end if;
  update public.kiotviet_transfer_copies
    set kiotviet_status = 'DONE',
        kiotviet_invoice_code = coalesce(nullif(btrim(p_invoice_code), ''), kiotviet_invoice_code),
        kiotviet_transferred_at = public.now_ms(),
        kiotviet_transfer_log = coalesce(kiotviet_transfer_log, '[]'::jsonb) || jsonb_build_array(jsonb_build_object(
          'at', public.now_ms(), 'result', 'DONE', 'invoice_code', coalesce(nullif(btrim(p_invoice_code), ''), '')
        ))
    where source_order_id = p_source_order_id and kiotviet_status in ('QUEUED', 'READY');
  if not found then
    -- Ghi nhận lặp lại (tiện ích gửi lại kết quả) -> bỏ qua, không báo lỗi
    if exists (select 1 from public.kiotviet_transfer_copies where source_order_id = p_source_order_id and kiotviet_status = 'DONE') then return; end if;
    raise exception 'Không tìm thấy bản sao hóa đơn cần ghi nhận';
  end if;
end $$;
revoke all on function public.record_kiotviet_transfer_result(bigint, text) from public, anon;
grant execute on function public.record_kiotviet_transfer_result(bigint, text) to authenticated;

notify pgrst, 'reload schema';
