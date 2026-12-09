# App quản lý BeautyStore cho iPhone - BẢN ĐẦY ĐỦ

Kết nối **thẳng máy chủ Supabase** (như bản web): dữ liệu luôn mới nhất, dùng chung với app Android, web, app khách. Cần có mạng. iOS 16 trở lên.
31 file Swift, không dùng thư viện ngoài.

## Cập nhật từ bản đợt 1 (dự án Xcode đang chạy được)
1. Trong Xcode, cột trái: chọn 2 nhóm **Core** và **UI** > chuột phải > **Delete** > **Move to Trash**.
2. Kéo 2 thư mục **Core** và **UI** mới (trong gói này) vào nhóm `BeautyStoreQuanLy`: tick **Copy items if needed**, **Create groups**, target **BeautyStoreQuanLy**.
3. File `BeautyStoreQuanLyApp.swift` giữ nguyên. Quyền camera (Privacy - Camera Usage Description) đã khai báo ở đợt 1 dùng chung cho quét mã và chụp ảnh sản phẩm.
4. **Product > Clean Build Folder** (Shift+Cmd+K) > ▶.

## Tính năng
| Thẻ / mục | Chức năng |
|---|---|
| Tổng quan | Doanh thu hôm nay / tháng, lãi (quyền giá vốn), cảnh báo đơn giữ hàng, ưu đãi hết suất (bấm để xử lý), lô cận date, sắp hết hàng, đơn gần đây |
| Bán hàng | Lưới sản phẩm, tìm, lọc ưu đãi / cận date / danh mục, quét mã camera, ưu đãi theo suất, mã app khách BSC / QT / BSK / GH |
| Thanh toán | Chọn lô theo HSD (tách dòng), chọn / tạo khách, điểm, giảm giá (quyền), tiền thừa; bill: gửi ảnh + chữ, PDF, in AirPrint |
| Sản phẩm | Danh sách, lọc đang bán / cận date / sắp hết / hết hàng / ngừng bán / danh mục; chi tiết: lô (vuốt để điều chỉnh), kiểm kê, lịch sử nhập, doanh số, lãi, khuyến mại / thanh lý nhanh; thêm / sửa: chọn ảnh hoặc chụp ảnh (tự thu nhỏ, lên kho R2 / Supabase), quét mã vạch, tạo mã SKU, tồn ban đầu; danh mục |
| Đơn hàng | Hôm nay / 7 ngày / tháng / tháng trước / năm, tìm mã / khách / SĐT, tổng doanh thu; chi tiết: lô đã xuất, giá vốn & lãi (quyền), hủy hóa đơn (quyền), bill |
| Khách hàng | Danh sách, sinh nhật tháng này, thêm / sửa (ngày sinh, giới tính); chi tiết: hạng, điểm, lịch sử điểm, đơn đã mua, đổi quà tại quầy, điều chỉnh điểm (quyền) |
| Tài khoản app khách | Lọc chờ xác minh / đã liên kết / đã khóa; liên kết thủ công (thay số tạm 0000…), hủy liên kết, khóa / mở, đặt lại mật khẩu, xóa (quản trị) |
| Nhập kho | Danh sách phiếu, chi tiết, tạo phiếu nhiều dòng (tìm / quét mã, giá vốn, số lô, HSD, NSX, nhà cung cấp) |
| Nhà cung cấp | Thêm / sửa / xóa, lịch sử nhập, tổng giá trị nhập |
| Hạn sử dụng | Lô cận date / hết hạn / ≤ 30 ngày, xuất hủy (vuốt) |
| Đơn giữ hàng | Cần xử lý / đã thanh toán / hủy-quá hạn; nhận đơn, xác nhận thanh toán (tạo hóa đơn), hủy |
| Mã app khách | Nhập hoặc quét: xác minh tài khoản, giao quà, mở hồ sơ khách, mở đơn giữ hàng |
| Khuyến mại & thanh lý | Đang chạy / sắp / kết thúc; thêm / sửa (giá hoặc % giảm, số suất, thời gian), thêm suất / dừng khi hết suất |
| Tích điểm | Tổng quan, cấu hình, hạng, khuyến mại điểm, quà tặng + phiếu đổi quà (hủy hoàn điểm), lịch sử điểm |
| Bài đăng & banner | Banner / tin, thời gian hiển thị, gửi tất cả hoặc khách được chọn, thêm nhanh khách sinh nhật tháng này |
| Báo cáo | Doanh thu, số đơn, lãi, biên lãi, giá trị tồn kho; biểu đồ theo ngày, theo hình thức thanh toán, sản phẩm, nhà cung cấp |
| Sổ thuế S2a | Năm / quý / tháng, hình thức tính, xem trước, thuế GTGT & TNCN, **xuất file Excel đúng mẫu S2a-HKD** (gửi Zalo / lưu Tệp) |
| Nhập Excel | Hàng hóa, nhà cung cấp, khách hàng, đơn hàng từ ứng dụng Tệp (.xlsx / .csv), cùng cột và quy tắc với web; kiểm tra trước khi ghi |
| Nhân viên | Tạo tài khoản (không bị đăng xuất), quyền chi tiết + mẫu nhanh, đặt lại mật khẩu, khóa / kích hoạt, xóa (quản trị viên) |
| Cài đặt cửa hàng | Thông tin hộ kinh doanh, bill, thuế, ngưỡng cận date, máy chủ ảnh (kiểm tra kết nối) |

Mọi chức năng ẩn / hiện theo **quyền chi tiết** của nhân viên; máy chủ kiểm tra lại quyền ở mọi thao tác.

## Không có trên iOS (theo phương án kết nối thẳng máy chủ)
- Chế độ "chỉ lưu trong máy", dữ liệu dùng thử, sao lưu ra file trong máy, màn hình thử hiệu năng: không cần khi dữ liệu nằm trên máy chủ.
- Giao diện tiếng Anh (app iOS hiện chỉ tiếng Việt).
- Công cụ chuyển ảnh cũ sang Cloudflare R2: dùng trên bản web (Cài đặt).

## Khi gặp lỗi biên dịch
Mở Issue navigator (⚠ cột trái), chụp danh sách lỗi gửi lại.
