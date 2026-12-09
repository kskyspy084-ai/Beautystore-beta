# Cây danh mục sản phẩm (nhóm lớn -> danh mục con)

## Áp dụng (theo thứ tự)
1. Supabase > SQL Editor: chạy toàn bộ `server/schema.sql` mới nhất.
2. Chạy `server/phan_loai_danh_muc.sql` (một lần): tạo cây danh mục, gán danh mục cho 3.437 sản phẩm theo SKU,
   sản phẩm không có trong danh sách -> nhóm "Sản phẩm khác", xóa danh mục cũ trống (VD "Mỹ Phẩm"), báo các máy Android tải lại.
   Cuối file có câu kiểm tra in số sản phẩm theo từng nhóm / danh mục.
3. Cập nhật web (web.zip), app quản lý Android 1.20.0, app khách Android 1.6.0, app quản lý iOS và app khách iOS.

## Cây danh mục
💄 Trang điểm: Môi · Mặt · Mắt & mày
🫧 Làm sạch: Tẩy trang · Sữa rửa mặt · Tẩy tế bào chết
✨ Dưỡng da: Toner & xịt khoáng · Serum & tinh chất · Kem dưỡng · Mặt nạ · Kem chống nắng · Đặc trị mụn, nám · Dưỡng môi
🌸 Nước hoa & xịt thơm · 🧴 Cơ thể & tóc: Chăm sóc cơ thể · Chăm sóc tóc · 🎀 Phụ kiện & set: Dụng cụ & phụ kiện · Bộ quà tặng
🍯 Thực phẩm & TPCN · 🏠 Gia dụng · 📦 Sản phẩm khác

## Dùng
- Bán hàng / Sản phẩm (web, Android, iOS): hàng chip nhóm lớn (biểu tượng + số sản phẩm), bấm nhóm thì hiện hàng danh mục con.
  Gõ tìm kiếm ở màn Bán hàng: tìm trên toàn bộ sản phẩm.
- Form sản phẩm: chọn danh mục theo nhóm ("Trang điểm › Môi"); để trống = "Sản phẩm khác".
- Quản lý danh mục (web: Sản phẩm > Danh mục; Android: Thêm > Danh mục; iOS: Sản phẩm > + > Danh mục):
  thêm nhóm lớn (tên + biểu tượng), thêm danh mục con, sửa tên, đổi biểu tượng, sắp thứ tự lên / xuống, chuyển danh mục sang nhóm khác, xóa.
  Xóa nhóm: danh mục con thành nhóm lớn riêng; sản phẩm của danh mục bị xóa chuyển sang "Sản phẩm khác".
- App khách: trang chủ có hàng "Danh mục" (ô tròn biểu tượng), chạm để mở thẻ Sản phẩm lọc sẵn nhóm; thẻ Sản phẩm có 2 hàng chip.
- Sản phẩm chưa có danh mục (VD thêm mới mà chưa chọn) luôn hiện trong nhóm "Sản phẩm khác".
