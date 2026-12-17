-- ============================================================
--  PHÂN QUYỀN THEO KHO: nhân viên chỉ thao tác & xem chứng từ của kho mình
--  (tồn kho các kho vẫn xem được để xin hàng). Quản trị viên: không giới hạn.
--  Chạy SAU CÙNG (sau chi_nhanh_kho, yeu_cau_chuyen_kho, phan_quyen_kho,
--  ton_ban_theo_kho, don_hang_theo_kho). Chạy lại được.
--  Các hàm bên dưới là bản nguyên văn đang chạy, chỉ chèn thêm dòng kiểm tra kho.
-- ============================================================

-- 0) Cột kho của đơn hàng (phòng khi chưa chạy don_hang_theo_kho.sql)
alter table public.orders add column if not exists warehouse_id bigint references public.warehouses(id);

-- 1) Kho làm việc của người đăng nhập + kiểm tra được phép thao tác trên một kho
create or replace function public.my_warehouse_id() returns bigint
language sql stable security definer set search_path = public as $$
  select coalesce(
    (select u.warehouse_id from public.users u
      where u.auth_id = auth.uid() and u.active
        and exists (select 1 from public.warehouses w where w.id = u.warehouse_id and w.active)),
    (select id from public.warehouses where is_default order by id limit 1))
$$;
revoke all on function public.my_warehouse_id() from public, anon;
grant execute on function public.my_warehouse_id() to authenticated;
create or replace function public.wh_allowed(p_wh bigint) returns boolean
language sql stable security definer set search_path = public as $$
  select public.is_admin() or (p_wh is not null and p_wh = public.my_warehouse_id())
$$;
revoke all on function public.wh_allowed(bigint) from public, anon;
grant execute on function public.wh_allowed(bigint) to authenticated;

-- 2) Kiểm kê / điều chỉnh tồn: CHỈ trong 1 kho (trước đây tính trên tổng mọi kho -> làm lệch kho khác)
drop function if exists public.adjust_stock(bigint, int);
create or replace function public.adjust_stock(p_product_id bigint, p_actual int, p_warehouse_id bigint default null) returns void
language plpgsql security definer set search_path = public as $$
declare v_p public.products; v_b public.batches; v_current int; v_remove int; v_take int; v_wh bigint;
begin
  if not public.has_perm('stock') then raise exception 'Tài khoản không có quyền kiểm kê / điều chỉnh tồn kho'; end if;
  if p_actual is null or p_actual < 0 then raise exception 'Số lượng không hợp lệ'; end if;
  if not public.is_admin() and p_warehouse_id is not null and p_warehouse_id is distinct from public.my_warehouse_id() then
    raise exception 'Bạn chỉ kiểm kê được kho của mình';
  end if;
  v_wh := case when public.is_admin() then coalesce(p_warehouse_id, public.my_warehouse_id()) else public.my_warehouse_id() end;
  if v_wh is null then raise exception 'Chưa xác định được kho để kiểm kê'; end if;
  perform set_config('app.rpc', '1', true);
  select * into v_p from public.products where id = p_product_id for update;
  if not found then raise exception 'Sản phẩm không tồn tại'; end if;
  if v_p.track_expiry then raise exception 'Sản phẩm quản lý theo lô, hãy điều chỉnh từng lô'; end if;
  select coalesce(sum(quantity), 0) into v_current from public.batches
   where product_id = p_product_id and quantity > 0 and warehouse_id = v_wh;
  if p_actual > v_current then
    insert into public.batches (product_id, lot_number, quantity, initial_quantity, cost_price, warehouse_id)
    values (p_product_id, 'KK', p_actual - v_current, p_actual - v_current, v_p.cost_price, v_wh);
  elsif p_actual < v_current then
    v_remove := v_current - p_actual;
    for v_b in select * from public.batches where product_id = p_product_id and quantity > 0 and warehouse_id = v_wh
               order by (expiry_date is null), expiry_date, created_at, id for update loop
      exit when v_remove <= 0;
      v_take := least(v_remove, v_b.quantity);
      update public.batches set quantity = quantity - v_take where id = v_b.id;
      v_remove := v_remove - v_take;
    end loop;
  end if;
  -- tồn tổng = tổng mọi lô của mọi kho
  update public.products set stock = (select coalesce(sum(quantity), 0) from public.batches where product_id = p_product_id and quantity > 0)
   where id = p_product_id;
end $$;
revoke all on function public.adjust_stock(bigint, int, bigint) from public, anon;
grant execute on function public.adjust_stock(bigint, int, bigint) to authenticated;

-- 3) Hàng sắp hết hạn: nhân viên chỉ thấy lô của kho mình
create or replace function public.expiring_batches(p_until bigint)
returns table (batch_id bigint, product_id bigint, product_name text, variant text, brand text, lot_number text,
               expiry_date bigint, quantity int, cost_price bigint, sale_price bigint)
language sql stable as $$
  select b.id, b.product_id, p.name, p.variant, p.brand, b.lot_number, b.expiry_date, b.quantity, b.cost_price, p.sale_price
  from public.batches b join public.products p on p.id = b.product_id
  where b.quantity > 0 and p.active and b.expiry_date is not null and b.expiry_date <= p_until
    and (public.is_admin() or b.warehouse_id = public.my_warehouse_id())
  order by b.expiry_date, p.name
$$;

-- 4) Xem chứng từ: nhân viên chỉ thấy của kho mình (admin thấy tất cả)
drop policy if exists p_read on public.orders;
create policy p_read on public.orders for select to authenticated
  using ((select public.is_member()) and ((select public.is_admin()) or warehouse_id = (select public.my_warehouse_id())));
drop policy if exists p_read on public.order_items;
create policy p_read on public.order_items for select to authenticated
  using ((select public.is_member()) and ((select public.is_admin()) or exists (select 1 from public.orders o where o.id = order_items.order_id)));
drop policy if exists p_read on public.purchase_receipts;
create policy p_read on public.purchase_receipts for select to authenticated
  using ((select public.is_member()) and ((select public.is_admin()) or warehouse_id = (select public.my_warehouse_id())));
drop policy if exists p_read on public.purchase_items;
create policy p_read on public.purchase_items for select to authenticated
  using ((select public.is_member()) and ((select public.is_admin()) or exists (select 1 from public.purchase_receipts r where r.id = purchase_items.receipt_id)));
drop policy if exists p_read on public.stock_transfers;
create policy p_read on public.stock_transfers for select to authenticated
  using ((select public.is_member()) and ((select public.is_admin())
         or (select public.my_warehouse_id()) in (from_warehouse_id, to_warehouse_id)));
drop policy if exists p_read on public.stock_transfer_items;
create policy p_read on public.stock_transfer_items for select to authenticated
  using ((select public.is_member()) and ((select public.is_admin()) or exists (select 1 from public.stock_transfers t where t.id = stock_transfer_items.transfer_id)));
drop policy if exists p_read on public.stock_transfer_requests;
create policy p_read on public.stock_transfer_requests for select to authenticated
  using ((select public.is_member()) and ((select public.is_admin())
         or (select public.my_warehouse_id()) in (from_warehouse_id, to_warehouse_id)));
