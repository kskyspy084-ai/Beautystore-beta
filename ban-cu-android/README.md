# BeautyStore – Phần mềm bán hàng mỹ phẩm

Hệ thống quản lý cửa hàng mỹ phẩm gồm **app quản lý và app khách trên Android và iPhone, bản web quản lý**, dùng chung một máy chủ Supabase. Điểm chính: quản lý **hạn sử dụng theo lô**, bán theo nguyên tắc **hết hạn trước – xuất trước (FEFO)**, lãi tính theo đúng giá vốn từng lô, tích điểm và đổi quà cho khách.

## Tổng quan hệ thống

```
 App quản lý Android ─┐ (chế độ máy chủ: bản sao trong máy, đồng bộ 15 giây/lần)
 App quản lý iOS ─────┤
 Web quản lý ─────────┼──▶ Supabase (PostgreSQL): dữ liệu, phân quyền, nghiệp vụ bán / nhập / hủy / tích điểm
 App khách Android ───┤
 App khách iOS ───────┘
 Ảnh sản phẩm ──▶ Cloudflare Worker ──▶ kho R2 (chỉ nhân viên tải lên; khách xem trực tiếp)
```

| Thành phần | Thư mục | Công nghệ | Hướng dẫn |
|---|---|---|---|
| App quản lý Android | `app/` | Kotlin, Jetpack Compose, Room | README này |
| App khách Android | `customer/` | Kotlin, Jetpack Compose | mục *App khách hàng* bên dưới |
| App quản lý iOS | `ios/BeautyStoreQuanLy/` | SwiftUI, iOS 16+ | `ios/HUONG_DAN_QUAN_LY_IOS.md` |
| App khách iOS | `ios/BeautyStoreKhach/` | SwiftUI, iOS 16+ | `ios/HUONG_DAN_IOS.md` |
| Web quản lý | `web/` | Preact + htm, không cần build (thư viện đóng gói sẵn ở `web/js/vendor/`) | `server/HUONG_DAN.md` |
| Máy chủ | `server/` | Supabase (PostgreSQL, RLS, hàm RPC) | `server/HUONG_DAN.md` |
| Kho ảnh | `cloudflare-r2/` | Cloudflare Worker + R2 | `cloudflare-r2/HUONG_DAN.md` |
| Máy chủ ảnh tại cửa hàng (tạm ngừng) | `image-server/` | Node.js + Docker + Cloudflare Tunnel | `image-server/HUONG_DAN.md` |
| Công cụ đo tải | `tools/benchmark/` | Python | `tools/benchmark/README.md` |

- **Cây danh mục** (nhóm lớn → danh mục con): `HUONG_DAN_DANH_MUC.md`.
- **Phiên bản và nhật ký thay đổi** của từng thành phần: `PHIEN_BAN.md`.
- **Sao lưu & khôi phục toàn bộ dữ liệu máy chủ** (web, Android, iOS): `HUONG_DAN_SAO_LUU.md`.
- App Android có thêm **chế độ chỉ trong máy** (offline, không cần máy chủ). App iOS và web luôn kết nối máy chủ.

Phần dưới đây mô tả app quản lý Android và các tính năng nghiệp vụ dùng chung.

## Cách mở dự án

1. Giải nén `BeautyStore.zip`, mở thư mục `BeautyStore` bằng **Android Studio** (Koala 2024.1 trở lên).
2. Chờ Gradle Sync (lần đầu cần mạng), bấm **Run ▶** (Android 8.0 trở lên).

| Tài khoản | Mật khẩu | Vai trò |
|---|---|---|
| admin | admin123 | Quản trị (giá vốn, lợi nhuận, báo cáo, nhân viên, hủy đơn, xuất hủy) |
| nhanvien | 123456 | Nhân viên bán hàng |

Dữ liệu mẫu: 19 sản phẩm mỹ phẩm (chăm sóc da, chống nắng, trang điểm, tóc, cơ thể, nước hoa, dụng cụ), nhiều lô với HSD khác nhau, **có sẵn lô đã hết hạn và lô cận date** để thấy ngay cảnh báo.

