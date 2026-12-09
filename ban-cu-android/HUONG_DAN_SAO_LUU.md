# Sao lưu & khôi phục toàn bộ dữ liệu máy chủ

Sao lưu **toàn bộ dữ liệu trên máy chủ Supabase** thành một file `.json.gz` về máy tính / điện thoại, và khôi phục lại khi cần.
Có trên **web**, **app quản lý Android** (chế độ máy chủ) và **app quản lý iOS**. Chỉ **quản trị viên** dùng được.
File tạo ở nơi nào cũng khôi phục được ở nơi khác (VD sao lưu trên web, khôi phục bằng iPhone).

## 1. Cập nhật máy chủ (bắt buộc, làm một lần)
Supabase › **SQL Editor** › New query › dán **toàn bộ** `server/schema.sql` mới › **Run**.
(File chạy lại được nhiều lần, không mất dữ liệu. Bản mới thêm 3 hàm `restore_begin`, `restore_rows`, `restore_finish`.)

Sau đó cập nhật các ứng dụng:
- **Web**: kéo thả lại thư mục `web` lên Netlify.
- **Android**: tăng `versionCode` trong `app/build.gradle.kts`, build bản release, cài đè.
- **iOS**: thêm 2 file mới vào dự án Xcode (xem mục 5).

## 2. Sao lưu
| Ở đâu | Cách làm | File lưu ở đâu |
|---|---|---|
| Web | Menu **Sao lưu & khôi phục** › **Sao lưu ngay** | Thư mục Tải xuống của trình duyệt |
| Android | **Thêm › Sao lưu & khôi phục** › thẻ *Sao lưu toàn bộ máy chủ* › **Sao lưu máy chủ về file** | Chọn nơi lưu (nên chọn Google Drive) |
| iOS | **Thêm › Sao lưu & khôi phục** › **Sao lưu ngay** | Bảng chia sẻ hiện ra: Lưu vào Tệp / Google Drive / gửi Zalo, email |

Tên file dạng `beautystore-saoluu-20261112-2130.json.gz`. File gồm: cài đặt cửa hàng, danh mục, nhà cung cấp, khách hàng, sản phẩm, lô hàng (tồn kho, HSD), phiếu nhập, hóa đơn, nhật ký điểm, hạng, quà, phiếu đổi quà, khuyến mại, bài đăng, hàng khuyến mại, đơn giữ hàng; kèm danh sách nhân viên và tài khoản app khách để tham khảo.

**Không có trong file:** ảnh sản phẩm (đã nằm trên kho ảnh Supabase / Cloudflare R2, file chỉ giữ đường dẫn) và mật khẩu đăng nhập.

**Nên làm:** sao lưu mỗi ngày hoặc mỗi tuần, cất ở 2 nơi (máy tính + Google Drive / USB). Gói Supabase miễn phí **không tự sao lưu**.

## 3. Khôi phục
1. Nên **tạm ngừng bán** trên mọi máy trong lúc khôi phục (vài phút).
2. Mở **Sao lưu & khôi phục** › **Chọn file sao lưu** › xem số dòng trong file so với hiện tại.
3. Gõ **KHOI PHUC** để xác nhận › **Khôi phục**.
4. Ứng dụng tự làm 2 bước:
   - **Bước 1:** sao lưu dữ liệu hiện tại thành file `beautystore-truoc-khoi-phuc-....json.gz` (web: tải về máy; Android / iOS: lưu trong app, có nút chia sẻ). Chọn nhầm file thì khôi phục lại bằng file này.
   - **Bước 2:** xóa dữ liệu bán hàng trên máy chủ rồi nạp lại từ file.
5. Xong: app Android (chế độ máy chủ) tự xóa bản sao trong máy và tải lại toàn bộ trong khoảng 15 giây; web và iOS thấy dữ liệu mới ngay.

**Giữ nguyên khi khôi phục:** tài khoản đăng nhập nhân viên, tài khoản app khách, quyền nhân viên.

**Nếu bị ngắt giữa chừng** (mất mạng, đóng trang): dữ liệu có thể thiếu. Web hiện cảnh báo đỏ "Lần khôi phục trước chưa hoàn tất". Cứ **chọn lại file và khôi phục lần nữa** — làm lại nhiều lần đều an toàn.

## 4. Định dạng file (cho người phát triển)
JSON nén gzip:
```json
{ "format": "beautystore-backup", "version": 1, "created_at": 1794450000000, "created_by": "admin",
  "source": "web | android | ios", "counts": { "products": 3438, ... },
  "tables": { "products": [ { ...một dòng y như trên máy chủ... } ], ... } }
```
- Bảng nạp lại khi khôi phục: `public.backup_restore_tables()` trên máy chủ (trùng danh sách trong `web/js/pages/backup.js`, `cloud/ServerBackup.kt`, `Core/Backup.swift`). Thêm bảng mới thì sửa cả 4 chỗ.
- Máy chủ chỉ nạp các cột có trong file **và** có trong bảng, nên file cũ vẫn khôi phục được sau khi thêm cột mới.
- Khôi phục: `restore_begin('KHOI PHUC')` → `restore_rows(bảng, mảng ≤ 1.000 dòng)` nhiều lần → `restore_finish(thông tin file)`. Cả 3 hàm chỉ cho quản trị viên.
- `restore_finish` đặt lại bộ đếm mã tự tăng, ghi `store_settings.last_restore` và đổi `data_epoch` (app Android thấy mã đổi sẽ tải lại toàn bộ).

## 5. Mã nguồn đã thêm / sửa
| Thành phần | File |
|---|---|
| Máy chủ | `server/schema.sql`: `touch_updated_at` (giữ thời gian khi khôi phục), mục *SAO LƯU & KHÔI PHỤC* cuối file |
| Web | `web/js/pages/backup.js` (mới), `web/js/main.js` (thêm menu) |
| Android | `cloud/ServerBackup.kt` (mới), `ui/screens/ServerBackupCard.kt` (mới), `ui/screens/BackupScreen.kt` (hiện thẻ khi ở chế độ máy chủ), `res/xml/file_paths.xml` (chia sẻ bản tự sao lưu) |
| iOS | `Core/Backup.swift` (mới), `UI/BackupView.swift` (mới), `Core/AppState.swift` (route `.backup`), `UI/MainTabView.swift`, `UI/MoreView.swift` (thêm mục menu) |

**iOS – thêm file vào Xcode:** kéo `Core/Backup.swift` và `UI/BackupView.swift` vào đúng nhóm trong Xcode (tick *Copy items if needed* và target **BeautyStoreQuanLy**); 3 file sửa (`AppState.swift`, `MainTabView.swift`, `MoreView.swift`) chép đè bản cũ.
Tùy chọn: trong target › Info thêm `UIFileSharingEnabled = YES` và `LSSupportsOpeningDocumentsInPlace = YES` để thư mục `SaoLuu` của app hiện trong app **Tệp**.
