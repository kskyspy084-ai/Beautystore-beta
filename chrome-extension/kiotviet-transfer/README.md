# BeautyStore – Hỗ trợ chuyển KiotViet (bản 1.8.0)

Tiện ích nhận các hóa đơn được chọn trên BeautyStore (trang **Hóa đơn chuyển KiotViet**) rồi điền vào màn hình Bán hàng của KiotViet:

1. Tự chuyển KiotViet sang chế độ **Bán nhanh** (nhận đúng nút đang chọn ở thanh dưới; không dùng Bán thường / Bán giao hàng vì Bán giao hàng tính tiền thu hộ COD).
2. Thêm **đúng hàng và đúng số lượng** của hóa đơn BeautyStore (các dòng cùng mã được gộp; nhập thẳng số lượng, không quét lặp).
3. Chọn khách theo **số điện thoại** (không ghi chú vào hóa đơn KiotViet), chọn đúng **phương thức thanh toán**.
   - KiotViet chưa có khách đó: tự tạo khách mới bằng **tên + SĐT** qua form "Thêm khách hàng" của KiotViet (bản 1.5.0, tắt được bằng ô "Khách chưa có trên KiotViet: tự tạo mới" trong khung tiện ích; tắt thì để Khách lẻ). Đơn BeautyStore không có SĐT vẫn là Khách lẻ. Cần quyền **Thêm khách hàng** trên KiotViet.
4. **Khớp tiền:** nếu KiotViet tính cao hơn tổng BeautyStore, phần chênh lệch được đưa vào ô **Giảm giá** của hóa đơn, để **Khách cần trả trên KiotViet = tổng tiền trên BeautyStore**.
   - Nếu KiotViet tính **thấp hơn** BeautyStore (giảm giá không thể âm), tiện ích dừng và báo lệch bao nhiêu để sửa giá tay.
5. Mặc định tiện ích **không bấm Thanh toán**. Nhân viên kiểm tra rồi tự bấm **THANH TOÁN**. Khi KiotViet lưu xong (giỏ trống), tiện ích tự ghi nhận "Đã chuyển" về BeautyStore (kèm mã hóa đơn KiotViet nếu đọc được) và chuẩn bị hóa đơn kế tiếp.
   - Nếu tab BeautyStore đang đóng, kết quả được giữ trong tiện ích và tự ghi về máy chủ khi mở lại trang Hóa đơn chuyển KiotViet.

## Tự tạo hàng chưa có trên KiotViet – mới ở bản 1.3.0

Tích **"Hàng chưa có trên KiotViet: tự tạo mới"** trong khung tiện ích (mặc định bật). Khi một mã của hóa đơn BeautyStore không tìm thấy trên KiotViet, tiện ích mở form **+ Thêm mới hàng hóa** của chính KiotViet, điền rồi bấm Lưu:
- **Mã hàng** = SKU BeautyStore (KiotViet chỉ nhận chữ, số, dấu "-", tối đa 40 ký tự; SKU không hợp lệ thì dùng mã vạch); **Mã vạch** = mã vạch BeautyStore (tối đa 16 ký tự);
- **Tên hàng**, **Đơn vị**, **Giá bán** = đơn giá trên hóa đơn BeautyStore, **Giá vốn** = giá vốn BeautyStore;
- **Nhóm hàng** = "Mỹ Phẩm" (bắt buộc trên KiotViet), **Tồn kho** = đúng số lượng bán của hóa đơn (bản 1.5.1), bán xong tồn về 0.

KiotViet lưu xong tự thêm hàng vào giỏ, tiện ích đặt đúng số lượng và chạy tiếp. Khung tiện ích ghi rõ hàng nào vừa được tạo.

Tài khoản KiotViet cần quyền **Thêm hàng hóa**. Mã hàng trùng với hàng đã có thì KiotViet từ chối lưu và tiện ích dừng, không tạo trùng.

## Tự nâng tồn hàng thiếu tồn – mới ở bản 1.6.0