## Hạn sử dụng (tính năng chính)

**Quản lý theo lô.** Mỗi lần nhập kho một sản phẩm tạo ra một lô với số lô, hạn sử dụng (bắt buộc) và ngày sản xuất (tuỳ chọn), chọn bằng lịch. Cùng một sản phẩm có thể có nhiều lô với HSD khác nhau. Không cho nhập lô đã hết hạn; lô nhập về đã cận date sẽ có cảnh báo.

**Cảnh báo ở trang đầu.** Khung "Cảnh báo hạn sử dụng" liệt kê các lô **đã hết hạn** (đỏ) và **còn hạn dưới 90 ngày** (đỏ nếu ≤ 30 ngày, cam nếu ≤ 90 ngày), kèm số lô, HSD, số lượng và giá trị hàng bị ảnh hưởng. Ngưỡng 90 ngày đổi được trong **Cài đặt** (30/60/90/120/180 ngày).

**Bán hàng FEFO.** Khi bán, ứng dụng tự xuất từ lô có HSD gần nhất; một dòng hàng có thể tách thành nhiều lô trên hóa đơn. **Lô đã hết hạn không bán được**, số lượng "còn" ở màn hình bán hàng chỉ tính hàng còn hạn. Sản phẩm cận date có nhãn "HSD xx ngày" và bộ lọc "Cận date" để nhân viên ưu tiên tư vấn. Hóa đơn ghi số lô và HSD từng món.

**Màn hình Hạn sử dụng** (menu Thêm hoặc trang đầu): lọc đã hết hạn / dưới ngưỡng / dưới 30 ngày / tất cả lô; tổng số lượng và giá trị theo giá bán, giá vốn; quản trị viên **xuất hủy** lô hết hạn một chạm.

**Chi tiết sản phẩm** hiển thị từng lô (số lô, HSD, NSX, còn lại / đã nhập, giá nhập), tồn còn hạn và tồn đã hết hạn; quản trị viên điều chỉnh số lượng lô (kiểm kê, hàng hư hỏng, trả nhà cung cấp). Hủy đơn hàng trả hàng về đúng lô đã xuất.

Sản phẩm không có HSD (bông tẩy trang, mút, cọ...) tắt "Quản lý theo lô & hạn sử dụng" và quản lý theo số lượng như bình thường.

## Nguồn gốc hàng hóa & lợi nhuận chính xác

**Mọi sản phẩm đều quản lý theo lô.** Mỗi lần nhập kho, mỗi sản phẩm tạo một lô ghi rõ **nhà cung cấp, mã phiếu nhập, ngày nhập, giá nhập** (thêm số lô + HSD nếu có hạn sử dụng). Cùng một sản phẩm có thể có nhiều lô từ nhiều nhà cung cấp với giá khác nhau.

**Bán hàng xuất theo lô.** Có HSD: lô hết hạn sớm nhất trước (FEFO). Không có HSD: lô nhập trước xuất trước (FIFO). Mỗi lô xuất thành một dòng hóa đơn mang theo giá vốn và nhà cung cấp của chính lô đó.

**Giảm giá được phân bổ.** Giảm giá và tiền đổi điểm của đơn được chia cho từng dòng theo tỷ lệ tiền hàng (phần lẻ dồn vào dòng lớn nhất), nên tổng lãi các dòng khớp đúng lãi của đơn.

> Lãi của một dòng = đơn giá × số lượng − phần giảm giá phân bổ − giá nhập của lô × số lượng

