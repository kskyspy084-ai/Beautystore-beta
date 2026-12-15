# Giữ Chrome máy trạm luôn chạy + tắt máy từ xa

Tiện ích **BeautyStore - Hỗ trợ chuyển KiotViet** chỉ tự chuyển hóa đơn khi Chrome đang chạy. Công cụ này giữ Chrome luôn chạy trên máy ở cửa hàng, kể cả khi nhân viên quên mở hoặc lỡ đóng Chrome.

## Cách hoạt động

- Trong Chrome luôn có một **cửa sổ "BeautyStore máy trạm"** thu nhỏ dưới thanh tác vụ. Cửa sổ này là trang của tiện ích: hiện tình trạng máy trạm (đã đăng nhập chưa, đang chờ hay đang xuất hóa đơn).
- **Lỡ đóng cửa sổ máy trạm:** khoảng 1 phút sau tiện ích tự mở lại, vẫn thu nhỏ, không chiếm màn hình.
- **Đóng hết Chrome / Chrome bị tắt:** trong vòng 20 giây công cụ tự mở lại Chrome, chỉ với cửa sổ máy trạm thu nhỏ.
- **Chrome hoặc trang bị treo:** tiêu đề cửa sổ có giờ, cập nhật mỗi phút. Giờ đứng quá 5 phút thì công cụ đóng cửa sổ đó để mở lại. Nếu vẫn treo thêm 3 phút thì công cụ tắt hẳn Chrome rồi mở lại.
- **Bật máy / đăng nhập Windows:** công cụ tự chạy và mở Chrome sau khoảng 45 giây.
- Mở tab mới trong cửa sổ máy trạm thì tab đó tự được chuyển sang cửa sổ khác. Vì vậy cửa sổ máy trạm luôn chỉ có 1 trang.
- Công cụ cũng giữ chương trình **nhận lệnh tắt máy từ xa**: nếu chương trình đó đã cài mà bị tắt, công cụ tự chạy lại.
- Biểu tượng chữ **"HĐ"** màu xanh ở khay hệ thống (góc phải thanh tác vụ). Bấm chuột phải để xem tình trạng, mở cửa sổ máy trạm, tạm dừng 30 phút hoặc xem nhật ký.

## Cài trên máy ở cửa hàng (làm 1 lần)

1. **Cài tiện ích** (nếu chưa có), bản **1.16.0** trở lên:
   Chrome › `chrome://extensions` › bật **Chế độ dành cho nhà phát triển** › **Tải tiện ích đã giải nén** › chọn thư mục `chrome-extension/kiotviet-transfer`.
   Đã có bản cũ thì bấm nút **Tải lại** (mũi tên vòng) ở thẻ tiện ích.
2. Trong Chrome đó: **đăng nhập KiotViet**, rồi bấm biểu tượng tiện ích › **đăng nhập máy trạm** › bật **Máy này tự xuất HĐ**.
3. Chép cả thư mục `cong cu/giu-chrome-may-tram` sang máy, bấm đúp **`cai-dat.cmd`**. Không cần quyền quản trị.
   - Windows cảnh báo thì bấm **More info › Run anyway**.
   - Cuối màn hình cài sẽ có phần kiểm tra. Cần thấy dòng `Tien ich: ho so ...`. Nếu thấy "CHUA THAY", làm lại bước 1.
4. Nên để máy **không tự ngủ** khi cắm điện: Cài đặt Windows › Hệ thống › Nguồn › Màn hình và chế độ ngủ › "Đưa thiết bị vào chế độ ngủ" = **Không bao giờ**. Màn hình tắt thì không sao.

Cài xong:
- Windows sẽ tự chạy công cụ mỗi khi đăng nhập. Có thêm một lịch Windows chạy 5 phút/lần, để công cụ bị tắt vì lý do gì thì cũng tự bật lại.
- Bộ cài tự gỡ công cụ cũ "Giữ trang mở" nếu máy có cài. Công cụ cũ mở tab web quản lý / KiotViet ngay trên cửa sổ đang dùng.

## Chế độ ẩn hẳn (không thấy Chrome trên màn hình)

