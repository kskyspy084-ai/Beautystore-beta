# App khách hàng BeautyStore cho iPhone (SwiftUI)

App iOS dùng **cùng máy chủ Supabase và cùng các hàm** với app khách Android: tài khoản, điểm, hạng, quà, đơn giữ hàng dùng chung hoàn toàn.
Khách đăng ký trên iPhone được quầy xác minh y như khách Android.

- Yêu cầu: iPhone chạy **iOS 16 trở lên**; Mac có **Xcode 15 hoặc mới hơn**.
- Mã nguồn: thư mục `BeautyStoreKhach/` (16 file Swift, không dùng thư viện ngoài).

## 1. Chạy lại máy chủ (một lần)
Supabase > SQL Editor > chạy toàn bộ `server/schema.sql` mới nhất (có hàm `delete_my_account` cho chức năng Xóa tài khoản mà Apple bắt buộc).

## 2. Tạo dự án Xcode
1. Xcode > **File > New > Project...** > iOS > **App** > Next.
2. Điền:
   - Product Name: `BeautyStoreKhach`
   - Team: chọn Apple ID của bạn (thêm ở Xcode > Settings > Accounts nếu chưa có)
   - Organization Identifier: VD `vn.tenshop` (mã gói sẽ là `vn.tenshop.BeautyStoreKhach`)
   - Interface: **SwiftUI** · Language: **Swift** · Storage: **None** · bỏ chọn Include Tests (không bắt buộc)
3. Chọn nơi lưu > Create.
4. Ở cột trái (Project navigator), **xóa** 2 file Xcode tự tạo: `ContentView.swift` và `BeautyStoreKhachApp.swift` > chọn **Move to Trash**.
5. Mở Finder, kéo **toàn bộ nội dung** thư mục `BeautyStoreKhach/` (file `BeautyStoreKhachApp.swift` + 2 thư mục `Core`, `UI`) thả vào nhóm `BeautyStoreKhach` trong Project navigator.
   Hộp thoại hiện ra: tick **Copy items if needed**, chọn **Create groups**, tick target **BeautyStoreKhach** > Finish.
6. Bấm vào dự án (dòng trên cùng) > target **BeautyStoreKhach** > tab **General**:
   - **Minimum Deployments: iOS 16.0**
   - **Display Name**: `BeautyStore` (tên hiện dưới biểu tượng)
   - Device Orientation: chỉ để **Portrait** (khuyên dùng)

## 3. Chạy thử
- **Trên máy ảo**: chọn một iPhone ở thanh trên (VD iPhone 15) > bấm ▶ (Cmd+R).
- **Trên iPhone thật**:
  1. Cắm cáp, mở khóa iPhone, chọn **Tin cậy máy tính này**. iOS 16+: bật **Cài đặt > Quyền riêng tư & Bảo mật > Chế độ nhà phát triển** rồi khởi động lại máy.
  2. Xcode > target > **Signing & Capabilities** > tick *Automatically manage signing*, Team = Apple ID của bạn.
  3. Chọn iPhone ở thanh trên > ▶.
  4. Lần đầu trên iPhone: **Cài đặt > Cài đặt chung > Quản lý VPN & Thiết bị** > tin cậy nhà phát triển (Apple ID của bạn).
  - Apple ID miễn phí: app chạy được **7 ngày**, sau đó cắm máy chạy lại từ Xcode.

## 4. Biểu tượng app
Project navigator > `Assets.xcassets` > **AppIcon** > kéo ảnh **1024×1024 px** (PNG, không trong suốt) vào ô.

## 5. Đưa app tới khách (TestFlight / App Store)
1. Đăng ký **Apple Developer Program** (99 USD/năm) tại developer.apple.com.
2. **appstoreconnect.apple.com** > My Apps > **+** > New App: tên, ngôn ngữ Tiếng Việt, Bundle ID đã tạo, SKU tùy ý.
3. Xcode: chọn đích **Any iOS Device (arm64)** > **Product > Archive** > Organizer hiện ra > **Distribute App** > App Store Connect > Upload.
4. **TestFlight** (thử với khách thật trước khi lên App Store): App Store Connect > TestFlight > thêm người thử bằng email (tối đa 100 người nội bộ, 10.000 người qua liên kết công khai sau khi Apple duyệt bản thử).
5. **Gửi duyệt App Store** cần chuẩn bị:
   - Ảnh chụp màn hình iPhone 6,7" và 6,5" (chụp từ máy ảo bằng Cmd+S).
   - Mô tả, từ khóa, **đường dẫn Chính sách quyền riêng tư** (bắt buộc; một trang web đơn giản nêu app thu thập số điện thoại, họ tên, ngày sinh, giới tính để quản lý thành viên tích điểm).
   - **App Privacy**: khai báo thu thập Tên, Số điện thoại, Ngày sinh (dùng cho chức năng app, gắn với danh tính, không dùng quảng cáo).
   - **App Review Information**: tạo sẵn **một tài khoản khách đã xác minh** (có điểm, có quà để đổi) và ghi số điện thoại + mật khẩu vào ô *Sign-in information*, để người duyệt dùng thử đủ chức năng.
   - App đã có **Xóa tài khoản** (Thành viên > Xóa tài khoản) đúng quy định 5.1.1(v) của Apple.

## Chức năng (giống bản Android)
Đăng nhập / đăng ký bằng SĐT (ngày sinh, giới tính) · Trang chủ: thẻ thành viên, ô thông báo tự chuyển (bài riêng + banner + khuyến mại tích điểm), hàng giảm giá, sản phẩm mới ·
Sản phẩm: tìm kiếm, danh mục, chi tiết (giá ưu đãi, số suất, điểm được cộng) · Ưu đãi: khuyến mại / giảm giá / thanh lý, khuyến mại tích điểm, tin từ shop ·
Thành viên: thẻ QR (BSC:), điểm, hành trình hạng, thông tin cá nhân, đổi mật khẩu, **xóa tài khoản**, đăng xuất · Xác minh tài khoản (QR BSK:, tự nhận biết khi quầy đã quét) ·
Đổi quà, phiếu quà QR (QT-), hủy phiếu hoàn điểm · Đơn hàng đã mua · Giỏ giữ hàng, gửi đơn giữ / giao hàng, đơn giữ hàng QR (GH-), hủy đơn · Chat: nhắn Zalo, gọi shop.

Phiên đăng nhập lưu trong **Keychain** (kho bảo mật của iOS) và tự gia hạn.

## Khi gặp lỗi biên dịch
- "Cannot find 'X' in scope": file chứa X chưa được thêm vào target > chọn file > khung bên phải (File inspector) > tick target BeautyStoreKhach.
- Lỗi khác: mở **Issue navigator** (biểu tượng tam giác ⚠ ở cột trái), chụp màn hình danh sách lỗi gửi lại để sửa.
