# Phiên bản các thành phần BeautyStore

Cập nhật bảng này **mỗi lần phát hành** một thành phần. Năm thành phần dùng chung một máy chủ Supabase, nên khi đổi `server/schema.sql` hãy ghi rõ bản app / web nào cần đi kèm.

## Phiên bản hiện tại

| Thành phần | Thư mục | Phiên bản | Ghi số phiên bản ở đâu |
|---|---|---|---|
| App quản lý Android | `app/` | **1.20.1** (versionCode 30) | `app/build.gradle.kts` → `versionCode`, `versionName` |
| App khách Android | `customer/` | **1.6.1** (versionCode 9) | `customer/build.gradle.kts` |
| App quản lý iOS | `ios/BeautyStoreQuanLy/` | *chưa ghi* | Xcode → target → General → Version / Build |
| App khách iOS | `ios/BeautyStoreKhach/` | *chưa ghi* | Xcode → target → General → Version / Build |
| Web quản lý | `web/` | *chưa ghi* | Bảng này (đăng lên Netlify ngày nào thì ghi ngày đó) |
| Máy chủ | `server/schema.sql` | *chưa ghi* | Bảng này (ngày chạy schema.sql lần gần nhất trên Supabase) |
| Kho ảnh | `cloudflare-r2/worker.js` | *chưa ghi* | Bảng này |

> Gợi ý: iOS đặt cùng số với Android tương ứng (quản lý 1.20.0, khách 1.6.1) để dễ đối chiếu.
> Web và máy chủ ghi theo ngày, VD `2026.11.12`.

## Quy tắc tăng phiên bản

- **Android**: mỗi bản cài cho cửa hàng phải tăng `versionCode` thêm 1, nếu không điện thoại từ chối cài đè.
- `versionName`: sửa lỗi nhỏ → tăng số cuối (1.20.0 → 1.20.1); thêm tính năng → tăng số giữa (1.20.1 → 1.21.0).
- **Máy chủ**: luôn chạy `schema.sql` **trước** khi phát hành app / web dùng hàm mới.

## Nhật ký thay đổi

Ghi mới nhất lên trên. Mỗi dòng: ngày · thành phần · phiên bản · thay đổi chính.

