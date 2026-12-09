-- ---------- SỬA / XÓA PHIẾU NHẬP ----------
-- Chỉ sửa / xóa được khi hàng của phiếu CHƯA bị bán, hủy hay điều chỉnh (mọi lô của phiếu còn nguyên số lượng nhập).
-- Quyền: quản trị viên, hoặc nhân viên có quyền nhập kho với phiếu do chính mình tạo trong ngày.
create or replace function public._receipt_check(p_receipt_id bigint) returns public.purchase_receipts
language plpgsql security definer set search_path = public as $$
declare v_r public.purchase_receipts; v_me public.users; v_b record;
begin
  select * into v_me from public.users where auth_id = auth.uid() and active;
  if not found or not public.has_perm('receipts') then raise exception 'Tài khoản không có quyền nhập kho'; end if;
  select * into v_r from public.purchase_receipts where id = p_receipt_id for update;
  if not found then raise exception 'Không tìm thấy phiếu nhập'; end if;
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
revoke all on function public._receipt_check(bigint) from public, anon, authenticated;

-- Gỡ phiếu: trừ lại tồn và giá vốn bình quân, xóa lô, dòng hàng và phiếu
create or replace function public._receipt_remove(p_receipt_id bigint) returns void
language plpgsql security definer set search_path = public as $$
declare v_b public.batches; v_p public.products; v_new int;
begin
  perform set_config('app.rpc', '1', true);
  for v_b in select * from public.batches where receipt_id = p_receipt_id order by id loop
    select * into v_p from public.products where id = v_b.product_id for update;
    if found then
      if v_p.stock < v_b.quantity then
        raise exception 'Tồn của "%" chỉ còn %, không trừ được % của phiếu này', v_p.name, v_p.stock, v_b.quantity;
      end if;
      v_new := v_p.stock - v_b.quantity;
      update public.products
         set stock = v_new,
             cost_price = case when v_new > 0 then greatest(0, (v_p.stock::numeric * v_p.cost_price - v_b.quantity::numeric * v_b.cost_price) / v_new)::bigint
                               else v_p.cost_price end
       where id = v_p.id;
    end if;
    delete from public.batches where id = v_b.id;
    insert into public.deletions (tbl, row_id) values ('batches', v_b.id);
  end loop;
  insert into public.deletions (tbl, row_id) select 'purchase_items', id from public.purchase_items where receipt_id = p_receipt_id;
  delete from public.purchase_items where receipt_id = p_receipt_id;
  delete from public.purchase_receipts where id = p_receipt_id;
  insert into public.deletions (tbl, row_id) values ('purchase_receipts', p_receipt_id);
end $$;
revoke all on function public._receipt_remove(bigint) from public, anon, authenticated;

create or replace function public.delete_purchase_receipt(p_receipt_id bigint) returns void
language plpgsql security definer set search_path = public as $$
begin
  perform public._receipt_check(p_receipt_id);
  perform public._receipt_remove(p_receipt_id);
end $$;
revoke all on function public.delete_purchase_receipt(bigint) from public, anon;
grant execute on function public.delete_purchase_receipt(bigint) to authenticated;

-- Sửa phiếu = gỡ phiếu cũ rồi nhập lại theo nội dung mới, GIỮ NGUYÊN mã phiếu, ngày nhập và người nhập
create or replace function public.update_purchase_receipt(p_receipt_id bigint, p jsonb) returns bigint
language plpgsql security definer set search_path = public as $$
declare v_old public.purchase_receipts; v_new bigint;
begin
  v_old := public._receipt_check(p_receipt_id);
  perform public._receipt_remove(p_receipt_id);
  v_new := public.receive_goods(p);
  update public.purchase_receipts
     set code = v_old.code, created_at = v_old.created_at, user_id = v_old.user_id, user_name = v_old.user_name, updated_at = public.now_ms()
   where id = v_new;
  update public.batches set receipt_code = v_old.code, created_at = v_old.created_at where receipt_id = v_new;
  return v_new;
end $$;
revoke all on function public.update_purchase_receipt(bigint, jsonb) from public, anon;
grant execute on function public.update_purchase_receipt(bigint, jsonb) to authenticated;