Cài bằng **`cai-dat-an-han.cmd`** thay cho `cai-dat.cmd`.
- Chrome máy trạm là một Chrome **riêng**: thư mục dữ liệu riêng `%LOCALAPPDATA%\BeautyStore\ChromeMayTram`, tách khỏi Chrome của nhân viên.
- Mọi cửa sổ của Chrome này đều bị giấu: không hiện trên màn hình, không có trên thanh tác vụ, nhân viên không lỡ đóng được. Cửa sổ KiotViet mà tiện ích mở ra để xuất hóa đơn cũng bị giấu ngay.
- Chrome thường của nhân viên không bị đụng tới: vẫn mở, đóng, dùng bình thường.
- Các việc tự mở lại khi tắt, treo, sau khi bật máy vẫn như chế độ thường.

**Làm 1 lần sau khi cài** (Chrome riêng chưa có gì):
1. Cài xong, Chrome máy trạm tự hiện ra ở trang `chrome://extensions` trong 30 phút. Nếu không thấy: bấm chuột phải biểu tượng **"HĐ"** › **Hiện Chrome máy trạm**.
2. Trong Chrome đó: bật **Chế độ dành cho nhà phát triển** › **Tải tiện ích đã giải nén** › chọn thư mục `chrome-extension/kiotviet-transfer`.
3. Vẫn trong Chrome đó: mở KiotViet và **đăng nhập KiotViet**. Bấm biểu tượng tiện ích › **đăng nhập máy trạm** › bật **Máy này tự xuất HĐ**.
4. Bấm chuột phải "HĐ" › **Ẩn Chrome máy trạm ngay**. Nếu không bấm, 30 phút sau Chrome tự ẩn.
5. **Quan trọng:** trong Chrome **thường** của nhân viên (nếu trước đây đã cài tiện ích ở đó), mở tiện ích và **tắt "Máy này tự xuất HĐ"**. Mở cửa sổ "BeautyStore máy trạm" ở đó và bấm **Thôi giữ cửa sổ này**. Nếu không, sẽ có 2 máy trạm cùng nhận hóa đơn và có thể xuất trùng.

Cần xem cửa sổ KiotViet hoặc đăng nhập lại: "HĐ" › **Hiện Chrome máy trạm** (hiện 30 phút rồi tự ẩn lại).
Quay về chế độ thường: chạy lại `cai-dat.cmd`.

## Tắt máy từ xa

Đã có sẵn trong **web quản lý › Cài đặt › Tắt máy quầy từ xa**. Cần tài khoản quản trị.
- Lần đầu: bấm **+ Thêm máy**, chép file `cai-tat-may-tu-xa-....cmd` vừa tải sang máy ở cửa hàng, bấm đúp để chạy, cài xong thì xóa file đó (file có mã bí mật của máy).
- Muốn tắt máy: bấm **⏻ Tắt máy**. Máy nhận lệnh trong khoảng 15 giây, hiện thông báo rồi tắt sau 30 giây. Bấm **Hủy tắt** nếu đổi ý.
- An toàn: máy ở cửa hàng chỉ **gọi ra** máy chủ Supabase để hỏi lệnh, không mở cổng nào cho internet gọi vào. Chỉ quản trị viên đã đăng nhập mới ra lệnh được. Mỗi máy có mã bí mật riêng. Lệnh cũ hơn 3 phút bị bỏ qua, nên máy bật lại hôm sau không bị tắt nhầm.

## Kiểm tra / xử lý sự cố

- Xem tình trạng: bấm chuột phải biểu tượng "HĐ", hoặc chạy
  `powershell -ExecutionPolicy Bypass -File "%LOCALAPPDATA%\BeautyStore\giu-chrome-may-tram.ps1" -KiemTra`
- Nhật ký: `%LOCALAPPDATA%\BeautyStore\giu-chrome-may-tram.log`
- Cửa sổ máy trạm báo **CHƯA ĐĂNG NHẬP**: đăng nhập máy trạm ngay trong cửa sổ đó.
- Máy có nhiều hồ sơ Chrome: công cụ tự tìm hồ sơ có cài tiện ích BeautyStore. Chỉ cài tiện ích ở **một** hồ sơ.

## Gỡ bỏ

Bấm đúp `go-bo.cmd`. Sau đó mở cửa sổ "BeautyStore máy trạm" trong Chrome và bấm **Thôi giữ cửa sổ này**, để tiện ích không tự mở lại cửa sổ đó nữa.
