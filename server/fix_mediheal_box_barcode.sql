-- Repair the Mediheal 10-piece box scan mapping without changing stock.
-- The product's stock is stored as pieces; this barcode adds a 10-piece sale unit.
begin;
do $$
declare
  v_product_id bigint;
  v_unit_id bigint;
begin
  select id into v_product_id from public.products where sku = '8809936744222' limit 1;
  if v_product_id is null then raise exception 'Không tìm thấy sản phẩm SKU 8809936744222'; end if;

  if exists (select 1 from public.product_units where (sku = '8809936744222' or barcode = '8809936744222') and product_id <> v_product_id) then
    raise exception 'Mã đơn vị 8809936744222 đang thuộc một sản phẩm khác; dừng để tránh chuyển sai liên kết';
  end if;

  select id into v_unit_id
  from public.product_units where sku = '8809936744222' or barcode = '8809936744222'
  order by (sku = '8809936744222') desc limit 1;

  if v_unit_id is null then
    insert into public.product_units(product_id, unit_name, sku, barcode, conversion_factor, active, sale_price, cost_price, is_base, source_code)
    values(v_product_id, 'hộp', '8809936744222', '8809936744222', 10, true, 290000, 23500, false, '8809936744222') returning id into v_unit_id;
  else
    update public.product_units
    set unit_name='hộp', sku='8809936744222', barcode='8809936744222', conversion_factor=10,
        active=true, sale_price=290000, cost_price=23500, is_base=false, source_code='8809936744222', updated_at=public.now_ms()
    where id=v_unit_id;
  end if;
  update public.product_units set active=false, updated_at=public.now_ms()
  where product_id=v_product_id and id<>v_unit_id and active and (sku='8809936744222' or barcode='8809936744222');
end $$;
commit;

-- Kết quả cần thấy trong SQL Editor: unit_name = hộp, conversion_factor = 10.
select p.sku as ma_san_pham, p.unit as don_vi_ton_goc, p.stock as ton_theo_mieng,
       u.unit_name as don_vi_ma_vach, u.barcode as ma_vach, u.conversion_factor as tru_kho_mieng,
       u.sale_price as gia_ban
from public.products p
join public.product_units u on u.product_id = p.id
where p.sku = '8809936744222' and u.barcode = '8809936744222' and u.active;
