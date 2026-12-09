# Hướng dẫn cài đặt máy chủ và bản web BeautyStore

Làm một lần, khoảng 15–20 phút. Không cần biết lập trình.

## Bước 1 – Tạo máy chủ Supabase (miễn phí)
1. Vào https://supabase.com → **Start your project** → đăng nhập bằng GitHub hoặc email.
2. **New project**: đặt tên (VD `beautystore`), đặt **Database password** (ghi lại), Region chọn **Southeast Asia (Singapore)** → **Create**. Chờ 1–2 phút.

## Bước 2 – Chạy file cấu trúc dữ liệu
1. Menu trái **SQL Editor** → **New query**.
2. Mở file `server/schema.sql`, chép **toàn bộ** nội dung, dán vào → bấm **Run**.
3. Thấy *Success. No rows returned* là xong. Nếu báo lỗi, chụp màn hình (có số dòng) gửi người phát triển.

## Bước 3 – Tắt xác nhận email (bắt buộc)
**Authentication → Sign In / Providers → Email** → tắt **Confirm email** → **Save**.
(Ứng dụng đăng nhập bằng tên đăng nhập, không gửi email.)

## Bước 4 – Lấy địa chỉ và khóa
- **Project URL**: Project Settings → **Data API** (dạng `https://abcxyz.supabase.co`).
- **Khóa công khai**: Project Settings → **API Keys**:
  - Ưu tiên tab **Legacy API Keys** → khóa **anon** (chuỗi dài bắt đầu `eyJ...`).
  - Nếu không có tab đó: tab **API Keys** → **Publishable key** (dạng `sb_publishable_...`; chưa có thì bấm *Create new API Keys*).
- **Không dùng** khóa `service_role` hoặc `sb_secret_...` (khóa toàn quyền).

## Bước 5 – Đưa bản web lên mạng
File `web/config.js` đã điền sẵn địa chỉ và khóa anon của máy chủ cửa hàng (đổi máy chủ thì sửa 2 dòng trong file này).
1. Vào **https://app.netlify.com/drop** (đăng nhập bằng Google / email, miễn phí).
2. Kéo **cả thư mục `web`** thả vào trang → Netlify cấp địa chỉ dạng `https://ten-ngau-nhien.netlify.app`.
3. Đổi tên dễ nhớ: Site configuration → Change site name (VD `beautystore-tenshop.netlify.app`).
4. **Cập nhật bản web mới**: Deploys → kéo thả lại thư mục `web` (địa chỉ giữ nguyên).
5. Mở địa chỉ → đăng nhập bằng **tài khoản nhân viên / quản trị** (cùng tài khoản app quản lý ở chế độ máy chủ).

> Không mở được bằng cách bấm đúp file `index.html` (trình duyệt chặn module); phải đưa lên Netlify (hoặc máy chủ web bất kỳ).
> Máy quét mã vạch USB dùng được ngay trên trang **Bán hàng** và **Mã app khách** (máy quét "gõ" mã rồi Enter).

### Bản web có gì
Bán hàng (giá ưu đãi theo suất, **chọn lô khi thanh toán**, điểm theo cấu hình, nhận mã app khách), Đơn hàng, Sản phẩm (khuyến mại / thanh lý nhanh),
Nhập kho, Khách hàng (hạng, lịch sử điểm, đổi quà, điều chỉnh điểm), Nhà cung cấp, Hạn sử dụng, **Đơn giữ hàng**, **Mã app khách**,
và cho quản trị: **Khuyến mại & thanh lý**, **Tích điểm** (tổng quan, cấu hình, hạng, khuyến mại, quà, lịch sử), **Bài đăng & banner**,
Báo cáo, Sổ thuế S2a, Nhân viên, Cài đặt. Dữ liệu dùng chung với app quản lý (chế độ máy chủ) và app khách.

## Bước 6 – Kết nối ứng dụng Android
1. Trong app (đang ở chế độ chỉ trong máy, đăng nhập quản trị): **Thêm → Kết nối máy chủ**.
2. Dán **Project URL** và **anon key** → **Kiểm tra kết nối** → **Bật chế độ máy chủ** → app khởi động lại.
3. Đăng nhập bằng tài khoản quản trị vừa đăng ký trên web.
4. **Chuyển dữ liệu cũ (một lần)**: **Thêm → Kết nối máy chủ → Đẩy dữ liệu lên**. Máy chủ phải còn trống (chưa nhập sản phẩm, chưa bán trên web).
5. Các điện thoại khác: cài app → Kết nối máy chủ (cùng URL + key) → đăng ký tài khoản nhân viên → quản trị viên vào **web → Nhân viên → Kích hoạt**.