KiotViet của cửa hàng đang tắt "Cho phép bán hàng khi hết tồn kho", nên hàng tồn ít hơn số lượng bán bị chặn. Tích **"Hàng thiếu tồn trên KiotViet: tự kiểm kho nâng tồn = số lượng bán"** (mặc định bật):
- Sau khi thêm hàng vào giỏ, tiện ích so tồn KiotViet với số lượng bán. Dòng nào thiếu, tiện ích mở **một tab quản lý KiotViet riêng** (trang Kiểm kho), tạo **1 phiếu kiểm kho** gồm các dòng thiếu với **Thực tế = số lượng bán**, ghi chú `BeautyStore <mã đơn>: nâng tồn bằng số lượng bán`, bấm **Hoàn thành → Đồng ý (Cân bằng kho)**.
- Xong quay lại bán; bán xong tồn về 0. Khung tiện ích ghi rõ mã phiếu và tồn trước → sau.
- Hàng quản lý theo **lô / serial** trên KiotViet: tiện ích không tự kiểm kho, dừng và báo để xử lý tay.
- Lỗi bất kỳ khi kiểm kho → dừng, **không** thanh toán. Cần quyền **Kiểm kho** (tạo + cân bằng) trên KiotViet.

## Chạy tự động (tự bấm Thanh toán) – mới ở bản 1.2.0

Trong khung tiện ích trên KiotViet, tích **"Tự bấm THANH TOÁN khi khớp và chạy liên tục"** rồi bấm **Bắt đầu chạy tự động**. Lựa chọn được nhớ cho lần sau.

Với mỗi hóa đơn, sau khi điền xong tiện ích **kiểm tra lại toàn bộ giỏ** và chỉ bấm THANH TOÁN khi khớp hết:
- đúng từng mã hàng và tổng số lượng, không có hàng lạ trong giỏ;
- **Khách cần trả** = tổng BeautyStore, và ô **Khách thanh toán** cũng bằng số đó (tránh KiotViet ghi nợ cho khách);
- đúng khách (theo SĐT; khách chưa có trên KiotViet thì Khách lẻ), đúng phương thức thanh toán.

Lệch bất kỳ điểm nào → **dừng chạy tự động, không thanh toán**, hiện lý do. Bạn sửa trên KiotViet rồi tự bấm THANH TOÁN (tiện ích vẫn ghi nhận), hoặc xóa giỏ và hủy phiên.

Tiện ích cũng dừng khi: KiotViet không lưu xong sau 30 giây (thường do có hộp thoại bật lên), bấm **Dừng tự động**, hoặc **tải lại trang KiotViet** (để tránh tạo trùng hóa đơn; bấm Bắt đầu lại để chạy tiếp).

Nên làm trước khi chạy tự động:
- **In hóa đơn (bản 1.4.0):** khi đang chạy tự động, tiện ích tự bỏ qua lệnh in của KiotViet (hộp in của Chrome không hiện) và tự bấm Hủy / Bỏ qua nếu KiotViet hiện hộp hỏi in. Ở chế độ thường, in vẫn như bình thường. Nếu không bao giờ cần in, có thể tắt hẳn tự động in trong thiết lập in của KiotViet.
- Chạy thử chế độ tự động với 1–2 hóa đơn và đối chiếu bên KiotViet trước khi chạy cả lô.

Yêu cầu: Chrome 111 trở lên; tài khoản KiotViet đang đăng nhập có quyền **sửa giảm giá hóa đơn**; hàng trên KiotViet có mã hàng / mã vạch trùng với BeautyStore.

## Cài / cập nhật tiện ích

1. Mở `chrome://extensions` trong Chrome, bật **Chế độ dành cho nhà phát triển**.
2. Lần đầu: **Tải tiện ích đã giải nén** → chọn thư mục `chrome-extension/kiotviet-transfer`.
   Cập nhật: bấm nút **Tải lại** (mũi tên vòng) ở thẻ tiện ích.
3. Tải lại cả trang BeautyStore và trang Bán hàng KiotViet.

## Lưu ý

- Trước khi bấm "Điền hóa đơn này", giỏ hàng KiotViet phải trống (hoặc mở hóa đơn mới bằng dấu +).
- Hóa đơn bị kẹt ở "Chờ tạo trên KiotViet" (phiên bị hủy): trên BeautyStore chọn hóa đơn đó → **Đưa về chưa chuyển** rồi chuyển lại.
- Hóa đơn BeautyStore bị hủy sau khi đã chuyển sẽ hiện **"Cần hủy trên KiotViet"**: hủy tay hóa đơn tương ứng bên KiotViet.

