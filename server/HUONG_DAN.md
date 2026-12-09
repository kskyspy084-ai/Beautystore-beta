# Hướng dẫn cài đặt máy chủ và bản web BeautyStore

Làm một lần, khoảng 15–20 phút. Không cần biết lập trình.

## Bước 1 – Tạo máy chủ Supabase (miễn phí)
1. Vào https://supabase.com → **Start your project** → đăng nhập bằng GitHub hoặc email.
2. **New project**: đặt tên (VD `beautystore`), đặt **Database password** (ghi lại), Region chọn **Southeast Asia (Singapore)** → **Create**. Chờ 1–2 phút.

## Bước 2 – Chạy file cấu trúc dữ liệu
1. Menu trái **SQL Editor** → **New query**.
2. Mở file `server/schema.sql`, chép **toàn bộ** nội dung, dán vào → bấm **Run**.
3. Thấy *Success. No rows returned* là xong. Nếu báo lỗi, chụp màn hình (có số dòng) gửi người phát triển.
4. `schema.sql` đã gồm sẵn voucher QR trong bài đăng và thông báo đẩy (trước đây là 2 file riêng `post_vouchers.sql`, `push_notifications.sql`). **Không cần chạy thêm file nào.** Mỗi lần cập nhật máy chủ chỉ chạy lại `schema.sql` (chạy lại nhiều lần được).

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
> Trên điện thoại, nút tròn **Quét mã** ở góc dưới mở camera để quét sản phẩm, mã khách hoặc voucher. Cần mở website qua HTTPS và cho phép dùng camera. Nếu trình duyệt không hỗ trợ đọc mã bằng camera, vẫn có thể nhập mã hoặc dùng máy quét USB Bluetooth.

### Bật thông báo bài đăng lên điện thoại khách
Dự án đã có sẵn Edge Function **`send-push`** và lịch gửi bài mỗi 5 phút. Không cần tạo VAPID key mới hoặc cài Supabase CLI. Bài đăng được gửi tự động bởi cơ sở dữ liệu.

#### 1. Sửa cấu hình SQL
1. Mở Supabase Dashboard của cửa hàng → **SQL Editor** → **New query**.
2. Chạy `server/schema.sql` (đã gồm phần thông báo đẩy: bảng đăng ký điện thoại, hàm gửi, lịch kiểm tra 5 phút). Không cần chạy `push_notifications.sql` riêng.
3. Chờ báo **Success**.
4. **Edge Functions → send-push → Settings**: để **Verify JWT with legacy secret** bật. Câu lệnh SQL hiện gửi anon JWT hợp lệ kèm yêu cầu; không cần tắt bảo vệ hàm.

#### 2. Cập nhật web quản lý
Đưa thư mục `web-quan-ly/web quan ly` lên site web quản lý đang sử dụng. Bản mới để cơ sở dữ liệu tự gửi thông báo, không gọi nhầm một hàm `push-notify` chưa tồn tại.

#### 3. Bật trên điện thoại khách
1. Khách đăng nhập web khách, bấm **Bật thông báo**, rồi chọn **Cho phép**.
2. iPhone cần iOS 16.4 trở lên: trong Safari bấm **Chia sẻ → Thêm vào MH chính**, mở lại từ biểu tượng, đăng nhập và bật thông báo.
3. Android: Chrome hỗ trợ cả trình duyệt lẫn shortcut. Trong trang **Thành viên**, khách có thể tắt thông báo sau này.

#### 4. Kiểm tra
1. Web khách cần hiện **Đang nhận thông báo**; trên web quản lý, dòng thống kê phải cho thấy thiết bị đã đăng ký.
2. Đăng bài mới với **Gửi thông báo lên điện thoại khách** được chọn. Bài đủ điều kiện được gửi ngay; bài hẹn giờ sẽ được lịch máy chủ gửi trong vòng tối đa 5 phút sau giờ bắt đầu.
3. Trên Supabase, **Edge Functions → send-push → Logs**: các lần gọi thành công không còn trả `401`.