## Cập nhật máy chủ (khi có phiên bản schema.sql mới)
SQL Editor → New query → dán **toàn bộ** `schema.sql` mới → **Run**. File chạy lại được nhiều lần, **không mất dữ liệu**.
Supabase có thể hiện cảnh báo *Security Definer View* trong mục Advisors cho các bảng xem `v_catalog`, `v_gifts`...: đây là chủ ý (khách xem danh mục mà không đọc được giá vốn, nhà cung cấp), không cần sửa.

## App khách hàng (máy chủ đã sẵn sàng từ bản schema này)
- Khách đăng ký trên app khách bằng **số điện thoại + mật khẩu** → tài khoản khách (không tạo tài khoản nhân viên).
- **Xác minh tại shop**: app khách hiện mã QR (hiệu lực 15 phút) → nhân viên quét bằng app quản lý → tài khoản gắn với hồ sơ khách cùng SĐT (chưa có thì tạo mới). Trước khi xác minh, khách chỉ xem sản phẩm, ưu đãi, quà.
- **Tích điểm chạy trên máy chủ** theo cấu hình, hạng, khuyến mại trong app quản lý; mọi lần cộng / trừ điểm có nhật ký.
- **Đổi quà trên app khách** → phiếu *Chờ nhận* có mã (VD `QT-4821-07`), hạn 30 ngày; nhân viên quét mã để giao; quá hạn tự hoàn điểm và hoàn quà.
- Khách xem được: sản phẩm (không có giá vốn, nhà cung cấp, số lô), danh mục, ưu đãi, quà, bài đăng, hạng thành viên.

### Thêm quà tặng, bài đăng bằng Supabase (không còn cần từ app quản lý 1.10.0)
Từ app quản lý 1.10.0: quà, hạng, khuyến mại tích điểm quản lý ở **Thêm › Tích điểm & khuyến mại**; bài đăng ở **Thêm › Bài đăng & banner**. Cách dưới đây chỉ để tham khảo.
Supabase → **Table Editor**:
- Bảng **gifts** → *Insert row*: `name` (tên quà), `points_cost` (số điểm), `stock` (số lượng) hoặc tích `unlimited`, `active` = true.
- Bảng **posts** → *Insert row*: `kind` = `NEWS` (tin) hoặc `BANNER` (banner trang chủ), `title`, `body`, `published` = true.
- Bảng **promotions**: đợt nhân điểm (`multiplier` VD 2), `bonus_points`, `min_order`, `start_at` / `end_at` (mili-giây).

## Cách hoạt động
- Dữ liệu gốc nằm trên máy chủ. Bán hàng, nhập kho, hủy đơn, kiểm kê chạy trên máy chủ, khóa từng lô hàng nên nhiều máy bán cùng lúc không trừ kho sai.
- Ứng dụng Android giữ bản sao dữ liệu trong máy, tự cập nhật mỗi 15 giây; xem báo cáo, sổ thuế vẫn nhanh. Thao tác ghi cần có mạng.
- Thông tin cửa hàng, hóa đơn, thuế, cảnh báo HSD dùng chung: sửa ở một nơi, các máy nhận theo.
- Ảnh sản phẩm dùng chung cho mọi máy qua kho ảnh (Supabase Storage hoặc Cloudflare R2, xem `cloudflare-r2/HUONG_DAN.md`).
- Chế độ máy chủ dùng database riêng trong máy: dữ liệu cũ (chỉ trong máy) vẫn còn, tắt chế độ máy chủ là quay lại được.

## Chưa có trong đợt này
- Nhập Excel ở chế độ máy chủ (dùng ở chế độ chỉ trong máy rồi Đẩy dữ liệu lên).
- Quét mã bằng camera trên web (dùng máy quét mã vạch cầm tay / gõ mã).

## Chi phí và sao lưu
- Gói miễn phí: 500 MB dữ liệu (đủ vài năm với cửa hàng vừa). Dự án miễn phí **tạm dừng nếu 7 ngày không có truy cập** – cửa hàng bán hằng ngày thì không bị.
- Gói Pro (~25 USD/tháng): 8 GB, **sao lưu tự động hằng ngày**, không tạm dừng – nên nâng cấp khi dùng thật lâu dài.
- Gói miễn phí không tự sao lưu: ứng dụng Android vẫn sao lưu bản sao trong máy hằng ngày (Thêm → Sao lưu).