drop policy if exists p_read on public.stock_transfer_request_items;
create policy p_read on public.stock_transfer_request_items for select to authenticated
  using ((select public.is_member()) and ((select public.is_admin()) or exists (select 1 from public.stock_transfer_requests r where r.id = stock_transfer_request_items.request_id)));

-- 5) Các thao tác: bản nguyên văn + dòng kiểm tra kho
-- adjust_batch
create or replace function public.adjust_batch(p_batch_id bigint, p_actual int) returns void
language plpgsql security definer set search_path = public as $$
declare v_b public.batches;
begin
  if not public.has_perm('stock') then raise exception 'Tài khoản không có quyền kiểm kê / điều chỉnh tồn kho'; end if;
  if p_actual is null or p_actual < 0 then raise exception 'Số lượng không hợp lệ'; end if;
  perform set_config('app.rpc', '1', true);
  select * into v_b from public.batches where id = p_batch_id for update;
  if not found then raise exception 'Không tìm thấy lô hàng'; end if;
  if not public.wh_allowed(v_b.warehouse_id) then raise exception 'Lô này thuộc kho khác, bạn không được điều chỉnh'; end if;
  update public.batches set quantity = p_actual, initial_quantity = greatest(initial_quantity, p_actual) where id = p_batch_id;
  update public.products set stock = stock + (p_actual - v_b.quantity) where id = v_b.product_id;
end $$;

-- cancel_order
create or replace function public.cancel_order(p_order_id bigint, p_reason text) returns void
language plpgsql security definer set search_path = public as $$
declare v_o public.orders; v_it public.order_items; v_c public.customers; v_after int;
begin
  if not public.has_perm('orders_cancel') then raise exception 'Tài khoản không có quyền hủy hóa đơn'; end if;
  perform set_config('app.rpc', '1', true);
  select * into v_o from public.orders where id = p_order_id for update;
  if not found then raise exception 'Không tìm thấy đơn hàng'; end if;
  if not public.wh_allowed(v_o.warehouse_id) then raise exception 'Đơn này bán ở kho khác, bạn không được hủy'; end if;
  if v_o.status <> 'COMPLETED' then raise exception 'Đơn hàng đã được hủy trước đó'; end if;
  if v_o.stock_deducted then
    for v_it in select * from public.order_items where order_id = p_order_id loop
      update public.products set stock = stock + coalesce(nullif(v_it.stock_quantity, 0), v_it.quantity) where id = v_it.product_id;
      if v_it.batch_id is not null and exists (select 1 from public.batches where id = v_it.batch_id) then
        update public.batches set quantity = quantity + coalesce(nullif(v_it.stock_quantity, 0), v_it.quantity) where id = v_it.batch_id;
      else
        insert into public.batches (product_id, lot_number, expiry_date, quantity, initial_quantity, cost_price,
                                    supplier_id, supplier_name, warehouse_id)
        values (v_it.product_id, v_it.lot_number, v_it.expiry_date, v_it.quantity, v_it.quantity, v_it.unit_cost,
                v_it.supplier_id, v_it.supplier_name, v_o.warehouse_id);   -- trả hàng về đúng kho đã bán
      end if;
    end loop;
  end if;
  if v_o.customer_id is not null and (v_o.points_used <> 0 or v_o.points_earned <> 0) then
    select * into v_c from public.customers where id = v_o.customer_id for update;
    if found then
      update public.customers set points = greatest(0, points + v_o.points_used - v_o.points_earned)
        where id = v_c.id returning points into v_after;
      insert into public.point_transactions (customer_id, customer_name, type, points, balance_after, order_id, note, user_name)
      values (v_c.id, v_c.name, 'REVERSE', v_after - v_c.points, v_after, p_order_id,
              'Hủy hóa đơn ' || v_o.code || ': hoàn ' || v_o.points_used || ' điểm đã dùng, trừ ' || v_o.points_earned || ' điểm đã tích',
              coalesce((select full_name from public.users where auth_id = auth.uid()), ''));
    end if;
  end if;
  update public.orders set status = 'CANCELLED',
         note = trim(v_o.note || ' [Hủy: ' || coalesce(p_reason, '') || ']')
  where id = p_order_id;
end $$;

-- _receipt_check
create or replace function public._receipt_check(p_receipt_id bigint) returns public.purchase_receipts
language plpgsql security definer set search_path = public as $$
declare v_r public.purchase_receipts; v_me public.users; v_b record;
begin
  select * into v_me from public.users where auth_id = auth.uid() and active;
  if not found or not public.has_perm('receipts') then raise exception 'Tài khoản không có quyền nhập kho'; end if;
  select * into v_r from public.purchase_receipts where id = p_receipt_id for update;
  if not found then raise exception 'Không tìm thấy phiếu nhập'; end if;
  if not public.wh_allowed(v_r.warehouse_id) then raise exception 'Phiếu nhập này thuộc kho khác'; end if;
  if not public.is_admin() and not (v_r.user_id = v_me.id and v_r.created_at >= public.day_start(public.now_ms())) then
    raise exception 'Chỉ quản trị viên được sửa / xóa phiếu này (nhân viên chỉ sửa được phiếu của mình trong ngày)';
  end if;
  for v_b in select b.*, p.name as pname from public.batches b left join public.products p on p.id = b.product_id
             where b.receipt_id = p_receipt_id order by b.id for update of b loop
    if v_b.quantity <> v_b.initial_quantity then
      raise exception 'Hàng "%" của phiếu % đã bán / điều chỉnh (còn % / nhập %). Không sửa / xóa được phiếu này; hãy điều chỉnh tồn ở mục Sản phẩm.',
        coalesce(v_b.pname, 'sản phẩm'), v_r.code, v_b.quantity, v_b.initial_quantity;
    end if;
  end loop;
  return v_r;
end $$;

-- update_purchase_receipt
create or replace function public.update_purchase_receipt(p_receipt_id bigint, p jsonb) returns bigint
language plpgsql security definer set search_path = public as $$
declare v_old public.purchase_receipts; v_new bigint;
begin
  v_old := public._receipt_check(p_receipt_id);
  -- sửa phiếu: giữ nguyên kho của phiếu cũ (không chuyển sang kho người sửa)
  if v_old.warehouse_id is not null then p := jsonb_set(p, '{warehouse_id}', to_jsonb(v_old.warehouse_id)); end if;
  perform public._receipt_remove(p_receipt_id);
  v_new := public.receive_goods(p);
  update public.purchase_receipts
     set code = v_old.code, created_at = v_old.created_at, user_id = v_old.user_id, user_name = v_old.user_name, updated_at = public.now_ms()
   where id = v_new;
  update public.batches set receipt_code = v_old.code, created_at = v_old.created_at where receipt_id = v_new;
  perform public._apply_receipt_payment(v_new, p);
  return v_new;
end $$;

-- receive_goods
create or replace function public.receive_goods(p jsonb) returns bigint
language plpgsql security definer set search_path = public as $$
declare
  v_user public.users; v_sup public.suppliers; v_has_sup boolean := false; v_sup_name text;
  v_now bigint := public.now_ms(); v_today bigint; v_line jsonb; v_prod public.products; v_unit public.product_units;
  v_qty int; v_factor int; v_stock_qty int; v_cost bigint; v_base_cost bigint; v_exp bigint; v_total bigint := 0; v_rid bigint; v_code text; v_old int; v_new int;
