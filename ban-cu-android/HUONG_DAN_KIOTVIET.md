# Đồng bộ hóa đơn và phiếu nhập từ KiotViet sang BeautyStore

Bán trên KiotViet, rồi bấm một nút trên web BeautyStore để kéo hóa đơn về. BeautyStore tạo hóa đơn tương ứng: **trừ tồn kho theo lô (FEFO/FIFO), tính giá vốn và lãi theo lô, cộng điểm cho khách**. Kho của 2 bên vì vậy khớp nhau.

```
KiotViet ──API──▶ Cloudflare Worker "beautystore-anh" (giữ khóa API KiotViet) ──▶ Web BeautyStore ──▶ Supabase (tạo hóa đơn)
```

Khóa API KiotViet **chỉ lưu trong Worker**, không nằm trong web hay app nên không ai đọc được. Chỉ nhân viên có quyền **"Nhập dữ liệu"** (và quản trị viên) mới dùng được chức năng này.

## 1. Lấy khóa API trên KiotViet (làm 1 lần)
1. Đăng nhập KiotViet bằng tài khoản **chủ cửa hàng** trên máy tính.
2. Vào **Thiết lập** (biểu tượng bánh răng) › **Thiết lập cửa hàng** › mục **Kết nối API** (tùy phiên bản có thể tên "Thiết lập kết nối API").
3. Ghi lại 3 thông tin:
   - **Tên gian hàng (Retailer):** phần đứng trước `.kiotviet.vn` trên địa chỉ trang. Ví dụ `https://loanphuong.kiotviet.vn` thì là `loanphuong`.
   - **Client ID.**
   - **Mã bảo mật (Client Secret).**

   Nếu không thấy mục Kết nối API, gói KiotViet của bạn có thể chưa hỗ trợ. Hãy hỏi tổng đài KiotViet.

## 2. Cập nhật Worker trên Cloudflare
1. **dash.cloudflare.com** › **Workers & Pages** › **beautystore-anh** › **Edit code**. Xóa hết mã cũ, dán toàn bộ file `cloudflare-r2/worker.js` mới, rồi bấm **Deploy**.
2. Vào **Settings** › **Variables and Secrets** › **Add**, chọn loại **Secret** cho cả 3 biến:

   | Tên | Giá trị |
   |---|---|
   | `KIOTVIET_RETAILER` | tên gian hàng, ví dụ `loanphuong` |
   | `KIOTVIET_CLIENT_ID` | Client ID |
   | `KIOTVIET_CLIENT_SECRET` | Mã bảo mật |

   Bấm **Deploy** sau khi thêm.
3. Web BeautyStore phải đã có địa chỉ Worker ở **Cài đặt › Máy chủ ảnh riêng**. Nếu đang dùng kho ảnh R2 thì mục này đã có sẵn.

## Cách 2 – Không cần khóa API: nhập từ file Excel
Trên KiotViet: **Đơn hàng › Hóa đơn**, chọn thời gian, bấm **Xuất file › File chi tiết** rồi tải file về.
Trên web BeautyStore: **Đồng bộ KiotViet**, chọn Từ ngày / Đến ngày, bấm **📄 Nhập từ file Excel KiotViet** rồi chọn file. Các bước tiếp theo giống hệt cách dùng API ở mục 3.

