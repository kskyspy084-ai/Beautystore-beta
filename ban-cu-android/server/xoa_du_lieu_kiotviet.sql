-- =====================================================================
-- XÓA DỮ LIỆU ĐÃ LẤY TỪ KIOTVIET (để đồng bộ lại từ đầu) - BeautyStore
-- XÓA: sản phẩm, lô hàng / tồn kho, phiếu nhập, hóa đơn, khách hàng, nhà cung cấp,
--      nhật ký điểm, phiếu đổi quà, hàng khuyến mại, đơn giữ hàng.
-- GIỮ:  tài khoản quản trị + nhân viên, tài khoản app khách (bỏ liên kết khách cũ),
--      danh mục (để sản phẩm mới tự gán nhóm), cài đặt, hạng, quà, khuyến mại tích điểm, bài đăng.
-- Có SAO LƯU tự động vào vùng dữ liệu "sao_luu_kv_<ngày>_<giờ>" trước khi xóa.
-- Chạy cả file một lần trong Supabase > SQL Editor. Lỗi ở bước nào thì không xóa gì.
-- =====================================================================
begin;

do $$
declare
  s text := 'sao_luu_kv_' || to_char(now() at time zone 'Asia/Ho_Chi_Minh', 'YYYYMMDD_HH24MI');
  t text;
begin
  execute format('create schema %I', s);
  foreach t in array array['products','batches','purchase_receipts','purchase_items','orders','order_items',
                           'product_deals','reservations','reservation_items','point_transactions',
                           'gift_redemptions','customers','suppliers','customer_accounts','deletions'] loop
    execute format('create table %I.%I as table public.%I', s, t, t);
  end loop;
  raise notice 'Đã sao lưu vào: %', s;
end $$;

truncate table
  public.order_items, public.orders,
  public.purchase_items, public.purchase_receipts,
  public.batches, public.products,
  public.product_deals,
  public.reservation_items, public.reservations,
  public.point_transactions, public.gift_redemptions,
  public.customers, public.suppliers,
  public.deletions
restart identity;

-- Tài khoản app khách: giữ, nhưng bỏ liên kết tới khách cũ (mã khách cũ không còn)
update public.customer_accounts set customer_id = null;

-- App quản lý Android thấy mã đổi sẽ tự tải lại dữ liệu
insert into public.store_settings (key, value) values ('data_epoch', public.now_ms()::text)
on conflict (key) do update set value = excluded.value;

commit;

-- KIỂM TRA (các số = 0, trừ danh_muc = 26, nhan_vien = 2, tk_app_khach = 4)
select
  (select count(*) from public.products)          as san_pham,
  (select count(*) from public.batches)           as lo_hang,
  (select count(*) from public.orders)            as hoa_don,
  (select count(*) from public.purchase_receipts) as phieu_nhap,
  (select count(*) from public.customers)         as khach_hang,
  (select count(*) from public.suppliers)         as nha_cung_cap,
  (select count(*) from public.categories)        as danh_muc,
  (select count(*) from public.users)             as nhan_vien,
  (select count(*) from public.customer_accounts) as tk_app_khach;