begin
  select * into v_user from public.users where auth_id = auth.uid() and active;
  if not found then raise exception 'Tài khoản chưa được kích hoạt hoặc không có quyền'; end if;
  if not public.has_perm('receipts') then raise exception 'Tài khoản không có quyền nhập kho'; end if;
  if jsonb_array_length(coalesce(p->'lines', '[]'::jsonb)) = 0 then raise exception 'Phiếu nhập chưa có sản phẩm'; end if;
  perform set_config('app.rpc', '1', true);
  v_today := public.day_start(v_now);
  -- nhân viên: luôn nhập vào kho của mình
  if not public.is_admin() then p := jsonb_set(p, '{warehouse_id}', coalesce(to_jsonb(public.my_warehouse_id()), 'null'::jsonb)); end if;
  if (p->>'supplier_id') is not null then
    select * into v_sup from public.suppliers where id = (p->>'supplier_id')::bigint;
    v_has_sup := found;
  end if;
  v_sup_name := case when v_has_sup then v_sup.name else 'Không xác định' end;

  for v_line in select * from jsonb_array_elements(p->'lines') loop
    select * into v_prod from public.products where id = (v_line->>'product_id')::bigint for update;
    if not found then raise exception 'Sản phẩm không tồn tại'; end if;
    v_qty := (v_line->>'quantity')::int;
    if v_qty is null or v_qty <= 0 then raise exception 'Số lượng không hợp lệ'; end if;
    v_factor := 1; v_unit := null;
    if (v_line->>'unit_id') is not null then
      select * into v_unit from public.product_units where id = (v_line->>'unit_id')::bigint and product_id = v_prod.id and active;
      if not found then raise exception 'Đơn vị nhập không hợp lệ cho %', v_prod.name; end if;
      v_factor := v_unit.conversion_factor;
    end if;
    v_stock_qty := v_qty * v_factor;
    v_exp := (v_line->>'expiry_date')::bigint;
    if v_prod.track_expiry then
      if v_exp is null then raise exception 'Chưa nhập hạn sử dụng cho %', v_prod.name; end if;
      if v_exp < v_today then
        raise exception 'Lô % của % đã hết hạn, không thể nhập kho', coalesce(v_line->>'lot_number', ''), v_prod.name;
      end if;
    end if;
    v_total := v_total + v_qty * coalesce((v_line->>'unit_cost')::bigint, 0);
  end loop;

  v_code := public.next_code('PN', v_now);
  insert into public.purchase_receipts (code, supplier_id, supplier_name, user_id, user_name, total, note, warehouse_id, created_at)
  values (v_code, case when v_has_sup then v_sup.id end, v_sup_name, v_user.id, v_user.full_name, v_total,
          coalesce(p->>'note', ''), (p->>'warehouse_id')::bigint, v_now)
  returning id into v_rid;

  for v_line in select * from jsonb_array_elements(p->'lines') loop
    select * into v_prod from public.products where id = (v_line->>'product_id')::bigint;
    v_qty := (v_line->>'quantity')::int;
    v_cost := coalesce((v_line->>'unit_cost')::bigint, 0);
    v_factor := 1; v_unit := null;
    if (v_line->>'unit_id') is not null then
      select * into v_unit from public.product_units where id = (v_line->>'unit_id')::bigint and product_id = v_prod.id and active;
      if not found then raise exception 'Đơn vị nhập không hợp lệ cho %', v_prod.name; end if;
      v_factor := v_unit.conversion_factor;
    end if;
    v_stock_qty := v_qty * v_factor;
    v_base_cost := case when v_factor > 0 then v_cost / v_factor else v_cost end;
    v_exp := case when v_prod.track_expiry then (v_line->>'expiry_date')::bigint end;
    insert into public.purchase_items (receipt_id, product_id, product_name, quantity, unit_cost, lot_number,
                                       expiry_date, manufacture_date, unit_id, unit_name, stock_quantity)
    values (v_rid, v_prod.id, public.display_name(v_prod.name, v_prod.variant), v_qty, v_cost,
            coalesce(v_line->>'lot_number', ''), v_exp, (v_line->>'manufacture_date')::bigint,
            v_unit.id, coalesce(v_unit.unit_name, v_prod.unit), v_stock_qty);
    v_old := greatest(v_prod.stock, 0);
    v_new := v_old + v_stock_qty;
    update public.products
       set stock = v_new,
           cost_price = case when v_new > 0 then (v_old * cost_price + v_stock_qty * v_base_cost) / v_new else v_base_cost end
     where id = v_prod.id;
    insert into public.batches (product_id, lot_number, expiry_date, manufacture_date, quantity, initial_quantity,
                                cost_price, receipt_id, receipt_code, supplier_id, supplier_name, warehouse_id, created_at)
    values (v_prod.id, coalesce(v_line->>'lot_number', ''), v_exp, (v_line->>'manufacture_date')::bigint, v_stock_qty, v_stock_qty,
            v_base_cost, v_rid, v_code, case when v_has_sup then v_sup.id end, v_sup_name, (p->>'warehouse_id')::bigint, v_now);
  end loop;
  return v_rid;
end $$;

-- add_order_debt
create or replace function public.add_order_debt(p_order_id bigint, p_amount bigint) returns void
language plpgsql security definer set search_path = public as $$
declare v_o public.orders; v_me public.users;
begin
  select * into v_me from public.users where auth_id = auth.uid() and active;
  if not found then raise exception 'Tài khoản chưa được kích hoạt'; end if;
  select * into v_o from public.orders where id = p_order_id for update;
  if not found then raise exception 'Không tìm thấy hóa đơn'; end if;
  if not public.wh_allowed(v_o.warehouse_id) then raise exception 'Hóa đơn này bán ở kho khác'; end if;
  if v_o.user_id <> v_me.id and not public.has_perm('debts') then raise exception 'Không có quyền ghi nợ hóa đơn này'; end if;
  if v_o.status <> 'COMPLETED' then raise exception 'Hóa đơn đã hủy'; end if;
  if v_o.customer_id is null then raise exception 'Chỉ ghi nợ được khi hóa đơn có khách hàng'; end if;
  if v_o.debt <> 0 then raise exception 'Hóa đơn % đã ghi nợ trước đó', v_o.code; end if;
  if p_amount is null or p_amount <= 0 or p_amount > v_o.total then raise exception 'Số tiền ghi nợ không hợp lệ'; end if;
  update public.orders set debt = p_amount where id = p_order_id;
  perform public._debt_add('CUSTOMER', v_o.customer_id, 'ORDER', v_o.id, v_o.code, p_amount, v_o.payment_method,
    'Hóa đơn ' || v_o.code || ': tổng ' || v_o.total || ', khách trả ' || (v_o.total - p_amount));
end $$;

-- set_order_bank
create or replace function public.set_order_bank(p_order_id bigint, p_bank jsonb) returns void
language plpgsql security definer set search_path = public as $$
begin
  if not exists (select 1 from public.users where auth_id = auth.uid() and active) then
    raise exception 'Tài khoản chưa được kích hoạt hoặc không có quyền';
  end if;
  if not public.wh_allowed((select warehouse_id from public.orders where id = p_order_id)) then raise exception 'Hóa đơn này bán ở kho khác'; end if;
  update public.orders set bank_account = nullif(p_bank, 'null'::jsonb)
    where id = p_order_id and payment_method = 'Chuyển khoản';
  if not found then raise exception 'Không tìm thấy hóa đơn chuyển khoản'; end if;
  update public.kiotviet_transfer_copies set bank_account = nullif(p_bank, 'null'::jsonb) where source_order_id = p_order_id;
