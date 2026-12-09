-- Tài khoản ngân hàng nhận tiền cho hóa đơn chuyển khoản (bán hàng chọn tài khoản khi khách chuyển khoản).
-- Cách chạy: Supabase › SQL Editor › New query › dán toàn bộ file này › Run. Chạy lại nhiều lần được, không mất dữ liệu.
-- (Nội dung này cũng đã có trong schema.sql.)

-- BEGIN tai-khoan-nhan-ck
-- Tài khoản ngân hàng nhận tiền của hóa đơn chuyển khoản: { id, bank, number, name } (danh sách cấu hình ở store_settings.bank_accounts)
alter table public.orders add column if not exists bank_account jsonb;
alter table public.kiotviet_transfer_copies add column if not exists bank_account jsonb;

-- Ghi / đổi tài khoản nhận cho hóa đơn chuyển khoản (gọi ngay sau khi thanh toán, hoặc sửa lại trong chi tiết đơn)
create or replace function public.set_order_bank(p_order_id bigint, p_bank jsonb) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not exists (select 1 from public.users where auth_id = auth.uid() and active) then
    raise exception 'Tài khoản chưa được kích hoạt hoặc không có quyền';
  end if;
  update public.orders set bank_account = nullif(p_bank, 'null'::jsonb)
    where id = p_order_id and payment_method = 'Chuyển khoản';
  if not found then raise exception 'Không tìm thấy hóa đơn chuyển khoản'; end if;
  update public.kiotviet_transfer_copies set bank_account = nullif(p_bank, 'null'::jsonb) where source_order_id = p_order_id;
end $$;
revoke all on function public.set_order_bank(bigint, jsonb) from public, anon;
grant execute on function public.set_order_bank(bigint, jsonb) to authenticated;
-- END tai-khoan-nhan-ck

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
    payment_method, status, note, items, bank_account
  ) values (
    v_o.id, v_o.code, v_o.created_at, v_o.customer_name, v_o.customer_phone, v_o.user_name,
    v_o.subtotal, v_o.discount, v_o.points_used, v_o.points_earned, v_o.total, v_o.total_cost, v_o.amount_paid,
    v_o.payment_method, v_o.status, v_o.note, v_items, v_o.bank_account
  ) on conflict (source_order_id) do nothing;
end $$;
revoke all on function public.save_kiotviet_transfer_copy(bigint) from public, anon, authenticated;

notify pgrst, 'reload schema';