**Xem ở đâu:**
- *Chi tiết sản phẩm*: từng lô với nhà cung cấp, ngày nhập, phiếu nhập, giá nhập; so sánh giá nhập giữa các nhà cung cấp (thấp nhất, cao nhất, gần nhất, nhãn "Giá tốt nhất"); lịch sử nhập hàng; giá vốn bình quân hàng đang tồn; kết quả bán thực tế (doanh thu thuần, giá vốn, lãi, tỷ suất).
- *Chi tiết hóa đơn* (quản trị): mỗi dòng hiện lô, HSD, nhà cung cấp, ngày nhập, giá vốn, phần giảm trừ và lãi của dòng.
- *Báo cáo*: tab **Theo sản phẩm** (sắp xếp theo lãi, doanh thu, số lượng, tỷ suất thấp nhất) và tab **Theo NCC** (doanh thu, giá vốn, lãi, tỷ trọng theo nguồn hàng).
- *Chi tiết nhà cung cấp*: sản phẩm đã cung cấp (khoảng giá, giá gần nhất), danh sách phiếu nhập, hàng còn tồn, doanh thu và lãi từ hàng của nhà cung cấp đó.
- *Phiếu nhập*: khi chọn sản phẩm sẽ hiện giá 3 lần nhập gần nhất, chạm để dùng lại giá.

## Giao diện

Phong cách mỹ phẩm: 6 bảng màu (Hồng phấn, Vàng hồng, Tím mọng, San hô, Xanh trà, Xanh biển) với gradient, nền ánh hồng nhẹ, bo góc mềm, chế độ tối. **Ảnh sản phẩm** chọn từ thư viện ảnh (tự thu nhỏ, xoay đúng chiều); sản phẩm chưa có ảnh hiển thị ảnh đại diện gradient pastel với chữ viết tắt thương hiệu. Trang đầu có thẻ doanh thu nổi bật, cảnh báo HSD, thao tác nhanh và top sản phẩm lãi cao.

Ảnh sản phẩm được đưa vào file sao lưu .zip.

## Các chức năng khác

Bán hàng: quét mã vạch bằng camera (CameraX + ML Kit, chạy offline, có đèn flash, quét liên tục, nhập mã tay) hoặc máy quét cầm tay USB/Bluetooth; tích/đổi điểm; giảm giá; tiền mặt, chuyển khoản, quẹt thẻ, ví điện tử. Sản phẩm: thương hiệu, xuất xứ, dung tích/màu, đơn vị tính, mã vạch, giá vốn bình quân. Đơn hàng, khách hàng, nhà cung cấp, nhập kho, báo cáo doanh thu/lợi nhuận/top bán chạy, nhân viên & phân quyền, sao lưu/khôi phục (Google Drive), giao diện sáng/tối, 6 màu chủ đạo, cỡ chữ, tiếng Việt/English.

## Cấu trúc mã nguồn

```
app/src/main/java/com/beautystore/app/
├── MainActivity.kt, AppContainer.kt (DI, phiên đăng nhập, giỏ hàng), Settings.kt
├── data/
│   ├── Entities.kt          # Bảng Room: Product, Batch (lô + HSD), Order, Receipt...
│   ├── Daos.kt              # Truy vấn, gồm tồn còn hạn và lô sắp hết hạn
│   ├── StoreRepository.kt   # Nghiệp vụ: FEFO, nhập theo lô, xuất hủy, dữ liệu mẫu
│   └── BackupManager.kt
├── i18n/                    # tr() và bản dịch tiếng Anh
├── scanner/                 # Màn hình quét mã vạch
├── util/Format.kt           # Tiền, ngày, tiện ích hạn sử dụng (Expiry)
└── ui/                      # Điều hướng, theme, component dùng chung, các màn hình
```

AGP 8.5.2, Gradle 8.7, Kotlin 2.0.21, Compose BOM 2024.09.03, Room 2.6.1, CameraX 1.3.4, ML Kit Barcode 17.3, Gson 2.11, Coil 2.7. minSdk 26, targetSdk 34.

## Đa ngôn ngữ

Chữ trên giao diện viết bằng tiếng Việt trong `tr("...")`; bản dịch tiếng Anh ở `i18n/EnStrings.kt`. Thêm câu mới: viết `tr("Câu tiếng Việt")` rồi thêm `"Câu tiếng Việt" to "English"` vào `EnStrings.kt`.

## Phát hành bản chính thức cho cửa hàng

Chạy bằng nút **Run** là **bản Debug**, chậm hơn bản thật nhiều lần. Muốn đánh giá tốc độ hoặc cài cho cửa hàng, hãy dùng **bản Release**.

