-- Tối ưu tốc độ web quản lý (chạy 1 lần trong Supabase › SQL Editor, chạy lại nhiều lần cũng không sao).
-- Không đổi dữ liệu, không đổi quyền ai được xem / sửa gì. Chỉ giúp máy chủ trả lời nhanh hơn.

-- 1) Kiểm tra quyền MỘT LẦN cho cả câu truy vấn, thay vì kiểm tra lại cho TỪNG DÒNG.
--    Chính sách cũ "using (public.is_member())" bắt máy chủ tra bảng nhân viên cho mỗi dòng đọc ra
--    (đọc 3.400 sản phẩm = 3.400 lần tra). Bọc trong "(select ...)" thì chỉ tra 1 lần.
do $$
declare r record; v_qual text; v_check text; v_sql text;
  -- chỉ đổi những chính sách chỉ gồm đúng một lệnh kiểm tra quyền, chưa được bọc
  v_pat text := '^\(?(public\.)?(is_member\(\)|is_admin\(\)|has_perm\(''[a-z_]+''::text\))\)?$';
begin
  for r in select schemaname, tablename, policyname, qual, with_check from pg_policies where schemaname = 'public' loop
    v_qual := null; v_check := null;
    if r.qual is not null and r.qual ~ v_pat then v_qual := '(select ' || regexp_replace(r.qual, '^\((.*)\)$', '\1') || ')'; end if;
    if r.with_check is not null and r.with_check ~ v_pat then v_check := '(select ' || regexp_replace(r.with_check, '^\((.*)\)$', '\1') || ')'; end if;
    if v_qual is null and v_check is null then continue; end if;
    v_sql := format('alter policy %I on %I.%I', r.policyname, r.schemaname, r.tablename);
    if v_qual is not null then v_sql := v_sql || ' using (' || v_qual || ')'; end if;
    if v_check is not null then v_sql := v_sql || ' with check (' || v_check || ')'; end if;
    execute v_sql;
  end loop;
end $$;

-- 2) Trang Tổng quan: đếm hết hàng / sắp hết hàng ngay trên máy chủ (trước đây tải hết sản phẩm về máy để đếm)
create or replace function public.dashboard_stock(p_limit int default 6) returns json
language sql stable as $$
  select json_build_object(
    'out_count', (select count(*) from public.products where active and stock <= 0),
    'low_count', (select count(*) from public.products where active and stock > 0 and stock <= min_stock),
    'low', coalesce((select json_agg(x) from (
        select id, name, variant, stock, min_stock from public.products
        where active and stock > 0 and stock <= min_stock order by stock, id limit greatest(p_limit, 0)) x), '[]'::json))
$$;
revoke execute on function public.dashboard_stock(int) from public, anon;
grant execute on function public.dashboard_stock(int) to authenticated;

-- 3) Tìm khách theo tên / số điện thoại (gõ một phần, VD "0912" hay "lan") nhanh khi danh sách khách lớn
create extension if not exists pg_trgm with schema extensions;
create index if not exists idx_customers_name_trgm on public.customers using gin (name gin_trgm_ops);
create index if not exists idx_customers_phone_trgm on public.customers using gin (phone gin_trgm_ops);

-- 4) Sắp đơn mới nhất, đơn của từng khách
create index if not exists idx_orders_customer_created on public.orders (customer_id, created_at desc);

-- 5) Cập nhật thống kê để máy chủ chọn cách đọc nhanh nhất
analyze public.products; analyze public.product_units; analyze public.orders; analyze public.order_items;
analyze public.customers; analyze public.batches;

-- Xem lại: các chính sách đã bọc "(select ...)"
select tablename, policyname, cmd, qual, with_check from pg_policies where schemaname = 'public' order by tablename, policyname;
