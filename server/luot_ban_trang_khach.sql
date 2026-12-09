-- Web khách: hiện "Đã bán ..." trên thẻ sản phẩm và trang chi tiết.
-- Thêm cột sold_count vào cuối v_catalog = tổng số lượng đã bán của các hóa đơn HOÀN THÀNH (mọi thời gian, tính theo đơn vị gốc).
-- Chạy 1 lần trong Supabase › SQL Editor. Chạy lại nhiều lần không sao.
begin;

-- v_best_sellers dùng c.* của v_catalog: xóa trước, tạo lại ở dưới để có thêm cột sold_count
drop view if exists public.v_best_sellers;

-- Giữ nguyên các cột cũ (v_deals, my_favorites... vẫn dùng được), chỉ thêm sold_count ở cuối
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
         p.barcode,
         (select coalesce(sum(case when oi.stock_quantity > 0 then oi.stock_quantity else oi.quantity end), 0)::int
            from public.order_items oi join public.orders o on o.id = oi.order_id
            where oi.product_id = p.id and o.status = 'COMPLETED') as sold_count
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

-- Sản phẩm bán chạy (60 ngày gần nhất, còn hàng) cho trang chủ app khách (giống cũ, nay có thêm sold_count)
create or replace view public.v_best_sellers as
  select c.*, s.sales_rank
  from public.v_catalog c
  join (select oi.product_id, row_number() over (order by sum(case when oi.stock_quantity > 0 then oi.stock_quantity else oi.quantity end) desc, oi.product_id) as sales_rank
        from public.order_items oi join public.orders o on o.id = oi.order_id
        where o.status = 'COMPLETED' and o.created_at >= public.now_ms() - 60::bigint * 86400000
        group by oi.product_id) s on s.product_id = c.id
  where c.in_stock;

create index if not exists idx_oitems_product on public.order_items (product_id);
grant select on public.v_catalog, public.v_best_sellers to anon, authenticated;
commit;

-- Kiểm tra: 5 sản phẩm bán nhiều nhất
select id, name, sold_count from public.v_catalog order by sold_count desc limit 5;