end $$;

-- create_stock_transfer
create or replace function public.create_stock_transfer(p jsonb) returns bigint
language plpgsql security definer set search_path = public as $fn$
declare
  v_user public.users; v_from bigint; v_to bigint; v_note text; v_line jsonb;
  v_b public.batches; v_qty int; v_rem int; v_take int; v_tid bigint; v_code text;
  v_items int := 0; v_total int := 0; v_now bigint := public.now_ms(); v_dest bigint; v_prod public.products; v_day bigint;
begin
  if not public.has_perm('stock') then raise exception 'Tài khoản không có quyền điều chuyển kho'; end if;
  select * into v_user from public.users where auth_id = auth.uid() and active;
  if not found then raise exception 'Tài khoản chưa được kích hoạt'; end if;
  v_from := (p->>'from_warehouse_id')::bigint;
  v_to   := (p->>'to_warehouse_id')::bigint;
  v_note := coalesce(p->>'note','');
  if v_from is null or v_to is null then raise exception 'Thiếu kho nguồn hoặc kho đích'; end if;
  if v_from = v_to then raise exception 'Kho nguồn và kho đích phải khác nhau'; end if;
  if not exists (select 1 from public.warehouses where id = v_from and active) then raise exception 'Kho nguồn không hợp lệ'; end if;
  if not exists (select 1 from public.warehouses where id = v_to and active) then raise exception 'Kho đích không hợp lệ'; end if;
  if not public.wh_allowed(v_from) then raise exception 'Bạn chỉ được chuyển hàng đi từ kho của mình'; end if;
  if jsonb_array_length(coalesce(p->'lines','[]'::jsonb)) = 0 then raise exception 'Chưa chọn hàng để chuyển'; end if;
  perform set_config('app.rpc','1',true);
  v_day := public.day_start(v_now);
  perform pg_advisory_xact_lock(hashtext('DC' || v_day::text));
  select 'DC' || to_char(to_timestamp(v_now/1000.0) at time zone 'Asia/Ho_Chi_Minh','YYMMDD') || '-' || lpad((count(*)+1)::text,3,'0')
    into v_code from public.stock_transfers where created_at between v_day and v_day + 86399999;
  insert into public.stock_transfers (code, from_warehouse_id, to_warehouse_id, note, user_id, user_name, created_at)
    values (v_code, v_from, v_to, v_note, v_user.id, v_user.full_name, v_now) returning id into v_tid;

  for v_line in select * from jsonb_array_elements(p->'lines') loop
    select * into v_prod from public.products where id = (v_line->>'product_id')::bigint;
    if not found then raise exception 'Sản phẩm không tồn tại'; end if;
    v_qty := (v_line->>'quantity')::int;
    if v_qty is null or v_qty <= 0 then raise exception 'Số lượng chuyển không hợp lệ cho %', v_prod.name; end if;
    if coalesce((select sum(quantity) from public.batches where product_id = v_prod.id and warehouse_id = v_from and quantity > 0), 0) < v_qty then
      raise exception 'Kho nguồn không đủ % "%" để chuyển', v_qty, v_prod.name;
    end if;
    v_rem := v_qty;
    for v_b in select * from public.batches
               where product_id = v_prod.id and warehouse_id = v_from and quantity > 0
               order by (expiry_date is null), expiry_date, created_at, id for update loop
      exit when v_rem <= 0;
      v_take := least(v_rem, v_b.quantity);
      update public.batches set quantity = quantity - v_take, updated_at = v_now where id = v_b.id;
      select id into v_dest from public.batches
        where product_id = v_b.product_id and warehouse_id = v_to and lot_number = v_b.lot_number
          and expiry_date is not distinct from v_b.expiry_date and cost_price = v_b.cost_price
        limit 1 for update;
      if v_dest is null then
        insert into public.batches (product_id, lot_number, expiry_date, manufacture_date, quantity, initial_quantity,
                                    cost_price, receipt_id, receipt_code, supplier_id, supplier_name, warehouse_id, created_at)
        values (v_b.product_id, v_b.lot_number, v_b.expiry_date, v_b.manufacture_date, v_take, v_take,
                v_b.cost_price, v_b.receipt_id, v_b.receipt_code, v_b.supplier_id, v_b.supplier_name, v_to, v_now)
        returning id into v_dest;
      else
        update public.batches set quantity = quantity + v_take, updated_at = v_now where id = v_dest;
      end if;
      insert into public.stock_transfer_items (transfer_id, product_id, product_name, source_batch_id, dest_batch_id,
                                               lot_number, expiry_date, quantity, cost_price)
      values (v_tid, v_b.product_id, public.display_name(v_prod.name, v_prod.variant), v_b.id, v_dest,
              v_b.lot_number, v_b.expiry_date, v_take, v_b.cost_price);
      v_rem := v_rem - v_take;
      v_total := v_total + v_take;
    end loop;
    v_items := v_items + 1;
  end loop;
  update public.stock_transfers set item_count = v_items, total_quantity = v_total where id = v_tid;
  return v_tid;
end $fn$;

-- create_transfer_request
create or replace function public.create_transfer_request(p jsonb) returns bigint
language plpgsql security definer set search_path = public as $fn$
declare
  v_user public.users; v_from bigint; v_to bigint; v_line jsonb; v_prod public.products;
  v_rid bigint; v_code text; v_items int := 0; v_total int := 0; v_now bigint := public.now_ms(); v_day bigint; v_qty int;
begin
  select * into v_user from public.users where auth_id = auth.uid() and active;
  if not found then raise exception 'Tài khoản chưa được kích hoạt'; end if;
  v_from := (p->>'from_warehouse_id')::bigint;
  v_to   := (p->>'to_warehouse_id')::bigint;
  if v_from is null or v_to is null then raise exception 'Thiếu kho nguồn hoặc kho đích'; end if;
  if v_from = v_to then raise exception 'Kho xin và kho nguồn phải khác nhau'; end if;
  if not public.is_admin() and v_to is distinct from public.my_warehouse_id() then raise exception 'Bạn chỉ xin hàng về kho của mình'; end if;
  if not exists (select 1 from public.warehouses where id = v_from and active) then raise exception 'Kho nguồn không hợp lệ'; end if;
  if not exists (select 1 from public.warehouses where id = v_to and active) then raise exception 'Kho của bạn không hợp lệ'; end if;
  if jsonb_array_length(coalesce(p->'lines','[]'::jsonb)) = 0 then raise exception 'Chưa chọn sản phẩm cần xin'; end if;
  perform set_config('app.rpc','1',true);
  v_day := public.day_start(v_now);
  perform pg_advisory_xact_lock(hashtext('YC' || v_day::text));
  select 'YC' || to_char(to_timestamp(v_now/1000.0) at time zone 'Asia/Ho_Chi_Minh','YYMMDD') || '-' || lpad((count(*)+1)::text,3,'0')
    into v_code from public.stock_transfer_requests where created_at between v_day and v_day + 86399999;
  insert into public.stock_transfer_requests (code, from_warehouse_id, to_warehouse_id, note, requested_by, requested_by_name, created_at)
    values (v_code, v_from, v_to, coalesce(p->>'note',''), v_user.id, v_user.full_name, v_now) returning id into v_rid;
  for v_line in select * from jsonb_array_elements(p->'lines') loop
    select * into v_prod from public.products where id = (v_line->>'product_id')::bigint;
    if not found then raise exception 'Sản phẩm không tồn tại'; end if;
    v_qty := (v_line->>'quantity')::int;
    if v_qty is null or v_qty <= 0 then raise exception 'Số lượng xin không hợp lệ cho %', v_prod.name; end if;
    insert into public.stock_transfer_request_items (request_id, product_id, product_name, quantity)
      values (v_rid, v_prod.id, public.display_name(v_prod.name, v_prod.variant), v_qty);
    v_items := v_items + 1; v_total := v_total + v_qty;
  end loop;
  update public.stock_transfer_requests set item_count = v_items, total_quantity = v_total where id = v_rid;
  return v_rid;