### Bước 1: Tạo chữ ký (làm MỘT lần duy nhất)
1. Android Studio: **Build › Generate Signed App Bundle / APK…** › chọn **APK** › **Next** › **Create new…**
2. Key store path: chọn thư mục gốc dự án, tên `beautystore-release.jks`. Đặt mật khẩu, Alias: `beautystore`, Validity: 25 năm, điền tên cửa hàng. **OK** rồi **Cancel** để đóng hộp thoại (chỉ cần tạo file).
3. Sao chép `keystore.properties.example` thành `keystore.properties` ở thư mục gốc, điền mật khẩu vừa đặt.
4. **Cất file `beautystore-release.jks` và mật khẩu ở nơi an toàn** (Google Drive cá nhân, USB). Mất file này thì không bao giờ cập nhật được app đã cài cho cửa hàng.

### Bước 2: Tạo file cài đặt
- Cách 1: **Build › Generate Signed App Bundle / APK…** › APK › chọn file .jks › **release** › Create. File nằm ở `app/release/app-release.apk`.
- Cách 2: **View › Tool Windows › Build Variants** › chọn **release** rồi bấm Run để cài thẳng vào điện thoại đang cắm.

Bản Release đã bật **R8** (thu gọn, tối ưu code, bỏ tài nguyên thừa) nên nhanh và nhẹ hơn. Chưa có `keystore.properties` thì bản Release tạm ký bằng chữ ký debug, chỉ dùng để chạy thử.

### Bước 3: Cập nhật về sau
Mỗi lần có bản mới: tăng `versionCode` thêm 1 trong `app/build.gradle.kts`, tạo APK như bước 2 rồi cài đè. Dữ liệu được giữ nguyên **nếu dùng cùng một file chữ ký**.

> ⚠️ Nếu máy cửa hàng đang cài bản ký bằng chữ ký debug và đã có dữ liệu thật: vào **Sao lưu** lưu một bản lên Google Drive, gỡ app, cài bản ký bằng chữ ký chính thức, rồi **Khôi phục**. Ảnh sản phẩm không nằm trong bản sao lưu nên cần chọn lại.

## Hiệu năng

- Mở ứng dụng: chỉ chờ tạo dữ liệu mẫu (lần đầu) và một truy vấn kiểm tra lô; sao lưu tự động chạy ngầm sau khi app đã mở.
- Ảnh sản phẩm được Coil tải ở luồng nền, tự thu nhỏ đúng kích thước ô; ảnh đại diện chữ viết tắt được vẽ trực tiếp, không đo bố cục lại.
- Định dạng ngày dùng chung một bộ định dạng; trang đầu chỉ truy vấn 5 sản phẩm lãi cao nhất.
- Database có chỉ mục cho lịch sử nhập theo sản phẩm, phiếu nhập theo nhà cung cấp và lợi nhuận theo nhà cung cấp.

## App khách hàng (module `customer`)

App riêng cho khách: **BeautyStore Thành viên** (`com.beautystore.customer`), cùng dự án, cùng máy chủ Supabase.
- Đăng ký / đăng nhập bằng **số điện thoại + mật khẩu**; **xác minh tại shop**: app hiện mã QR, nhân viên quét bằng app quản lý (Thêm › Quét mã app khách).
- Trang chủ (thẻ thành viên, ưu đãi đang chạy, sản phẩm mới), danh mục sản phẩm (tìm kiếm, lọc, còn hàng, HSD), chi tiết sản phẩm (điểm dự kiến theo hạng).
- Thẻ thành viên có **QR** (quét ở màn Bán hàng để chọn khách), hành trình hạng, lịch sử điểm, lịch sử mua hàng.
- **Đổi quà** → phiếu QR chờ nhận (30 ngày, hủy được để hoàn điểm); nhân viên quét mã để giao quà.
- Ưu đãi & tin tức; liên hệ shop qua Zalo / gọi điện (chat trong app: bản sau).
- Chạy trong Android Studio: chọn cấu hình chạy **customer** (cạnh **app**) rồi bấm Run.

