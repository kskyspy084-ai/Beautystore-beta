# Công cụ đo tải trên máy tính

| File | Việc làm |
|---|---|
| `tao_du_lieu.py` | Tạo database BeautyStore mô phỏng cỡ lớn (cấu trúc y hệt ứng dụng 1.3, đăng nhập được admin / admin123) |
| `do_toc_do.py` | Đo thời gian các truy vấn ứng dụng dùng |
| `kiem_tra_toan_ven.py` | Đối chiếu 14 quy tắc nghiệp vụ (cùng bộ quy tắc với ứng dụng) |

## Cách dùng
```
python tao_du_lieu.py           # tạo bench.db: 3.000 mã hàng, 300.000 hóa đơn / 5 năm (~15–60 giây, ~150 MB)
python do_toc_do.py --sao-luu   # đo tốc độ
python kiem_tra_toan_ven.py     # kiểm tra toàn vẹn
```
(macOS / Linux: dùng `python3`)

## Chạy dữ liệu này trực tiếp trong ứng dụng
1. Chép `bench.db` vào điện thoại (cáp USB vào thư mục Download, hoặc tải lên Google Drive).
2. Ứng dụng: **Thêm › Kiểm tra hiệu năng › Nhập database từ máy tính (.db)** › chọn file › **Nhập**.
3. Ứng dụng tự khởi động lại ở chế độ demo, đăng nhập **admin / admin123**.
4. Trong **Kiểm tra hiệu năng**: *Chạy đo tốc độ*, *Kiểm tra toàn vẹn*, *Bán thử tự động*.

## Tùy chọn
| Lệnh | Ý nghĩa |
|---|---|
| `python tao_du_lieu.py --ma-hang 1500 --hoa-don 100000 --nam 3` | Số lượng khác |
| `python tao_du_lieu.py --khach 30000 --ton-kho 8000` | Đổi số khách, tồn kho |
| `python tao_du_lieu.py --file lon.db --hoa-don 1000000` | Tạo file khác |
| `python do_toc_do.py --file lon.db --he-so 8` | Đo file khác, điện thoại yếu hơn |
| `python kiem_tra_toan_ven.py --file lon.db` | Kiểm tra file khác |
| `python tao_du_lieu.py -h` | Xem tất cả tùy chọn |
