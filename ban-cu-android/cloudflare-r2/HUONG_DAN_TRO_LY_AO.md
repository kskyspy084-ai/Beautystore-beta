# Trợ lý ảo trong "Hỏi shop" (Claude Haiku 5.5)

```
Khách nhắn "Hỏi shop" ──▶ Worker "beautystore-anh" (/ai-reply) ──▶ Claude API (Haiku 5.5)
                                │ đọc sản phẩm, giá, ưu đãi        │
                                ▼                                   ▼
                            Supabase  ◀──── đăng câu trả lời ──── Worker
```

Trợ lý chỉ **đọc** dữ liệu: sản phẩm, giá, còn hàng, ưu đãi, điểm của đúng khách đang nhắn. Nó không sửa đơn, điểm hay giá.
Câu khó (khiếu nại, đổi trả, kích ứng da, giữ hàng, khách muốn gặp người thật) thì trợ lý chuyển cho nhân viên và tạm dừng với khách đó.

## 1. Lấy khóa Claude API (bạn tự làm)

1. Vào **console.anthropic.com**, đăng ký / đăng nhập (đây là tài khoản riêng, khác claude.ai).
2. **Billing**: nạp tiền trả trước (ít nhất 5 USD là dùng được rất lâu với Haiku 5.5).
3. **API Keys** → **Create Key** → đặt tên `beautystore-tro-ly` → chép khóa (bắt đầu bằng `sk-ant-`). Khóa chỉ hiện một lần.
4. Nên đặt giới hạn chi tiêu hằng tháng ở **Limits** (VD 5 USD) để yên tâm.

Không gửi khóa này cho ai, không dán vào web hay file nào khác ngoài Worker.

## 2. Chạy SQL

Supabase → **SQL Editor** → dán toàn bộ file `server/tro_ly_ao.sql` → **Run**.
Kết quả cuối hiện một dòng **AI_BOT_KEY** (chuỗi dài) → chép lại.

## 3. Cập nhật Worker

1. Cloudflare → **Workers & Pages** → `beautystore-anh` → **Edit code** → xóa hết → dán toàn bộ file **`worker.js`** mới → **Deploy**.
2. **Settings** → **Variables and Secrets** → **Add**, chọn loại **Secret**:

   | Tên | Giá trị |
   |---|---|
   | `ANTHROPIC_API_KEY` | khóa `sk-ant-...` ở bước 1 |
   | `AI_BOT_KEY` | chuỗi AI_BOT_KEY ở bước 2 |

3. **Deploy** lại nếu Cloudflare yêu cầu.

## 4. Bật trong web quản lý

**Cài đặt** → **🤖 Trợ lý ảo trong "Hỏi shop"**:
- Bấm **Kiểm tra Worker** → phải thấy "✓ Worker đã có khóa trợ lý".
- Viết **Hướng dẫn riêng**: giờ mở cửa, chính sách đổi trả, có giao hàng không, điều trợ lý không được hứa.
- Tick **Bật trợ lý ảo** → **Lưu**.

## Dùng hằng ngày

- Tin trợ lý gửi hiện tên "🤖 Trợ lý ảo" trong mục **Tin nhắn**.
- Nhân viên trả lời một khách thì trợ lý tự dừng với khách đó (mặc định 12 giờ, chỉnh trong Cài đặt).
- Nút **🤖 Dừng trợ lý / Bật lại trợ lý** ở đầu mỗi cuộc trò chuyện.
- Chi phí tháng này xem ở thẻ Trợ lý ảo trong Cài đặt (ước tính). Số chính xác xem ở console.anthropic.com → **Usage**.
- Giới hạn câu trả lời mỗi khách / mỗi ngày giúp tránh bị lạm dụng. Hết lượt thì trợ lý im, nhân viên trả lời như bình thường.

## Lỗi thường gặp

| Hiện tượng | Cách xử lý |
|---|---|
| Trợ lý không trả lời | Kiểm tra Worker trong Cài đặt; xem Worker → **Logs** |
| "Sai AI_BOT_KEY" | Chép lại khóa từ câu cuối file `tro_ly_ao.sql` (chạy lại file sẽ hiện lại khóa cũ) |
| "Sai ANTHROPIC_API_KEY" | Tạo khóa mới ở console.anthropic.com, dán lại vào Worker |
| "hết tiền" | Nạp thêm ở console.anthropic.com → Billing |

## Chi tiết sản phẩm bằng AI (worker.js 1.5.0)

Claude viết phần **Chi tiết sản phẩm** (giới thiệu, công dụng, thành phần, cách dùng, phù hợp, quy cách, xuất xứ, lưu ý) hiện dưới mục Đánh giá trên web khách.
Chỉ cần `ANTHROPIC_API_KEY` trong Worker (không cần bật trợ lý ảo).

1. Supabase › SQL Editor › chạy file `server/chi_tiet_san_pham.sql`.
2. Dán `worker.js` 1.5.0 vào Worker › Deploy.
3. Web quản lý › **Sản phẩm** › mở 1 sản phẩm › thẻ **📝 Chi tiết sản phẩm** › **✨ Viết bằng AI** để thử trước.
4. Ổn thì vào **Sản phẩm** › **✨ Chi tiết bằng AI** › **Bắt đầu** để viết cho tất cả (để trang mở tới khi xong; dừng giữa chừng thì lần sau chạy tiếp).

Chi phí ước tính (Haiku 5.5): ~15-30 đ mỗi sản phẩm; bật "tra web" ~500-1.000 đ mỗi sản phẩm.
Sản phẩm có "độ chắc chắn thấp" nên xem lại; nhân viên sửa tay thì không bị AI ghi đè.