Lỗi `401` trước đây xảy ra vì lịch máy chủ gọi hàm `send-push` nhưng thiếu JWT. File SQL mới gửi JWT anon hợp lệ. Lỗi `column "customer_id" does not exist` đến từ migration thử nghiệm trước; file mới khôi phục cấu trúc đăng ký thiết bị cũ mà app khách và Edge Function đang dùng.

Thông báo chỉ đến điện thoại có mạng và đã cho phép nhận. Bài gửi riêng chỉ đến tài khoản khách đã xác minh và được chọn.

### Tặng voucher QR trong bài đăng / banner
1. Phần voucher đã nằm trong `server/schema.sql` (chạy `schema.sql` là có). Phần này tạo bảng voucher, hỗ trợ QR riêng hoặc QR dùng chung, hàm lưu/kiểm tra voucher và tích hợp xác thực một lần cho từng khách vào thanh toán.
2. Đưa bản mới của `web-quan-ly/web quan ly` và `web khach` lên đúng hai website đang sử dụng.
3. Trong **Bài đăng & banner**, bật **Tặng voucher giảm giá dạng QR**, chọn giảm theo số tiền hoặc phần trăm, nhập mức giảm, mức đơn tối thiểu (nếu cần), mức giảm tối đa cho voucher phần trăm và số ngày hiệu lực tính từ lúc khách lưu.
4. Trong form bài đăng/banner, chọn **QR riêng** để cấp một mã cho từng khách hoặc **QR dùng chung** để mọi khách nhận cùng mã. Dù dùng chung, mỗi khách vẫn phải lưu voucher vào tài khoản của mình trước và mỗi hồ sơ khách chỉ sử dụng được một lần. Lưu bài và gửi thông báo như bình thường. Khách mở bài/banner, bấm **Lưu voucher của tôi**; voucher sẽ hiện trong **Thành viên → Quà của tôi → Voucher giảm giá** cùng mã QR. Khách cần đăng nhập và tài khoản đã được nhân viên xác minh.
5. Tại quầy, chọn đúng hồ sơ khách trong màn hình **Bán hàng**, bấm **Quét mã QR** bên cạnh mục **Giảm giá**, rồi quét voucher. Màn hình báo mức giảm; sau khi thanh toán thành công, mã được đánh dấu đã dùng và không dùng lại được. Quét sai khách, mã hết hạn hoặc đã dùng sẽ bị từ chối.

Mỗi khách chỉ lưu một mã cho một bài đăng. Mã gắn với tài khoản và hồ sơ khách đã xác minh; ảnh chụp QR gửi cho người khác không dùng được khi chọn hồ sơ khách khác. Mã được khóa trong cùng giao dịch thanh toán để hai quầy không thể dùng đồng thời.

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

## Chi phí và sao lưu
- Gói miễn phí: 500 MB dữ liệu (đủ vài năm với cửa hàng vừa). Dự án miễn phí **tạm dừng nếu 7 ngày không có truy cập** – cửa hàng bán hằng ngày thì không bị.
- Gói Pro (~25 USD/tháng): 8 GB, **sao lưu tự động hằng ngày**, không tạm dừng – nên nâng cấp khi dùng thật lâu dài.
- Gói miễn phí không tự sao lưu: ứng dụng Android vẫn sao lưu bản sao trong máy hằng ngày (Thêm → Sao lưu).

### Thông báo tin nhắn lên điện thoại (chat khách – shop)
1. Supabase → **Edge Functions** → **Deploy a new function** → **Via Editor**: đặt tên đúng `send-chat-push`, dán toàn bộ `supabase/functions/send-chat-push/index.ts`, bấm **Deploy**.
2. Supabase → **SQL Editor**: chạy `server/thong_bao_tin_nhan.sql` (chạy `chat_khach.sql` trước nếu chưa chạy).
3. Đưa `web quan ly` và `web khach` lên Netlify.
4. Nhân viên: web quản lý → **Tin nhắn khách** → **🔔 Bật** → **Cho phép** (làm trên từng điện thoại). Khách: **Hỏi shop** → **Bật**.
5. iPhone (iOS 16.4+): thêm trang ra màn hình chính bằng Safari, mở từ biểu tượng đó rồi mới bật được.

Không thấy thông báo: xem **Edge Functions → send-chat-push → Logs** và cài đặt thông báo của điện thoại.