end $fn$;

-- approve_transfer_request
create or replace function public.approve_transfer_request(p_id bigint) returns bigint
language plpgsql security definer set search_path = public as $fn$
declare v_user public.users; v_req public.stock_transfer_requests; v_lines jsonb; v_tid bigint;
begin
  if not public.has_perm('stock') then raise exception 'Tài khoản không có quyền duyệt chuyển kho'; end if;
  select * into v_user from public.users where auth_id = auth.uid() and active;
  if not found then raise exception 'Tài khoản chưa được kích hoạt'; end if;
  select * into v_req from public.stock_transfer_requests where id = p_id for update;
  if not found then raise exception 'Không tìm thấy yêu cầu'; end if;
  if v_req.status <> 'PENDING' then raise exception 'Yêu cầu đã được xử lý'; end if;
  if not public.wh_allowed(v_req.from_warehouse_id) then raise exception 'Chỉ kho được xin hàng mới duyệt được yêu cầu này'; end if;
  select coalesce(jsonb_agg(jsonb_build_object('product_id', product_id, 'quantity', quantity)), '[]'::jsonb)
    into v_lines from public.stock_transfer_request_items where request_id = p_id;
  -- Chuyển thật (hàm tự kiểm đủ tồn ở kho nguồn, trừ/cộng theo lô)
  v_tid := public.create_stock_transfer(jsonb_build_object(
    'from_warehouse_id', v_req.from_warehouse_id, 'to_warehouse_id', v_req.to_warehouse_id,
    'note', 'Duyệt yêu cầu ' || v_req.code, 'lines', v_lines));
  update public.stock_transfer_requests
     set status = 'DONE', approved_by = v_user.id, approved_by_name = v_user.full_name,
         approved_at = public.now_ms(), transfer_id = v_tid, updated_at = public.now_ms()
   where id = p_id;
  return v_tid;
end $fn$;

-- reject_transfer_request
create or replace function public.reject_transfer_request(p_id bigint, p_reason text) returns void
language plpgsql security definer set search_path = public as $fn$
declare v_user public.users;
begin
  if not public.has_perm('stock') then raise exception 'Tài khoản không có quyền xử lý yêu cầu'; end if;
  select * into v_user from public.users where auth_id = auth.uid() and active;
  if not found then raise exception 'Tài khoản chưa được kích hoạt'; end if;
  if not public.wh_allowed((select from_warehouse_id from public.stock_transfer_requests where id = p_id)) then raise exception 'Chỉ kho được xin hàng mới từ chối được yêu cầu này'; end if;
  update public.stock_transfer_requests
     set status = 'REJECTED', reject_reason = coalesce(p_reason,''), approved_by = v_user.id,
         approved_by_name = v_user.full_name, approved_at = public.now_ms(), updated_at = public.now_ms()
   where id = p_id and status = 'PENDING';
  if not found then raise exception 'Yêu cầu đã được xử lý'; end if;
end $fn$;

-- checkout (bán hàng): nhân viên luôn bán từ kho của mình
create or replace function public.checkout(p jsonb) returns bigint
language plpgsql security definer set search_path = public as $$
declare
  v_user public.users;
  v_created bigint := coalesce((p->>'created_at')::bigint, public.now_ms());
  v_today bigint;
  v_deduct boolean := coalesce((p->>'deduct_stock')::boolean, true);
  v_award boolean := coalesce((p->>'award_points')::boolean, coalesce((p->>'deduct_stock')::boolean, true));
  v_discount bigint := coalesce((p->>'discount')::bigint, 0);
  v_points int := coalesce((p->>'points_used')::int, 0);
  v_method text := coalesce(nullif(p->>'payment_method', ''), 'Tiền mặt');
  v_paid bigint := coalesce((p->>'amount_paid')::bigint, 0);
  v_note text := coalesce(p->>'note', '');
  v_code text := nullif(p->>'code', '');
  v_cus public.customers;
  v_has_cus boolean := false;
  v_line jsonb;
  v_prod public.products;
  v_b public.batches;
  v_qty int; v_stock_qty int; v_factor int := 1; v_unit public.product_units; v_price bigint; v_rem int; v_take int; v_avail int;
  v_sub bigint := 0; v_cost bigint := 0; v_total bigint; v_earned int := 0;
  v_items jsonb := '[]'::jsonb;
  v_reduction bigint; v_used bigint := 0; v_largest int := 0; v_largest_amt bigint := -1; v_amt bigint; v_share bigint; i int;
  v_order_id bigint;
  -- tích điểm
  v_cfg jsonb; v_enabled boolean; v_point_value bigint; v_earn_step bigint; v_point_money bigint := 0;
  v_tier public.loyalty_tiers; v_promo_mult double precision := 1; v_bonus bigint := 0; v_detail text := '';
  v_deal bigint;
  v_deal_id bigint; v_from_res boolean; v_dl public.product_deals; v_deal_updates jsonb := '[]'::jsonb; v_du jsonb;
  -- chọn lô: lô nhân viên chỉ định cho dòng; số đã lấy từ mỗi lô trong đơn (nhiều dòng cùng sản phẩm)
  v_batch_id bigint; v_taken jsonb := '{}'::jsonb; v_eff int;
  -- kho đang bán: nhân viên luôn bán từ kho của mình; admin theo kho gửi lên (null = mọi kho)
  v_wh bigint := case when public.is_admin() then (p->>'warehouse_id')::bigint else public.my_warehouse_id() end;
