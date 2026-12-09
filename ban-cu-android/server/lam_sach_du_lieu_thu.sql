-- =====================================================================
-- LÀM SẠCH DỮ LIỆU THỬ (MỨC 2) - BeautyStore
-- XÓA: sản phẩm, lô hàng / tồn kho, phiếu nhập, hóa đơn bán hàng, hàng khuyến mại,
--      đơn giữ hàng, nhật ký điểm, phiếu đổi quà; ĐƯA ĐIỂM KHÁCH VỀ 0.
-- GIỮ:  khách hàng (thông tin, ngày sinh, giới tính), tài khoản app khách, nhân viên,
--      nhà cung cấp, danh mục, cài đặt cửa hàng, cấu hình tích điểm, hạng, quà tặng,
--      khuyến mại tích điểm, bài đăng & banner, ảnh trong kho ảnh.
--
-- CÁCH CHẠY: Supabase > SQL Editor. Chạy TỪNG PHẦN một (bôi đen phần đó rồi bấm Run).
--   Phần 1: xem trước  ->  Phần 2: sao lưu + xóa  ->  Phần 3: kiểm tra.
--   Phần 4 chỉ dùng khi cần khôi phục lại dữ liệu đã xóa.
-- SAU KHI XÓA: trên MỌI máy cài app quản lý (chế độ máy chủ) vào
--   Thêm > Kết nối máy chủ > "Tải lại toàn bộ dữ liệu từ máy chủ" (app bản 1.17.0 trở lên).
-- =====================================================================


-- =====================================================================
-- PHẦN 1 - XEM TRƯỚC: chỉ đếm, KHÔNG thay đổi gì
-- =====================================================================
select 'Sản phẩm' as du_lieu, count(*) as so_dong, 'XÓA' as xu_ly from public.products
union all select 'Lô hàng (tồn kho)', count(*), 'XÓA' from public.batches
union all select 'Phiếu nhập', count(*), 'XÓA' from public.purchase_receipts
union all select 'Dòng phiếu nhập', count(*), 'XÓA' from public.purchase_items
union all select 'Hóa đơn bán hàng', count(*), 'XÓA' from public.orders
union all select 'Dòng hóa đơn', count(*), 'XÓA' from public.order_items
union all select 'Hàng khuyến mại / thanh lý', count(*), 'XÓA' from public.product_deals
union all select 'Đơn giữ hàng', count(*), 'XÓA' from public.reservations
union all select 'Nhật ký điểm', count(*), 'XÓA' from public.point_transactions
union all select 'Phiếu đổi quà', count(*), 'XÓA' from public.gift_redemptions
union all select 'Khách đang có điểm', count(*), 'ĐƯA ĐIỂM VỀ 0' from public.customers where points <> 0
union all select 'Khách hàng', count(*), 'GIỮ' from public.customers
union all select 'Tài khoản app khách', count(*), 'GIỮ' from public.customer_accounts
union all select 'Nhân viên', count(*), 'GIỮ' from public.users
union all select 'Nhà cung cấp', count(*), 'GIỮ' from public.suppliers
union all select 'Danh mục', count(*), 'GIỮ' from public.categories
union all select 'Quà tặng', count(*), 'GIỮ' from public.gifts
union all select 'Bài đăng', count(*), 'GIỮ' from public.posts;


-- =====================================================================
-- PHẦN 2 - SAO LƯU + XÓA (chạy cả phần này một lần)
-- Bản sao lưu nằm trong vùng dữ liệu riêng tên "sao_luu_<ngày>_<giờ>" (không lộ ra API).
-- Toàn bộ chạy trong MỘT giao dịch: lỗi ở bất kỳ bước nào thì không có gì bị xóa.
-- =====================================================================
begin;

do $$
declare
  s text := 'sao_luu_' || to_char(now() at time zone 'Asia/Ho_Chi_Minh', 'YYYYMMDD_HH24MI');
  t text;
begin
  execute format('create schema %I', s);
  foreach t in array array['products', 'batches', 'purchase_receipts', 'purchase_items', 'orders', 'order_items',
                           'product_deals', 'reservations', 'reservation_items', 'point_transactions',
                           'gift_redemptions', 'customers', 'deletions'] loop
    execute format('create table %I.%I as table public.%I', s, t, t);
  end loop;
  raise notice 'Đã sao lưu vào vùng dữ liệu: %', s;
end $$;

