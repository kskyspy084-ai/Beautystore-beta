-- Web khách: hiện MÃ VẠCH sản phẩm ở trang chi tiết sản phẩm (thêm cột barcode vào v_catalog).
-- Chạy 1 lần trong Supabase › SQL Editor. Chạy lại nhiều lần không sao.
begin;
-- Xóa các view phụ thuộc rồi tạo lại cùng nội dung (chỉ thêm cột barcode)
drop view if exists public.v_best_sellers;
drop view if exists public.v_deals;
drop view if exists public.v_catalog;
create or replace view public.v_catalog as
  select p.id, p.sku, p.name, p.brand, p.origin, p.category_id, coalesce(c.name, '') as category_name, p.variant, p.unit,
         p.sale_price, p.description, p.image_url, p.stock > 0 as in_stock, least(p.stock, 99) as stock_hint,
         (select min(b.expiry_date) from public.batches b
            where b.product_id = p.id and b.quantity > 0 and b.expiry_date >= public.day_start(public.now_ms())) as nearest_expiry,
         p.created_at,
         d.deal_price, d.kind as deal_kind, d.title as deal_title, d.end_at as deal_end_at,
         d.id as deal_id,
         case when d.quantity_limit is null then null else greatest(0, d.quantity_limit - d.sold_qty - d.reserved_qty) end as deal_remaining,
         c.parent_id as category_parent_id, coalesce(pc.name, '') as category_group,
         public.search_norm(p.name || ' ' || p.brand || ' ' || p.variant || ' ' || p.sku || ' ' || p.barcode) as search_text,
         p.barcode
  from public.products p
  left join public.categories c on c.id = p.category_id
  left join public.categories pc on pc.id = c.parent_id
  left join lateral (
    select x.id, x.deal_price, x.kind, x.title, x.end_at, x.quantity_limit, x.sold_qty, x.reserved_qty from public.product_deals x
    where x.product_id = p.id and x.active and public.now_ms() between x.start_at and x.end_at and x.deal_price < p.sale_price
      and (x.quantity_limit is null or x.quantity_limit - x.sold_qty - x.reserved_qty > 0)
    order by x.deal_price limit 1
  ) d on true
  where p.active;

-- Hàng khuyến mại / giảm giá / thanh lý đang chạy (app khách)
create or replace view public.v_deals as
  select d.id, d.product_id, d.kind, d.deal_price, d.title, d.note, d.start_at, d.end_at,
         c.name, c.brand, c.variant, c.unit, c.category_name, c.sale_price, c.in_stock, c.stock_hint, c.nearest_expiry,
         round(100.0 * (c.sale_price - d.deal_price) / nullif(c.sale_price, 0))::int as percent_off,
         d.quantity_limit,
         case when d.quantity_limit is null then null else greatest(0, d.quantity_limit - d.sold_qty - d.reserved_qty) end as remaining,
         c.image_url
  from public.product_deals d
  join public.v_catalog c on c.id = d.product_id
  where d.active and public.now_ms() between d.start_at and d.end_at and d.deal_price < c.sale_price
    and (d.quantity_limit is null or d.quantity_limit - d.sold_qty - d.reserved_qty > 0);

-- Sản phẩm bán chạy (60 ngày gần nhất, còn hàng) cho trang chủ app khách: chỉ trả THỨ HẠNG, không lộ số lượng bán
create or replace view public.v_best_sellers as
  select c.*, s.sales_rank
  from public.v_catalog c
  join (select oi.product_id, row_number() over (order by sum(case when oi.stock_quantity > 0 then oi.stock_quantity else oi.quantity end) desc, oi.product_id) as sales_rank
        from public.order_items oi join public.orders o on o.id = oi.order_id
        where o.status = 'COMPLETED' and o.created_at >= public.now_ms() - 60::bigint * 86400000
        group by oi.product_id) s on s.product_id = c.id
  where c.in_stock;

grant select on public.v_catalog, public.v_deals, public.v_best_sellers to anon, authenticated;
commit;