| Ngày | Thành phần | Phiên bản | Thay đổi |
|---|---|---|---|
| 2026-12-04 | App phụ LP Máy in (`mayin/`) | 1.0 | App nhỏ để web quản lý trên điện thoại Android in thẳng ra máy in nhiệt trong mạng Wi-Fi. File cài: `lp-may-in.apk` trong thư mục web quản lý. |
| 2026-12-03 | App quản lý Android | 1.20.1 | Đăng xuất trên app chỉ đăng xuất máy đó, không làm web / máy khác cùng tài khoản bị thoát. |
| 2026-11-28 | Web (trang khách) | — | **Thêm ra màn hình chính điện thoại** (như app): trang khách có biểu tượng, `manifest.json`, `sw.js`. Android Chrome: nút "Thêm vào màn hình chính"; iPhone: hướng dẫn 3 bước (Safari → Chia sẻ → Thêm vào MH chính); mở trong Zalo / Facebook thì hướng dẫn mở bằng trình duyệt. Mã QR in cho khách quét: `qr/QR-cai-dat-BeautyStore.png` / `-A5.pdf` (trỏ tới `mploanphuong-kh.netlify.app/?cai=1`, quét xong tự hiện hướng dẫn). |
| 2026-11-28 | Web (trang khách) | — | **Trang web cho khách hàng** `web/khach/` (thư mục tự chạy độc lập, có sẵn `vendor/` và `config.js` riêng: đăng riêng lên Netlify tại `mploanphuong-kh.netlify.app`, hoặc đi kèm thư mục web tại `/khach/`), đủ tính năng như app khách: đăng nhập / đăng ký bằng SĐT, trang chủ (thẻ thành viên, danh mục, thông báo, đang giảm giá, bán chạy, hàng mới), sản phẩm (tìm không dấu, lọc nhóm / danh mục con / còn hàng / thương hiệu, sắp xếp, cuộn tải thêm), chi tiết sản phẩm (điểm dự kiến theo hạng, hỏi shop qua Zalo), ưu đãi + tin từ shop, giỏ giữ hàng / đặt giao hàng, đơn giữ hàng (mã QR, hủy), thành viên (mã QR, điểm, hành trình hạng, lịch sử điểm, cập nhật ngày sinh / giới tính, đổi mật khẩu), xác minh tại shop, đổi quà + phiếu quà, lịch sử mua hàng, mini game (tự đăng nhập). Máy tính: thanh menu trên; điện thoại: thanh dưới như app, cài được ra màn hình chính. Không cần chạy SQL mới. |
| 2026-11-26 | Máy chủ, web, app quản lý Android + iOS | — | **Đơn tạm khi bán hàng**: đang bán dở bấm **💾 Lưu tạm** (web: dưới giỏ hàng; app: màn Thanh toán) để lưu giỏ + khách + giảm giá / điểm / phương thức / tiền khách đưa / ghi chú. Nút **📋 Đơn tạm** ở màn Bán hàng: nhân viên thấy đơn của mình, quản trị viên thấy đơn của mọi nhân viên; bấm Tiếp tục để nạp lại giỏ (tính theo giá, tồn kho, suất ưu đãi hiện tại và báo nếu có thay đổi), thanh toán xong đơn tạm tự xóa. Mã đơn tạm DT00001… Phải chạy `server/pos_drafts.sql` (đã gộp vào schema.sql). App Android dùng riêng trong máy (không máy chủ) lưu đơn tạm trong máy. |
| 2026-11-16 | Máy chủ, web, game | — | Giải đấu: **trừ điểm ngay trong ván khi bị chặt** (heo đen / heo đỏ / tứ quý - đôi thông, quản lý đặt số điểm), người chặt được cộng; chặt chồng tính lần mới. Bàn chơi hiện điểm giải từng người. Phải chạy `server/tienlen_chat.sql` (đã gộp vào schema.sql). |
| 2026-11-16 | Máy chủ, web, game, app quản lý Android + iOS | — | **Giải đấu Tiến lên tính điểm để trao quà**: quản lý tạo giải (thời gian, điểm khởi đầu, số ván tối đa / tối thiểu, điểm cộng trừ theo hạng, giải thưởng theo thứ hạng). Khách thấy điểm giải, hạng, giải thưởng trong game. Tổng kết: tạo phiếu quà (Quà của tôi) + thông báo riêng cho người đạt giải. Phải chạy `server/tienlen_giai.sql` (đã gộp vào schema.sql). |
| 2026-11-16 | Máy chủ, web, app quản lý Android + iOS | — | Mục **Mini game** cho nhân viên: thống kê ván / người chơi theo ngày, bảng xếp hạng tuần / tháng kèm SĐT để trao quà, nút Mở game (tự đăng nhập bằng tài khoản nhân viên, chơi cùng khách). Phải chạy `server/tienlen_quanly.sql` (đã gộp vào schema.sql). |
| 2026-11-16 | Web (game), app khách Android + iOS | — | Mini game mở **ngay trong app khách** (Android WebView, iOS màn hình toàn phần) và **tự đăng nhập** bằng tài khoản app (gửi mã truy cập ngắn hạn, không cần nhập SĐT / mật khẩu). Mở game bằng trình duyệt ngoài vẫn đăng nhập như cũ. |
| 2026-11-16 | Web (game) | — | Âm thanh game **chân thật**: giọng người đọc tiếng Việt thu sẵn (2 giọng nữ / nam theo ghế, thư mục `web/game/audio`), tiếng bài thật (Kenney Casino Audio, CC0): xào bài, đặt bài, chặt, bỏ lượt, chip khi thắng. Báo "Còn một lá!". Không còn dùng giọng đọc máy. |
| 2026-11-15 | Web (game) | — | Mini game Tiến lên có **âm thanh tiếng Việt**: đọc bài vừa đánh ("Đôi già", "Sảnh 4 lá, tới đầm", "Chặt heo!", "Qua"…), báo về nhất / thắng ván, tiếng lá bài, chuông tới lượt; nút 🔊 bật / tắt. |
| 2026-11-15 | Máy chủ, web, app khách Android + iOS | — | **Mini game Tiến lên miền Nam** (trang `/game`): chơi với máy (không cần đăng nhập), chơi với khách hàng khác (đăng nhập tài khoản app khách, mã bàn 6 số, link mời), bảng xếp hạng tuần / tháng. Chỉ chơi vui, không cược. App khách có ô "Mini game Tiến lên" ở trang chủ. Phải chạy `server/tienlen.sql` (đã gộp vào schema.sql). |
| 2026-11-14 | Web, app quản lý + app khách (Android, iOS) | — | Ô **ngày sinh** tự chèn dấu "/" khi gõ: 02 → 02/, 0213 → 02/13/, 02131984 → 02/13/1984 (gõ 2/ tự thành 02/). Bàn phím số. |
| 2026-11-13 | Web | — | **Đồng bộ KiotViet tự động** (thẻ ⚡ Tự động): phiếu nhập → hàng hóa (tạo mới, đổi tên / giá / ngừng bán, ảnh) → hóa đơn → hủy hóa đơn đã hủy → đối chiếu tồn kho, nút chỉnh tồn theo KiotViet. Chạy bằng tác vụ lịch của Claude 2 lần mỗi ngày (12:47, 22:47); chỉ lưu file khi có thay đổi. |
| 2026-11-13 | Máy chủ, web, Worker 1.2.0 | — | **Đồng bộ phiếu nhập hàng KiotViet** (thẻ Phiếu nhập hàng trong Đồng bộ KiotViet): giữ mã + ngày phiếu, cộng kho theo lô, tạo mới nhà cung cấp / sản phẩm chưa có, bỏ qua phiếu đã nhập tay hoặc trước ngày chuyển tồn đầu kỳ. Hóa đơn: ghép khách không có SĐT theo tên. Phải chạy lại `server/schema.sql` (hàm `import_receipts`), dán lại `worker.js` nếu dùng API. |
| 2026-11-12 | Web | — | Đồng bộ KiotViet: **nhập từ file Excel** (File chi tiết), tự nhận ra hóa đơn **đã nhập tay** trên BeautyStore (bỏ qua để không trừ kho 2 lần). Sửa trình đọc .xlsx bỏ ký tự BOM. Đã nhập 60 hóa đơn KiotViet 10–12/11. |
| 2026-11-12 | Web, Worker 1.1.0 | — | **Đồng bộ hóa đơn KiotViet** (menu Đồng bộ KiotViet): chọn ngày, ghép SP theo mã hàng / mã vạch / tên, trừ kho theo lô, không trùng. Cần dán lại `cloudflare-r2/worker.js` và thêm 3 biến KIOTVIET_*. Xem `HUONG_DAN_KIOTVIET.md`. |
| 2026-11-12 | Máy chủ, app khách Android + iOS | — | Tìm kiếm không dấu (`v_catalog.search_text`), lọc thương hiệu (`v_brands`), sắp xếp giá, mặc định ẩn hàng hết; thẻ Chat thay bằng thẻ Giỏ hàng (nút Hỏi shop ở trang chủ / sản phẩm, chép sẵn tên sản phẩm); nút QR thẻ thành viên (iOS); ẩn Đổi quà khi chưa có quà; Sản phẩm cùng loại. Phải chạy lại `server/schema.sql`. |
| 2026-11-12 | Web, iOS quản lý | — | Tổng quan đếm đúng *Sắp hết hàng* và *Hết hàng* (trước đây luôn hiện tối đa 6 / 8). Web: danh sách khách báo "Hiển thị x / tổng" + nút Tải thêm; Bán hàng mặc định ẩn hàng đã hết (bỏ chọn để hiện), nhắc nhập SĐT khách để tích điểm. |
| 2026-11-12 | Máy chủ, web, Android quản lý, iOS quản lý | — | **Sao lưu & khôi phục toàn bộ dữ liệu máy chủ** (file `.json.gz` dùng chung). Phải chạy lại `server/schema.sql`. Xem `HUONG_DAN_SAO_LUU.md`. |
| 2026-11-12 | Web | — | Đóng gói sẵn thư viện (Preact, htm, supabase-js, JSZip) vào `web/js/vendor/`, không còn tải từ esm.sh. Đăng lại thư mục `web` lên Netlify để áp dụng. |
| 2026-11 | Máy chủ, web, Android, iOS | Android quản lý 1.20.0, khách 1.6.0 | Cây danh mục nhóm lớn → danh mục con (`HUONG_DAN_DANH_MUC.md`, `server/phan_loai_danh_muc.sql`). |
| 2026-11 | iOS | — | App quản lý iOS bản đầy đủ; app khách iOS. |
| 2026-11 | Kho ảnh | — | Chuyển ảnh sản phẩm sang Cloudflare R2. |