truncate table
  public.order_items, public.orders,
  public.purchase_items, public.purchase_receipts,
  public.batches,
  public.product_deals,
  public.reservation_items, public.reservations,
  public.point_transactions, public.gift_redemptions,
  public.products
restart identity;

-- Nhật ký xóa cũ không còn ý nghĩa (các máy sẽ tải lại toàn bộ)
delete from public.deletions;

-- Điểm khách về 0 (khách và tài khoản app vẫn giữ nguyên)
update public.customers set points = 0 where points <> 0;

commit;

-- Tên vùng sao lưu vừa tạo (ghi lại để dùng ở Phần 4 nếu cần):
select schema_name as vung_sao_luu from information_schema.schemata
where schema_name like 'sao_luu_%' order by schema_name desc limit 1;


-- =====================================================================
-- PHẦN 3 - KIỂM TRA SAU KHI XÓA (các số XÓA phải bằng 0, các số GIỮ như cũ)
-- =====================================================================
select
  (select count(*) from public.products)          as san_pham,
  (select count(*) from public.batches)           as lo_hang,
  (select count(*) from public.orders)            as hoa_don,
  (select count(*) from public.purchase_receipts) as phieu_nhap,
  (select count(*) from public.product_deals)     as khuyen_mai,
  (select count(*) from public.reservations)      as don_giu_hang,
  (select count(*) from public.point_transactions) as nhat_ky_diem,
  (select count(*) from public.customers where points <> 0) as khach_con_diem,
  (select count(*) from public.customers)         as khach_hang_giu_lai,
  (select count(*) from public.users)             as nhan_vien_giu_lai;


-- =====================================================================
-- PHẦN 4 - KHÔI PHỤC (CHỈ dùng khi lỡ xóa nhầm)
-- Thay sao_luu_XXXXXXXX_XXXX bằng tên vùng sao lưu ở Phần 2 (Ctrl+H để thay tất cả), rồi chạy.
-- Lưu ý: dữ liệu phát sinh SAU khi xóa (sản phẩm mới nhập, hóa đơn mới) sẽ bị thay bằng bản sao lưu.
-- =====================================================================
/*
begin;
select set_config('app.rpc', '1', true);   -- cho phép ghi tồn kho / số suất ưu đãi trực tiếp

truncate table public.order_items, public.orders, public.purchase_items, public.purchase_receipts, public.batches,
  public.product_deals, public.reservation_items, public.reservations, public.point_transactions,
  public.gift_redemptions, public.products restart identity;

insert into public.products           select * from sao_luu_XXXXXXXX_XXXX.products;
insert into public.batches            select * from sao_luu_XXXXXXXX_XXXX.batches;
insert into public.purchase_receipts  select * from sao_luu_XXXXXXXX_XXXX.purchase_receipts;
insert into public.purchase_items     select * from sao_luu_XXXXXXXX_XXXX.purchase_items;
insert into public.orders             select * from sao_luu_XXXXXXXX_XXXX.orders;
insert into public.order_items        select * from sao_luu_XXXXXXXX_XXXX.order_items;
insert into public.product_deals      select * from sao_luu_XXXXXXXX_XXXX.product_deals;
insert into public.reservations       select * from sao_luu_XXXXXXXX_XXXX.reservations;
insert into public.reservation_items  select * from sao_luu_XXXXXXXX_XXXX.reservation_items;
insert into public.point_transactions select * from sao_luu_XXXXXXXX_XXXX.point_transactions;
insert into public.gift_redemptions   select * from sao_luu_XXXXXXXX_XXXX.gift_redemptions;
update public.customers c set points = b.points from sao_luu_XXXXXXXX_XXXX.customers b where b.id = c.id;

-- Đặt lại bộ đếm mã tự tăng theo dữ liệu vừa khôi phục
do $$
declare t text;
begin
  foreach t in array array['products', 'batches', 'purchase_receipts', 'purchase_items', 'orders', 'order_items',
                           'product_deals', 'reservations', 'reservation_items', 'point_transactions', 'gift_redemptions'] loop
    execute format('select setval(pg_get_serial_sequence(%L, ''id''), coalesce((select max(id) from public.%I), 0) + 1, false)',
                   'public.' || t, t);
  end loop;
end $$;
commit;
*/

-- Xóa vùng sao lưu khi chắc chắn không cần nữa (thay tên rồi bỏ dấu -- ở đầu dòng):
-- drop schema sao_luu_XXXXXXXX_XXXX cascade;