begin
  -- Giảm giá hóa đơn: chỉ nhân viên có quyền 'discount' (dùng điểm không tính là giảm giá)
  if coalesce((p->>'discount')::bigint, 0) > 0 and not public.has_perm('discount') and coalesce(current_setting('app.voucher_checkout', true), '') <> '1' then
    raise exception 'Tài khoản không có quyền giảm giá khi bán';
  end if;
  select * into v_user from public.users where auth_id = auth.uid() and active;
  if not found then raise exception 'Tài khoản chưa được kích hoạt hoặc không có quyền'; end if;
  if jsonb_array_length(coalesce(p->'lines', '[]'::jsonb)) = 0 then raise exception 'Giỏ hàng đang trống'; end if;
  if v_discount < 0 then raise exception 'Giảm giá không hợp lệ'; end if;
  perform set_config('app.rpc', '1', true);
  perform set_config('app.wh', coalesce(v_wh::text, ''), true);   -- trigger đơn hàng đọc để ghi kho/chi nhánh bán
  v_today := public.day_start(v_created);
  if v_code is not null and exists (select 1 from public.orders where code = v_code) then
    raise exception 'Mã hóa đơn % đã tồn tại', v_code;
  end if;
  if (p->>'customer_id') is not null then
    select * into v_cus from public.customers where id = (p->>'customer_id')::bigint for update;
    v_has_cus := found;
  end if;

  for v_line in select * from jsonb_array_elements(p->'lines') loop
    select * into v_prod from public.products where id = (v_line->>'product_id')::bigint;
    if not found then raise exception 'Sản phẩm không tồn tại'; end if;
    v_qty := (v_line->>'quantity')::int;
    if v_qty is null or v_qty <= 0 then raise exception 'Số lượng không hợp lệ'; end if;
    v_factor := 1; v_unit := null;
    if (v_line->>'unit_id') is not null then
      select * into v_unit from public.product_units where id = (v_line->>'unit_id')::bigint and product_id = v_prod.id and active;
      if not found then raise exception 'Đơn vị bán không hợp lệ cho %', v_prod.name; end if;
      v_factor := v_unit.conversion_factor;
    end if;
    v_stock_qty := v_qty * v_factor;
    -- Đơn giá + ưu đãi:
    --   deal_id gửi kèm: bán theo ưu đãi đó (kiểm tra còn chạy, còn suất; đơn giữ hàng thì suất đã được giữ trước)
    --   không gửi đơn giá: tự lấy ưu đãi đang chạy còn đủ suất (giá thấp nhất), không có thì giá bán
    v_deal_id := (v_line->>'deal_id')::bigint;
    v_from_res := coalesce((v_line->>'from_reservation')::boolean, false);
    v_deal := null;
    if v_deal_id is not null then
      select * into v_dl from public.product_deals where id = v_deal_id and product_id = v_prod.id for update;
      if not found then raise exception 'Ưu đãi của % không còn tồn tại', v_prod.name; end if;
      if not v_from_res then
        if not (v_dl.active and v_created between v_dl.start_at and v_dl.end_at) then
          raise exception 'Ưu đãi của % đã kết thúc, hãy bán theo giá thường', v_prod.name;
        end if;
        if v_dl.quantity_limit is not null and v_dl.quantity_limit - v_dl.sold_qty - v_dl.reserved_qty < v_qty then
          raise exception 'Ưu đãi của % chỉ còn % suất', v_prod.name, greatest(0, v_dl.quantity_limit - v_dl.sold_qty - v_dl.reserved_qty);
        end if;
      end if;
      v_deal := v_dl.deal_price;
    elsif (v_line->>'unit_price') is null then
      select * into v_dl from public.product_deals d
        where d.product_id = v_prod.id and d.active and v_created between d.start_at and d.end_at
          and (d.quantity_limit is null or d.quantity_limit - d.sold_qty - d.reserved_qty >= v_qty)
        order by d.deal_price limit 1 for update;
      if found then v_deal_id := v_dl.id; v_deal := v_dl.deal_price; end if;
    end if;
    v_price := case
      when v_unit.id is not null and v_deal_id is null then v_unit.sale_price
      else coalesce((v_line->>'unit_price')::bigint, v_deal, case when v_unit.id is not null then v_unit.sale_price end, v_prod.sale_price)
    end;
    if v_deal_id is not null and v_deduct then
      v_deal_updates := v_deal_updates || jsonb_build_object('id', v_deal_id, 'qty', v_qty, 'res', v_from_res);
    end if;
    if v_price < 0 then raise exception 'Đơn giá không hợp lệ'; end if;

    if not v_deduct then
      -- Chỉ lưu lịch sử: không đụng kho, giá vốn theo giá vốn hiện tại
      -- Nhập lịch sử: dòng có thể kèm giá vốn và nhà cung cấp (file đơn hàng cũ); không có thì giá vốn hiện tại
      v_items := v_items || jsonb_build_object(
        'product_id', v_prod.id, 'product_name', public.display_name(v_prod.name, v_prod.variant),
        'quantity', v_qty, 'stock_quantity', 0, 'unit_id', v_unit.id, 'unit_name', coalesce(v_unit.unit_name, v_prod.unit), 'unit_price', v_price,
        'unit_cost', coalesce((v_line->>'unit_cost')::bigint, v_prod.cost_price),
        'batch_id', null, 'lot_number', '', 'expiry_date', null,
        'supplier_id', (v_line->>'supplier_id')::bigint,
        'supplier_name', coalesce((select name from public.suppliers where id = (v_line->>'supplier_id')::bigint), ''));
      v_sub := v_sub + v_price * v_qty;
      v_cost := v_cost + coalesce((v_line->>'unit_cost')::bigint, v_prod.cost_price) * v_qty;
      continue;
    end if;

    perform 1 from public.batches
      where product_id = v_prod.id and quantity > 0 and (expiry_date is null or expiry_date >= v_today) and (v_wh is null or warehouse_id = v_wh) for update;

    -- Đơn vị quy đổi lớn hơn đơn vị gốc phải lấy từ một lô đủ lượng; không chia một hộp giữa nhiều lô.
    if v_factor > 1 then
      select * into v_b from public.batches b
        where product_id = v_prod.id and quantity - coalesce((v_taken->>b.id::text)::int, 0) >= v_stock_qty
          and (expiry_date is null or expiry_date >= v_today) and (v_wh is null or warehouse_id = v_wh)
        order by (expiry_date is null), expiry_date, created_at, id limit 1 for update;
      if not found then raise exception 'Không có lô riêng đủ % % để bán % %', v_stock_qty, v_prod.unit, v_qty, v_unit.unit_name; end if;
      v_items := v_items || jsonb_build_object(
        'product_id', v_prod.id, 'product_name', public.display_name(v_prod.name, v_prod.variant),
        'quantity', v_qty, 'stock_quantity', v_stock_qty, 'unit_id', v_unit.id, 'unit_name', v_unit.unit_name,
        'unit_price', v_price, 'unit_cost', v_b.cost_price * v_factor,
        'batch_id', v_b.id, 'lot_number', v_b.lot_number, 'expiry_date', v_b.expiry_date,
        'supplier_id', v_b.supplier_id, 'supplier_name', v_b.supplier_name);
      v_sub := v_sub + v_price * v_qty;
      v_cost := v_cost + v_b.cost_price * v_stock_qty;
      v_taken := jsonb_set(v_taken, array[v_b.id::text], to_jsonb(coalesce((v_taken->>v_b.id::text)::int, 0) + v_stock_qty));
      continue;
    end if;

    -- Lô do nhân viên chọn (theo HSD in trên hộp khách mua): lấy đúng lô đó
    v_batch_id := (v_line->>'batch_id')::bigint;
    if v_batch_id is not null then
      select * into v_b from public.batches
        where id = v_batch_id and product_id = v_prod.id and quantity > 0 and (expiry_date is null or expiry_date >= v_today) and (v_wh is null or warehouse_id = v_wh);
      if not found then
        raise exception 'Lô đã chọn của % không còn bán được (hết hàng hoặc hết hạn)', v_prod.name;
      end if;
      v_eff := v_b.quantity - coalesce((v_taken->>v_b.id::text)::int, 0);
      if v_eff < v_qty then
        raise exception 'Lô HSD % của % chỉ còn % sản phẩm',
          coalesce(to_char(to_timestamp(v_b.expiry_date / 1000.0) at time zone 'Asia/Ho_Chi_Minh', 'DD/MM/YYYY'), '-'),
          v_prod.name, greatest(v_eff, 0);
      end if;
      v_items := v_items || jsonb_build_object(
        'product_id', v_prod.id, 'product_name', public.display_name(v_prod.name, v_prod.variant),
        'quantity', v_qty, 'stock_quantity', v_stock_qty, 'unit_id', v_unit.id, 'unit_name', coalesce(v_unit.unit_name, v_prod.unit), 'unit_price', v_price, 'unit_cost', v_b.cost_price * v_factor,
        'batch_id', v_b.id, 'lot_number', v_b.lot_number, 'expiry_date', v_b.expiry_date,
        'supplier_id', v_b.supplier_id, 'supplier_name', v_b.supplier_name);
      v_sub := v_sub + v_price * v_qty;
      v_cost := v_cost + v_b.cost_price * v_qty;
      v_taken := jsonb_set(v_taken, array[v_b.id::text], to_jsonb(coalesce((v_taken->>v_b.id::text)::int, 0) + v_qty));
      continue;
    end if;

    -- Tự động: hạn gần nhất trước, trừ phần các dòng trước trong đơn đã lấy
    select coalesce(sum(b.quantity - coalesce((v_taken->>b.id::text)::int, 0)), 0) into v_avail from public.batches b
      where b.product_id = v_prod.id and b.quantity > 0 and (b.expiry_date is null or b.expiry_date >= v_today) and (v_wh is null or b.warehouse_id = v_wh);
    if v_avail < v_qty then
      if v_prod.track_expiry then raise exception '% chỉ còn % sản phẩm còn hạn', v_prod.name, v_avail;
      else raise exception '% chỉ còn % sản phẩm', v_prod.name, v_avail; end if;
    end if;

    v_rem := v_qty;
    for v_b in select * from public.batches
               where product_id = v_prod.id and quantity > 0 and (expiry_date is null or expiry_date >= v_today) and (v_wh is null or warehouse_id = v_wh)
               order by (expiry_date is null), expiry_date, created_at, id loop
      exit when v_rem <= 0;
      v_eff := v_b.quantity - coalesce((v_taken->>v_b.id::text)::int, 0);
      continue when v_eff <= 0;
      v_take := least(v_rem, v_eff);
      v_items := v_items || jsonb_build_object(
        'product_id', v_prod.id, 'product_name', public.display_name(v_prod.name, v_prod.variant),
        'quantity', v_take, 'stock_quantity', v_take, 'unit_id', v_unit.id, 'unit_name', coalesce(v_unit.unit_name, v_prod.unit), 'unit_price', v_price, 'unit_cost', v_b.cost_price,
        'batch_id', v_b.id, 'lot_number', v_b.lot_number, 'expiry_date', v_b.expiry_date,
        'supplier_id', v_b.supplier_id, 'supplier_name', v_b.supplier_name);
      v_sub := v_sub + v_price * v_take;
      v_cost := v_cost + v_b.cost_price * v_take;
      v_taken := jsonb_set(v_taken, array[v_b.id::text], to_jsonb(coalesce((v_taken->>v_b.id::text)::int, 0) + v_take));
      v_rem := v_rem - v_take;
    end loop;
  end loop;

  -- ----- Điểm theo cấu hình tích điểm (giống ứng dụng Android) -----
  v_cfg := public.loyalty_cfg();
  v_enabled := coalesce((v_cfg->>'enabled')::boolean, true);
  v_point_value := coalesce((v_cfg->>'pointValue')::bigint, 1000);
  v_earn_step := coalesce((v_cfg->>'earnStep')::bigint, 100000);
  if not v_has_cus or not v_award or not v_enabled then v_points := 0; end if;
  v_point_money := v_points::bigint * v_point_value;
  if v_points > 0 then
    if v_cus.points < v_points then raise exception 'Khách hàng không đủ điểm'; end if;
    if v_points < coalesce((v_cfg->>'minRedeemPoints')::int, 0) then
      raise exception 'Cần dùng tối thiểu % điểm', (v_cfg->>'minRedeemPoints')::int;
    end if;
    if v_point_money > greatest(0, v_sub - v_discount) * coalesce((v_cfg->>'maxRedeemPercent')::int, 100) / 100 then
      raise exception 'Chỉ được dùng điểm cho tối đa % phần trăm giá trị đơn', coalesce((v_cfg->>'maxRedeemPercent')::int, 100);
    end if;
  end if;
  v_total := greatest(0, v_sub - v_discount - v_point_money);
  if v_has_cus and v_award and v_enabled and v_total > 0 and v_earn_step > 0 then
    v_tier := public.tier_for_spend(public.customer_spend(v_cus.id, v_created));
    select coalesce(max(pr.multiplier), 1), coalesce(sum(pr.bonus_points), 0) into v_promo_mult, v_bonus
      from public.promotions pr
      where pr.active and v_created between pr.start_at and pr.end_at and v_total >= pr.min_order;
    v_promo_mult := greatest(v_promo_mult, 1);
    v_earned := (floor(v_total::numeric * coalesce(v_tier.multiplier, 1)::numeric * v_promo_mult::numeric / v_earn_step) + v_bonus)::int;
    if coalesce(v_tier.multiplier, 1) <> 1 then v_detail := 'hạng ' || v_tier.name || ' x' || v_tier.multiplier::text; end if;
    if v_promo_mult > 1 then v_detail := v_detail || case when v_detail = '' then '' else ', ' end || 'khuyến mại x' || v_promo_mult::text; end if;
    if v_bonus > 0 then v_detail := v_detail || case when v_detail = '' then '' else ', ' end || 'thưởng +' || v_bonus::text; end if;
  end if;

  -- Chia phần giảm trừ (giảm giá + điểm) cho từng dòng theo tỷ lệ tiền hàng, phần lẻ dồn vào dòng lớn nhất
  v_reduction := v_sub - v_total;
  if v_reduction > 0 and v_sub > 0 then
    for i in 0 .. jsonb_array_length(v_items) - 1 loop
      v_amt := (v_items->i->>'unit_price')::bigint * (v_items->i->>'quantity')::int;
      v_share := floor(v_amt::numeric * v_reduction / v_sub)::bigint;
      v_used := v_used + v_share;
      v_items := jsonb_set(v_items, array[i::text, 'discount_share'], to_jsonb(v_share));
      if v_amt > v_largest_amt then v_largest_amt := v_amt; v_largest := i; end if;
    end loop;
    v_items := jsonb_set(v_items, array[v_largest::text, 'discount_share'],
      to_jsonb((v_items->v_largest->>'discount_share')::bigint + v_reduction - v_used));
  end if;

  if v_code is null then v_code := public.next_code('HD', v_created); end if;

  insert into public.orders (code, customer_id, customer_name, customer_phone, user_id, user_name, subtotal, discount,
                             points_used, points_earned, total, total_cost, payment_method, amount_paid, status, note,
                             created_at, stock_deducted, point_discount)
  values (v_code,
          case when v_has_cus then v_cus.id end,
          case when v_has_cus then v_cus.name else 'Khách lẻ' end,
          case when v_has_cus then v_cus.phone else '' end,
          v_user.id, v_user.full_name, v_sub, v_discount, v_points, v_earned, v_total, v_cost, v_method,
          case when v_paid <= 0 then v_total else v_paid end, 'COMPLETED', v_note, v_created, v_deduct, v_point_money)
  returning id into v_order_id;

  insert into public.order_items (order_id, product_id, product_name, quantity, unit_price, unit_cost, batch_id,
                                  lot_number, expiry_date, discount_share, supplier_id, supplier_name, unit_id, unit_name, stock_quantity)
  select v_order_id, x.product_id, x.product_name, x.quantity, x.unit_price, x.unit_cost, x.batch_id,
         coalesce(x.lot_number, ''), x.expiry_date, coalesce(x.discount_share, 0), x.supplier_id, coalesce(x.supplier_name, ''),
         x.unit_id, coalesce(x.unit_name, ''), coalesce(x.stock_quantity, x.quantity)
  from jsonb_to_recordset(v_items) as x (product_id bigint, product_name text, quantity int, unit_price bigint,
       unit_cost bigint, batch_id bigint, lot_number text, expiry_date bigint, discount_share bigint,
       supplier_id bigint, supplier_name text, unit_id bigint, unit_name text, stock_quantity int);

  -- Cập nhật số suất ưu đãi đã bán; vừa hết suất -> đánh dấu để báo quản trị
  for v_du in select * from jsonb_array_elements(v_deal_updates) loop
    update public.product_deals set
      sold_qty = sold_qty + (v_du->>'qty')::int,
      reserved_qty = case when (v_du->>'res')::boolean then greatest(0, reserved_qty - (v_du->>'qty')::int) else reserved_qty end,
      sold_out_at = case when quantity_limit is not null and sold_qty + (v_du->>'qty')::int >= quantity_limit and sold_out_at is null
                         then public.now_ms() else sold_out_at end
    where id = (v_du->>'id')::bigint;
  end loop;

  if v_deduct then
    update public.batches b set quantity = b.quantity - x.qty
    from (select y.batch_id, sum(coalesce(y.stock_quantity, y.quantity)) as qty
          from jsonb_to_recordset(v_items) as y (batch_id bigint, quantity int, stock_quantity int)
          where y.batch_id is not null group by y.batch_id) x
    where b.id = x.batch_id;
    update public.products pr set stock = pr.stock - x.qty
    from (select y.product_id, sum(coalesce(y.stock_quantity, y.quantity)) as qty
          from jsonb_to_recordset(v_items) as y (product_id bigint, quantity int, stock_quantity int) group by y.product_id) x
    where pr.id = x.product_id;
  end if;

  if v_has_cus and (v_earned <> 0 or v_points <> 0) then
    update public.customers set points = greatest(0, points + v_earned - v_points) where id = v_cus.id;
    -- Nhật ký điểm
    if v_points > 0 then
      insert into public.point_transactions (customer_id, customer_name, type, points, balance_after, order_id, note, user_name, created_at)
      values (v_cus.id, v_cus.name, 'REDEEM_ORDER', -v_points, v_cus.points - v_points, v_order_id,
              'Hóa đơn ' || v_code || ': trừ ' || public.money_text(v_point_money), v_user.full_name, v_created);
    end if;
    if v_earned > 0 then
      insert into public.point_transactions (customer_id, customer_name, type, points, balance_after, order_id, note, user_name, created_at)
      values (v_cus.id, v_cus.name, 'EARN', v_earned, v_cus.points - v_points + v_earned, v_order_id,
              'Hóa đơn ' || v_code || ' (' || public.money_text(v_total) || ')' || case when v_detail = '' then '' else ': ' || v_detail end,
              v_user.full_name, v_created);
    end if;
  end if;
  return v_order_id;
