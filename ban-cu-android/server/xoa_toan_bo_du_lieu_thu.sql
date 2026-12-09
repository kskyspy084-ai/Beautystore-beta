-- =====================================================================
-- XÓA TOÀN BỘ DỮ LIỆU THỬ - CHỈ GIỮ TÀI KHOẢN QUẢN TRỊ
-- XÓA: sản phẩm, lô hàng / tồn kho, phiếu nhập, hóa đơn, khách hàng, tài khoản app khách,
--      nhà cung cấp, danh mục, hàng khuyến mại, khuyến mại tích điểm, quà tặng, phiếu đổi quà,
--      nhật ký điểm, đơn giữ hàng, bài đăng, tài khoản nhân viên KHÔNG phải quản trị.
-- GIỮ:  tài khoản quản trị (đăng nhập được), cài đặt cửa hàng (tên, địa chỉ, thuế, cấu hình tích điểm).
--      Hạng thành viên đặt lại 4 hạng mặc định.
-- KHÔNG HOÀN TÁC ĐƯỢC.
--
-- CÁCH CHẠY: Supabase > SQL Editor. Chạy PHẦN 1 xem trước, rồi PHẦN 2, rồi PHẦN 3.
-- SAU KHI XÓA: app quản lý 1.17.2 trở lên TỰ tải lại toàn bộ trong vòng 15 giây (khi đang mở, đã đăng nhập).
--   Bản cũ hơn: Thêm > Kết nối máy chủ > "Tải lại toàn bộ dữ liệu từ máy chủ", hoặc xóa dữ liệu app trên điện thoại.
-- =====================================================================


-- =====================================================================
-- PHẦN 1 - XEM TRƯỚC (không thay đổi gì)
-- =====================================================================
-- Tài khoản quản trị SẼ ĐƯỢC GIỮ (phải có ít nhất 1 dòng, cột dang_nhap_duoc = true):
select u.username as ten_dang_nhap, u.full_name as ho_ten, u.active as dang_hoat_dong,
       u.auth_id is not null as dang_nhap_duoc, a.email
from public.users u left join auth.users a on a.id = u.auth_id
where u.role = 'ADMIN';

-- Số lượng sẽ bị xóa:
select 'Sản phẩm' as du_lieu, count(*) as so_dong from public.products
union all select 'Lô hàng', count(*) from public.batches
union all select 'Phiếu nhập', count(*) from public.purchase_receipts
union all select 'Hóa đơn', count(*) from public.orders
union all select 'Khách hàng', count(*) from public.customers
union all select 'Tài khoản app khách', count(*) from public.customer_accounts
union all select 'Nhà cung cấp', count(*) from public.suppliers
union all select 'Danh mục', count(*) from public.categories
union all select 'Hàng khuyến mại', count(*) from public.product_deals
union all select 'Khuyến mại tích điểm', count(*) from public.promotions
union all select 'Quà tặng', count(*) from public.gifts
union all select 'Phiếu đổi quà', count(*) from public.gift_redemptions
union all select 'Nhật ký điểm', count(*) from public.point_transactions
union all select 'Đơn giữ hàng', count(*) from public.reservations
union all select 'Bài đăng', count(*) from public.posts
union all select 'Nhân viên (không phải quản trị)', count(*) from public.users where role <> 'ADMIN' or auth_id is null
union all select 'Tài khoản đăng nhập sẽ xóa (khách + nhân viên)', count(*) from auth.users
  where id not in (select auth_id from public.users where role = 'ADMIN' and auth_id is not null);


-- =====================================================================
-- PHẦN 2 - XÓA (chạy cả phần này một lần; lỗi ở bước nào thì không xóa gì)
-- =====================================================================
begin;

-- Chốt an toàn: phải còn ít nhất 1 tài khoản quản trị đăng nhập được
do $$
begin
  if not exists (select 1 from public.users u join auth.users a on a.id = u.auth_id
                 where u.role = 'ADMIN' and u.active) then
    raise exception 'DỪNG: không tìm thấy tài khoản quản trị nào đăng nhập được. Không xóa gì cả.';
  end if;
end $$;

-- Toàn bộ dữ liệu bán hàng, kho, khách hàng, tích điểm, khuyến mại, bài đăng
truncate table
  public.order_items, public.orders,
  public.purchase_items, public.purchase_receipts,
  public.batches, public.products,
  public.product_deals,
  public.reservation_items, public.reservations,
  public.point_transactions, public.gift_redemptions, public.gifts,
  public.promotions, public.posts,
  public.customer_accounts, public.customers,
  public.suppliers, public.categories,
  public.loyalty_tiers,
  public.deletions
restart identity;

-- Hạng thành viên mặc định
insert into public.loyalty_tiers (name, min_spend, multiplier, color) values
  ('Thường', 0, 1.0, '#6B7280'), ('Bạc', 3000000, 1.2, '#94A3B8'),
  ('Vàng', 8000000, 1.5, '#D4A017'), ('Kim cương', 20000000, 2.0, '#2B7BE4');

-- Tài khoản đăng nhập: xóa tất cả trừ quản trị (tài khoản app khách + nhân viên thử)
delete from auth.users
where id not in (select auth_id from public.users where role = 'ADMIN' and auth_id is not null);

-- Hồ sơ nhân viên: chỉ giữ quản trị có tài khoản đăng nhập
delete from public.users where role <> 'ADMIN' or auth_id is null;

-- Mã phiên dữ liệu mới: app quản lý (1.17.2+) thấy mã đổi sẽ TỰ xóa bản sao trong máy và tải lại
insert into public.store_settings (key, value) values ('data_epoch', public.now_ms()::text)
on conflict (key) do update set value = excluded.value;

commit;


-- =====================================================================
-- PHẦN 3 - KIỂM TRA (mọi số = 0, trừ quan_tri = số tài khoản quản trị, hang_thanh_vien = 4)
-- =====================================================================
select
  (select count(*) from public.products)          as san_pham,
  (select count(*) from public.batches)           as lo_hang,
  (select count(*) from public.orders)            as hoa_don,
  (select count(*) from public.customers)         as khach_hang,
  (select count(*) from public.customer_accounts) as tai_khoan_app_khach,
  (select count(*) from public.suppliers)         as nha_cung_cap,
  (select count(*) from public.categories)        as danh_muc,
  (select count(*) from public.gifts)             as qua_tang,
  (select count(*) from public.posts)             as bai_dang,
  (select count(*) from public.users)             as quan_tri,
  (select count(*) from auth.users)               as tai_khoan_dang_nhap,
  (select count(*) from public.loyalty_tiers)     as hang_thanh_vien;