## 3. Dùng
Web BeautyStore › menu **Đồng bộ KiotViet**:
1. Chọn **Từ ngày / Đến ngày** (hoặc bấm Hôm nay, Hôm qua, 7 ngày), tối đa 31 ngày mỗi lần. Bấm **Lấy hóa đơn KiotViet**.
2. Xem danh sách:
   - **Sẵn sàng:** mọi sản phẩm đã ghép được.
   - **Đã đồng bộ:** mã hóa đơn đã có trong BeautyStore, sẽ bỏ qua. Nhờ vậy đồng bộ lại cùng ngày nhiều lần cũng không bị trùng.
   - **Đã nhập tay trên BeautyStore:** có hóa đơn bán trực tiếp trên BeautyStore, khác mã nhưng cùng sản phẩm, cùng số lượng, cùng tổng tiền, cách nhau dưới 36 giờ. Hóa đơn loại này mặc định **không tạo**, để khỏi trừ kho 2 lần. Muốn tạo vẫn được: tick "Vẫn tạo hóa đơn đã nhập tay".
   - **Thiếu sản phẩm:** có sản phẩm KiotViet không tìm thấy trong BeautyStore. Danh sách các sản phẩm này hiện ở cuối trang.
   - **Đã hủy trên KiotViet** hoặc **Chưa hoàn thành:** không tạo.
3. Chọn cách ghi:
   - **Trừ tồn kho như bán thật** (mặc định): xuất kho theo lô, đúng giá vốn. Nếu BeautyStore không đủ hàng, hóa đơn đó báo lỗi "… chỉ còn N sản phẩm" và không tạo.
   - **Chỉ lưu lịch sử:** không trừ kho, không cộng điểm. Chỉ để báo cáo doanh thu.
4. Bấm **Tạo N hóa đơn**.

### Sản phẩm được ghép theo thứ tự
1. **Mã hàng KiotViet = mã SKU** trong BeautyStore. Sản phẩm nhập từ KiotViet sang đã có sẵn mã này.
2. **Mã hàng KiotViet = mã vạch** trong BeautyStore.
3. **Tên sản phẩm** giống nhau, không phân biệt dấu và hoa thường. Chỉ dùng khi tên khớp đúng một sản phẩm.

Sản phẩm không ghép được thì sửa mã SKU hoặc mã vạch trong BeautyStore cho trùng mã hàng KiotViet, rồi lấy hóa đơn lại. Hoặc tick **"vẫn tạo với các sản phẩm còn lại"**.

### Dữ liệu được chép sang
Mã hóa đơn, ngày giờ bán, khách, sản phẩm, số lượng, đơn giá thực (đã trừ giảm giá từng dòng), giảm giá cả hóa đơn, hình thức thanh toán, tên nhân viên KiotViet (ghi vào ghi chú).

Về khách: app tìm khách theo **số điện thoại**. Khách có số điện thoại nhưng chưa có hồ sơ trong BeautyStore sẽ được tạo mới. Khách không có số điện thoại thì ghép theo **tên** (khi tên khớp đúng một khách), không khớp thì ghi là khách lẻ. BeautyStore bắt buộc mỗi khách có số điện thoại, nên khách KiotViet không có số điện thoại không tạo mới được.

## 4. Đồng bộ phiếu nhập hàng
Web BeautyStore › **Đồng bộ KiotViet** › thẻ **📦 Phiếu nhập hàng**.
1. Chọn ngày, bấm **Lấy phiếu nhập KiotViet** (qua API), hoặc trên KiotViet vào **Mua hàng › Nhập hàng › Xuất file** (file chi tiết có từng sản phẩm) rồi bấm **Nhập từ file Excel KiotViet**.
2. Mỗi phiếu được tạo trong BeautyStore với **đúng mã phiếu và ngày nhập** của KiotViet: cộng tồn kho thành một lô mới, tính lại giá vốn bình quân. Giảm giá cả phiếu được chia đều vào giá nhập từng dòng.
3. **Nhà cung cấp** chưa có (so theo tên, rồi số điện thoại) sẽ được tạo mới.
4. **Sản phẩm** chưa có sẽ được tạo mới (tick "Tạo sản phẩm mới", bật sẵn) với mã hàng, tên, giá nhập của KiotViet. Giá bán lấy từ file nếu có, không có thì để 0. **Nhớ sửa giá bán và danh mục** cho các sản phẩm này.
5. Các phiếu không tạo:
   - **Đã có trong BeautyStore**: cùng mã, hoặc phiếu có ghi chú "KiotViet <mã>".
   - **Đã nhập tay trên BeautyStore**: phiếu cùng sản phẩm, cùng số lượng trong vòng 3 ngày.
   - **Trước ngày chuyển tồn đầu kỳ**: phiếu KiotViet trước lần "Nhập từ Excel" tồn kho đầu kỳ. Hàng của phiếu này đã nằm trong tồn đầu kỳ, nhập nữa sẽ bị cộng 2 lần.
   - **Đã hủy** hoặc **Phiếu tạm** trên KiotViet.