end $$;


-- ===== Bổ sung rà soát phân quyền theo kho (lần 2) =====
-- Hoàn tất đơn giữ hàng: trừ hàng ở kho của người xử lý (trước đây trừ lẫn mọi kho, đơn lại ghi về kho chính)
create or replace function public.complete_reservation(p_id bigint, p_payment_method text) returns bigint
language plpgsql security definer set search_path = public as $$
declare r public.reservations; v_lines jsonb; v_order bigint;
begin
  if not public.has_perm('reservations') then raise exception 'Tài khoản không có quyền xử lý đơn giữ hàng'; end if;
  perform public.expire_reservations();
  select * into r from public.reservations where id = p_id for update;
  if not found then raise exception 'Không tìm thấy đơn giữ hàng'; end if;
  if r.status not in ('PENDING', 'CONFIRMED') then raise exception 'Đơn % đã được xử lý hoặc hết hạn', r.code; end if;
  select jsonb_agg(jsonb_build_object('product_id', i.product_id, 'quantity', i.quantity, 'unit_price', i.unit_price,
                                      'deal_id', i.deal_id, 'from_reservation', true) order by i.id)
    into v_lines from public.reservation_items i where i.reservation_id = r.id;
  v_order := public.checkout(jsonb_build_object(
    'lines', v_lines, 'customer_id', r.customer_id,
    'warehouse_id', public.my_warehouse_id(),   -- trừ hàng và ghi đơn vào kho của người xử lý
    'payment_method', coalesce(nullif(p_payment_method, ''), 'Tiền mặt'),
    'note', 'Đơn giữ hàng ' || r.code || case when r.type = 'DELIVERY' then ' (giao hàng)' else '' end));
  update public.reservations set status = 'COMPLETED', order_id = v_order, completed_at = public.now_ms(),
         user_name = coalesce((select full_name from public.users where auth_id = auth.uid()), '')
  where id = r.id;
  return v_order;