## Máy chủ và bản web (đồng bộ nhiều máy)

- `server/schema.sql`: máy chủ Supabase (PostgreSQL) – bảng dữ liệu, phân quyền (RLS), nghiệp vụ chạy trên máy chủ: thanh toán FEFO có khóa lô, nhập kho, hủy đơn, kiểm kê, đồng bộ, báo cáo.
- `web/`: bản web (Preact + htm đóng gói sẵn trong `web/js/vendor/`, không cần build, không phụ thuộc CDN) – bán hàng (hỗ trợ máy quét mã vạch), đơn hàng, in / gửi bill, sản phẩm, nhập kho, khách hàng, nhà cung cấp, hạn sử dụng, báo cáo, sổ thuế S2a xuất Excel, nhân viên, cài đặt.
- Android: **Thêm › Kết nối máy chủ** – bật chế độ máy chủ (database riêng), đồng bộ 15 giây/lần, thao tác ghi chạy trên máy chủ, đẩy dữ liệu cũ lên một lần.
- Hướng dẫn cài đặt từng bước: `server/HUONG_DAN.md`.

## Gửi và in hóa đơn cho khách

Thanh toán xong, ứng dụng mở ngay bảng **"Thanh toán thành công"** với ảnh xem trước của bill (mở lại được ở chi tiết hóa đơn bất kỳ):

- **Gửi ảnh**: bill dạng ảnh PNG qua Zalo, Messenger, Viber...
- **Gửi PDF**: khổ bill 80 mm, gửi email hoặc lưu trữ.
- **Gửi SMS**: mở ứng dụng tin nhắn với số của khách và nội dung bill soạn sẵn (khi đơn có SĐT khách).
- **In hóa đơn**: qua dịch vụ in của Android - máy in Wi-Fi, máy in nhiệt có ứng dụng in (VD RawBT), hoặc lưu PDF.
- **Gửi dạng văn bản**: nội dung bill bằng chữ.

Bill gồm: tên / địa chỉ / SĐT / MST cửa hàng, số hóa đơn, ngày giờ, thu ngân, khách hàng, sản phẩm (gộp các lô cùng sản phẩm), giảm giá, điểm, tổng cộng, hình thức thanh toán, tiền thừa, điểm tích lũy, lời cảm ơn. Nhập thông tin ở **Thêm › Cài đặt › Thông tin trên hóa đơn**.

## Sổ doanh thu thuế (Mẫu số S2a-HKD)

**Thêm › Sổ doanh thu thuế (S2a-HKD)** hoặc nút **Sổ thuế** trong Báo cáo (quản trị viên). Xuất file Excel đúng mẫu S2a-HKD (Thông tư 152/2025/TT-BTC): phần đầu (hộ kinh doanh, địa chỉ, mã số thuế, địa điểm, kỳ kê khai), bảng chứng từ, tổng cộng, thuế và phần chữ ký.

- **Số hiệu**: số thứ tự 3 chữ số + năm của kỳ (`001/2026`, `002/2026`...).
- **Ngày, tháng**: mỗi ngày trong kỳ một dòng (ô kiểu Ngày dd/mm/yyyy).
- **Diễn giải**: "Doanh thu bán hàng"; ngày không có tiền ghi "Không có doanh thu".
- **Số tiền**: tổng các hóa đơn hoàn thành trong ngày, mặc định **chỉ chuyển khoản + quẹt thẻ** (đổi được trong màn hình); hóa đơn đã hủy không tính.
- **Thuế GTGT** = 1,5% × tổng cộng (đổi được), làm tròn đến đồng.
- **Thuế TNCN** áp dụng theo **năm tài chính**: = (Tổng doanh thu cả năm − 1.000.000.000) × 0,5%; bằng 0 nếu doanh thu cả năm không vượt 1 tỷ (ngưỡng và tỷ lệ đổi được). Sổ theo **quý / tháng**: TNCN của kỳ = thuế tính trên doanh thu lũy kế từ đầu năm đến hết kỳ − thuế tính trên lũy kế đến trước kỳ, nên cộng các kỳ trong năm luôn bằng thuế cả năm. Dòng ghi chú dưới bảng ghi rõ cách tính và doanh thu lũy kế.
- Ô tổng và thuế là **công thức Excel** (`SUM`, `ROUND`, `MAX`) kèm giá trị tính sẵn: sửa số trong file thì thuế tự tính lại.
- Kỳ kê khai: cả năm, theo quý hoặc theo tháng; có tùy chọn chỉ liệt kê đến hôm nay khi kỳ chưa kết thúc.
- File: font Times New Roman, kẻ khung, A4 dọc vừa chiều ngang, lặp dòng tiêu đề bảng ở mỗi trang in, cố định tiêu đề khi cuộn.