Dùng API cần Worker bản **1.2.0** trở lên (dán lại `cloudflare-r2/worker.js`). Máy chủ cần chạy lại `server/schema.sql` để có hàm `import_receipts`.

## Lưu ý
- **Chỉ đồng bộ một chiều KiotViet → BeautyStore.** Hàng bán trên BeautyStore (web, app) không tự trừ bên KiotViet.
- Hóa đơn **trả hàng** trên KiotViet chưa được đồng bộ. Nếu khách trả hàng, hãy hủy hóa đơn tương ứng trong BeautyStore.
- Mỗi lần lấy hóa đơn, Worker tra số điện thoại cho tối đa 300 khách. Nếu KiotViet báo "giới hạn số lần gọi", chờ 1 phút rồi thử lại.
- Kiểm tra kết nối: mở `https://<địa chỉ Worker>/kiotviet/health` khi đang đăng nhập web. Bỏ qua cũng được, vì trang Đồng bộ sẽ báo lỗi rõ ràng nếu cấu hình thiếu.

## 5. Đồng bộ tự động (không cần khóa API)
Web BeautyStore › **Đồng bộ KiotViet** › thẻ **⚡ Tự động**.

Gói KiotViet không có API, nên việc đồng bộ chạy bằng **tác vụ lịch của Claude**, 2 lần mỗi ngày, lúc 12:47 và 22:47, trên máy tính của bạn:
1. Mở KiotViet trong trình duyệt của Claude, xuất 3 file: **hóa đơn** (7 ngày gần nhất), **phiếu nhập** (7 ngày) và **danh sách hàng hóa**. Chỉ khi lần chạy có thay đổi (phiếu, hóa đơn, sản phẩm mới hoặc cập nhật, hoặc có lỗi) thì file mới được lưu vào `E:\BeautyStore\kiotviet\<ngày>\`, chỉ lưu file của phần có thay đổi; tên bị trùng thì tự thêm số.
2. Mở web BeautyStore và đồng bộ theo thứ tự:
   1. **Phiếu nhập**: cộng kho, tạo nhà cung cấp và sản phẩm mới.
   2. **Hàng hóa**: tạo sản phẩm mới (tồn 0), cập nhật tên, giá bán, mã vạch, ngừng bán / bán lại theo KiotViet, lấy ảnh cho sản phẩm chưa có ảnh.
   3. **Hóa đơn**: trừ kho như bán thật, tạo khách mới có số điện thoại.
   4. **Hủy** những hóa đơn đã hủy trên KiotViet.
   5. **Đối chiếu tồn kho**: chỉ báo các mã lệch. Muốn sửa thì bấm **Chỉnh tồn BeautyStore theo KiotViet**.
3. Kết quả mỗi lần chạy hiện ở thẻ Tự động, gồm nhật ký 60 lần gần nhất.

Điều kiện: máy tính bật, ứng dụng Claude mở, và cả KiotViet lẫn web BeautyStore đã **đăng nhập sẵn trong trình duyệt của Claude**. Claude không nhập mật khẩu; nếu bị đăng xuất, tác vụ sẽ báo để bạn đăng nhập lại.

Chạy tay: ở thẻ Tự động bấm **Chạy ngay bằng file Excel** rồi chọn 1–3 file xuất từ KiotViet.

Chưa đồng bộ: phiếu **trả hàng** của khách, phiếu **kiểm kho** của KiotViet (lệch tồn sẽ hiện ở bước đối chiếu), và thay đổi thông tin khách.