## Xuất HĐ từ điện thoại (máy trạm tự xuất) – mới ở bản 1.7.0

Điện thoại không chạy được tiện ích Chrome, nên chia việc:

**Máy tính ở shop (máy trạm, làm một lần):**
1. Chrome có tiện ích này, đăng nhập KiotViet, mở trang **Bán hàng** KiotViet.
2. Mở web quản lý › **Xuất HĐ**, tích **"Máy này tự xuất HĐ gửi từ điện thoại"** (máy nhớ lựa chọn).
3. Trong khung tiện ích bên KiotViet, tích **"Tự bấm THANH TOÁN khi khớp"** (nếu không tích, tiện ích chỉ điền hóa đơn và chờ người bấm).
4. Để nguyên hai trang mở, máy không tắt / ngủ.

**Trên điện thoại:** web quản lý › **Xuất HĐ** › chọn hóa đơn › **Gửi máy tính xuất**. Trạng thái: *Chờ máy tính xuất* → *Chờ tạo trên KiotViet* → *Đã chuyển • HDxxxx*. Trang tự cập nhật mỗi 30 giây.

- Máy trạm kiểm tra mỗi 30 giây, nhận tối đa 20 hóa đơn mỗi lần, làm lần lượt.
- Hóa đơn bị dừng (lệch tiền, thiếu mã, lỗi KiotViet…) hiện **"Lỗi: …"** ngay dưới hóa đơn trên điện thoại. Phiên trên máy trạm dừng ở hóa đơn đó cho tới khi có người xử lý trên máy tính (làm tiếp hoặc Hủy phiên rồi "Đưa về chưa chuyển").
- Muốn hủy hóa đơn đã gửi mà máy trạm chưa nhận: chọn hóa đơn › **Hủy yêu cầu xuất**.
- Chỉ dùng **một** máy trạm.
- Máy chủ cần chạy `server/xuat_hd_tu_dien_thoai.sql` (hoặc `schema.sql` bản mới) một lần.

## Chọn đúng tài khoản nhận chuyển khoản – mới ở bản 1.8.0

Hóa đơn BeautyStore **Chuyển khoản** có ghi tài khoản nhận (chọn ở màn Bán hàng). Khi điền sang KiotViet, tiện ích chọn ô **Tài khoản nhận** của KiotViet theo **đúng số tài khoản** đó, và kiểm tra lại trước khi tự thanh toán (lệch thì dừng, không thanh toán).
- KiotViet chưa có tài khoản cùng số → dừng và báo: thêm tài khoản đó trong KiotViet (Thiết lập › Tài khoản ngân hàng).
- Hóa đơn cũ chưa ghi tài khoản nhận → giữ tài khoản mặc định của KiotViet (khung tiện ích có ghi chú).

## Cảnh báo KiotViet đổi giao diện – mới ở bản 1.9.0

Tiện ích chạy tự động bằng cách tìm các nút / ô / dữ liệu trên trang bán hàng KiotViet. Khi KiotViet đổi giao diện, tiện ích có thể không hoàn tất. Bản 1.9.0 tự phát hiện và báo:

- **Tự kiểm tra**: 8 giây sau khi mở trang Bán hàng KiotViet và mỗi 10 phút, tiện ích kiểm tra các phần nó dựa vào (ô tìm hàng, nút Bán nhanh, nút THANH TOÁN, giỏ hàng, gợi ý tồn kho…). Mục quan trọng hỏng 2 lần liên tiếp (cách nhau 1 phút) mới báo, tránh báo nhầm lúc trang đang nạp.
- **Lỗi lúc chạy** có dạng "Không thấy nút… / Không mở được form… / không phản hồi" cũng được báo là nghi giao diện đổi.
- **KiotViet cập nhật phiên bản** (tên tệp mã của trang đổi): nhắc theo dõi lần chuyển kế tiếp.