Thông tin hộ kinh doanh, tỷ lệ thuế và hình thức thanh toán được lưu lại cho lần sau.

## Nhập dữ liệu từ Excel

**Thêm › Nhập dữ liệu từ Excel** (quản trị viên). Đọc trực tiếp file `.xlsx` (Excel, Google Sheets, WPS) hoặc `.csv`, không cần thư viện ngoài. Mỗi loại có **file Excel mẫu** tải ngay trong ứng dụng (kèm trang "Hướng dẫn"). Trước khi ghi, ứng dụng hiển thị **bản xem trước**: số dòng hợp lệ, sẽ tạo mới / cập nhật bao nhiêu, lỗi từng dòng.

| Loại | Nhận diện trùng | Ghi chú |
|---|---|---|
| Hàng hóa | Mã SKU (cập nhật hoặc tạo mới) | Danh mục chưa có tự tạo. Cột *Số lượng nhập kho* + *Nhà cung cấp / Số lô / Hạn sử dụng* tạo phiếu nhập và lô hàng thật (tồn kho, giá vốn, nguồn gốc đầy đủ) |
| Nhà cung cấp | Tên (không phân biệt hoa thường, dấu) | |
| Khách hàng | Số điện thoại | Tự sửa số bị Excel làm mất số 0, +84 |
| Hóa đơn | Mã hóa đơn (đã có thì bỏ qua - nhập lại không trùng) | Mỗi dòng một sản phẩm, cùng mã gộp một hóa đơn; tìm sản phẩm theo SKU hoặc mã vạch |

**Hóa đơn - 2 chế độ:**
- *Trừ tồn kho (như bán thật)*: đi qua đúng lõi thanh toán của ứng dụng - xuất kho theo lô (FEFO/FIFO) tại ngày bán, giá vốn theo lô, phân bổ giảm giá, cộng điểm, tự tạo khách mới theo SĐT.
- *Chỉ lưu lịch sử*: dùng khi chuyển từ phần mềm cũ (tồn kho đã nhập bằng file hàng hóa) - gắn sản phẩm, khách hàng cho báo cáo nhưng không trừ kho, không cộng điểm. Hủy các hóa đơn này cũng không cộng lại kho.

Định dạng chấp nhận: tiền `1.250.000` / `1,250,000` / `1250000`; ngày `dd/mm/yyyy`, `dd/mm/yyyy hh:mm`, `yyyy-mm-dd` hoặc ô kiểu Ngày của Excel; Có/Không. Tối đa 100.000 dòng mỗi file. Thứ tự nên nhập lần đầu: **Nhà cung cấp → Hàng hóa (kèm tồn kho) → Khách hàng → Hóa đơn**.

## Khả năng chịu tải (đã đo thực tế)

Kịch bản: **3.000 mã hàng, 4.000 sản phẩm tồn, 300.000 hóa đơn trong 5 năm** (630.000 dòng hàng, 62.400 lô, 15.000 khách). Database khoảng **150 MB**, file sao lưu nén khoảng **55 MB**.