end $$;

-- Hóa đơn điện tử: nhân viên chỉ thấy hóa đơn của đơn bán ở kho mình
drop policy if exists p_read on public.einvoices;
create policy p_read on public.einvoices for select to authenticated using ((select public.is_member()) and ((select public.is_admin())
  or exists (select 1 from public.orders o where o.id = einvoices.order_id)));

-- Tổng quan: hết hàng / sắp hết hàng tính theo kho đang làm việc
drop function if exists public.dashboard_stock(int);
create or replace function public.dashboard_stock(p_limit int default 6, p_warehouse_id bigint default null) returns json
language sql stable set search_path = public as $fn$
  with st as (
    select p.id, p.name, p.variant, p.min_stock,
           case when p_warehouse_id is null then p.stock
                else coalesce((select sum(b.quantity) from public.batches b where b.product_id = p.id and b.warehouse_id = p_warehouse_id and b.quantity > 0), 0)::int end as stock
    from public.products p where p.active)
  select json_build_object(
    'out_count', (select count(*) from st where stock <= 0),
    'low_count', (select count(*) from st where stock > 0 and stock <= min_stock),
    'low', coalesce((select json_agg(x) from (
        select id, name, variant, stock, min_stock from st
        where stock > 0 and stock <= min_stock order by stock, id limit greatest(p_limit, 0)) x), '[]'::json))
$fn$;
revoke execute on function public.dashboard_stock(int, bigint) from public, anon;
grant execute on function public.dashboard_stock(int, bigint) to authenticated;

notify pgrst, 'reload schema';
