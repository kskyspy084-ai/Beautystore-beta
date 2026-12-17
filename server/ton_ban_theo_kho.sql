-- ============================================================
--  TỒN BÁN THEO KHO (màn Bán hàng: tồn kho mình + chi tiết tồn từng kho khác)
--  Chạy MỘT LẦN sau chi_nhanh_kho.sql. Chạy lại được.
-- ============================================================
-- qty = tồn bán được ở kho đang bán; other_qty = tổng tồn các kho khác;
-- other_breakdown = [{wid, qty}] tồn từng kho khác (để hiện tên kho cụ thể)
drop function if exists public.sellable_stock(bigint);
drop function if exists public.sellable_stock(bigint, bigint);
create function public.sellable_stock(p_today bigint, p_warehouse_id bigint default null)
returns table (product_id bigint, qty bigint, nearest_expiry bigint, other_qty bigint, other_breakdown jsonb)
language sql stable as $$
  with b as (
    select product_id, warehouse_id, sum(quantity) as wqty, min(expiry_date) as exp
    from public.batches
    where quantity > 0 and (expiry_date is null or expiry_date >= p_today)
    group by product_id, warehouse_id
  )
  select b.product_id,
    coalesce(sum(b.wqty) filter (where p_warehouse_id is null or b.warehouse_id = p_warehouse_id), 0)::bigint,
    min(b.exp) filter (where p_warehouse_id is null or b.warehouse_id = p_warehouse_id),
    coalesce(sum(b.wqty) filter (where p_warehouse_id is not null and b.warehouse_id is distinct from p_warehouse_id), 0)::bigint,
    coalesce(jsonb_agg(jsonb_build_object('wid', b.warehouse_id, 'qty', b.wqty) order by b.wqty desc)
             filter (where p_warehouse_id is not null and b.warehouse_id is distinct from p_warehouse_id and b.wqty > 0), '[]'::jsonb)
  from b
  group by b.product_id
$$;
grant execute on function public.sellable_stock(bigint, bigint) to authenticated;