Khi có cảnh báo:
- Khung tiện ích trên KiotViet hiện ô đỏ, liệt kê mục bị hỏng. Nếu lỗi nằm ở phần tự kiểm tra, tiện ích **không tự chạy phiên mới** (vẫn bấm chạy tay được).
- Trang **Xuất HĐ** của BeautyStore (mọi máy, kể cả điện thoại) hiện khung đỏ "KiotViet có thể đã đổi giao diện" kèm danh sách. Cần chạy `server/kiotviet_canh_bao_giao_dien.sql` một lần trên Supabase.
- Gửi danh sách đó cho người phụ trách để chỉnh tiện ích. Cảnh báo tự tắt khi tự kiểm tra thấy ổn và chuyển xong một hóa đơn.

## Cửa sổ máy trạm luôn chạy – mới ở bản 1.16.0

Dùng cùng công cụ `cong cu/giu-chrome-may-tram` (xem `HUONG_DAN.md` trong thư mục đó): Chrome luôn chạy trên máy trạm, kể cả khi nhân viên quên mở hay lỡ đóng.
- Trang `popup.html#tram` (khung tiện ích mở thành tab) nằm trong một cửa sổ Chrome **thu nhỏ riêng**. Tiêu đề có giờ lần cuối hỏi được tiện ích (nhịp tim), để công cụ biết tiện ích còn chạy.
- Lỡ đóng cửa sổ đó: mỗi phút tiện ích tự mở lại (thu nhỏ, không giành màn hình). Tab mới mở trong cửa sổ này tự được chuyển sang cửa sổ khác. Có nhiều cửa sổ máy trạm thì chỉ giữ cái mới nhất.
- Không muốn giữ nữa: trong cửa sổ máy trạm bấm **Thôi giữ cửa sổ này**.

## Công tắc "Tự động chuyển sang KiotViet" – mới ở bản 1.17.0

Trang **Xuất HĐ** của web quản lý có công tắc **Tự động chuyển sang KiotViet** (chỉ admin bật / tắt; lưu ở `store_settings.kiotviet_auto_transfer`, không cần chạy SQL).
- **Tắt** (mặc định): như trước, hóa đơn chờ admin tích chọn rồi bấm **Chuyển KiotViet / Gửi máy tính xuất**.
- **Bật**: máy trạm (tiện ích đã đăng nhập máy trạm và bật "Máy này tự xuất HĐ", hoặc trang Xuất HĐ đang tích "Máy này tự xuất HĐ") tự nhận cả hóa đơn **Chưa chuyển** vào Xuất HĐ **từ lúc bật**, không cần bấm nút. Hóa đơn có từ trước lúc bật vẫn phải tích chọn và bấm Chuyển (tránh đẩy cả loạt hóa đơn cũ).
- Hóa đơn lỗi (thiếu mã, lệch tiền…) vẫn dừng và báo lỗi như cũ, không tự thử lại liên tục.

## Theo dõi máy trạm từ web, hủy phiên, thử lại – mới ở bản 1.18.0

Cần chạy `server/theo_doi_may_tram_xuat_hd.sql` trên Supabase một lần. Chưa chạy thì tiện ích vẫn xuất HĐ bình thường, chỉ không báo về web.

- **Báo tình hình:** mỗi phút, và ngay khi xong hoặc lỗi một hóa đơn, máy trạm báo về web Xuất HĐ. Thông tin gồm: đang chờ hay đang xuất x/y, hóa đơn đang làm, lỗi làm phiên dừng, cửa sổ KiotViet ngầm còn mở không, phiên có đứng quá 8 phút không.
- **Khung "Máy trạm xuất HĐ" trên web:** quá 3 phút máy trạm không báo về thì hiện **Mất liên lạc** (Chrome máy trạm hoặc máy ở shop tắt, mất mạng…).
- **Hủy phiên từ web:** máy trạm nhận lệnh trong khoảng 1 phút và đóng cửa sổ KiotViet ngầm.
  - Hóa đơn đang xuất dở được ghi lỗi để kiểm tra trên KiotViet. Chưa thanh toán thì bấm **Thử lại**. Đã thanh toán thì đừng thử lại, vì sẽ trùng.
  - Hóa đơn chưa tới lượt được đưa về "Chưa chuyển".
- **Thử lại:** áp dụng cho hóa đơn lỗi hoặc kẹt ở "Chờ tạo trên KiotViet". Hóa đơn về "Chờ máy tính xuất" và máy trạm làm lại. Không thử lại được hóa đơn đang nằm trong phiên đang chạy: phải hủy phiên trước.