| Thao tác | Máy tính | Ước tính điện thoại tầm trung |
|---|---|---|
| Mở trang đầu (doanh thu, cảnh báo HSD, tồn kho, top lãi) | < 20 ms mỗi truy vấn | < 120 ms |
| Màn bán hàng: 3.000 sản phẩm + tồn còn hạn | 11 ms + 1 ms | ~70 ms |
| Quét mã vạch, chọn lô khi thanh toán | < 1 ms | tức thì |
| Danh sách đơn (mọi khoảng thời gian, trang 200 đơn) | < 1 ms | tức thì |
| Tổng hợp / tìm kiếm trong **toàn bộ** 5 năm | 110–190 ms | 0,6–1,2 giây |
| Báo cáo lãi cả năm theo sản phẩm / nhà cung cấp | 140–210 ms | 0,8–1,3 giây |
| Danh sách 15.000 khách hàng | 20 ms | ~120 ms |

Các truy vấn chậm nhất chỉ chạy khi người dùng chủ động chọn (xem "Tất cả", báo cáo năm), chạy nền nên giao diện không bị đơ.

**Đã tối ưu cho dữ liệu lớn:** danh sách đơn tải theo trang và tìm kiếm trong database; tồn còn hạn dùng chỉ mục phủ (50 ms → 1 ms, chạy lại sau mỗi lần bán); giá trị tồn kho (52 ms → 2 ms); sao lưu chép thẳng file database thay vì JSON (JSON 334 MB nạp vào RAM sẽ làm treo máy).

**Kiểm thử trực tiếp trong ứng dụng** (**Thêm › Kiểm tra hiệu năng**, chỉ quản trị viên):
- *Tạo dữ liệu demo* ngay trên máy, hoặc *Nhập database từ máy tính (.db)* tạo bằng `tools/benchmark`. Dữ liệu demo nằm trong database riêng.
- *Chạy đo tốc độ*: 22 thao tác chính, dùng đúng truy vấn của các màn hình.
- *Kiểm tra toàn vẹn dữ liệu*: 14 quy tắc nghiệp vụ (tồn kho khớp lô, tiền hóa đơn khớp dòng, giảm giá phân bổ đúng, giá vốn đúng lô...), chỉ đọc.
- *Bán thử tự động*: tạo hàng trăm/nghìn đơn bằng đúng hàm thanh toán và hủy đơn của ứng dụng, đo thời gian rồi tự kiểm tra toàn vẹn (chỉ ở chế độ demo).

**Tự kiểm tra trên điện thoại:** **Thêm › Kiểm tra hiệu năng** › *Tạo dữ liệu demo* (chọn "Như cửa hàng của bạn") rồi *Chạy đo tốc độ*. Dữ liệu demo nằm trong database riêng, dữ liệu thật không bị ảnh hưởng; thoát demo bằng nút trong cùng màn hình. Công cụ đo trên máy tính nằm ở `tools/benchmark/`.

## Sao lưu (định dạng mới từ 1.3)

File `.zip` gồm bản sao nguyên file database + **ảnh sản phẩm**. Sao lưu tự động hằng ngày giữ 3 bản gần nhất (chạy ngầm sau khi mở ứng dụng, bỏ qua ở chế độ demo). Khôi phục file .zip sẽ thay database rồi khởi động lại ứng dụng; bản sao lưu từ phiên bản cũ hơn tự được nâng cấp. File `.json` của các phiên bản trước vẫn khôi phục được.

## Lưu ý về dữ liệu

Database phiên bản 5. Khi cài đè lên bản trước, ứng dụng tự nâng cấp và **giữ nguyên toàn bộ dữ liệu**: lô cũ được gắn nhà cung cấp từ phiếu nhập, giảm giá của các đơn cũ được phân bổ lại, tồn kho của sản phẩm không có HSD thành lô "tồn đầu kỳ". Phiên bản 3, 4 thêm chỉ mục; phiên bản 5 thêm chỉ mục mã hóa đơn và cờ "đã trừ kho" cho hóa đơn nhập từ Excel. Bản sao lưu cũ vẫn khôi phục được. Khi thay đổi cấu trúc database sau này, hãy tăng `version` trong `AppDatabase` và viết `Migration`.
