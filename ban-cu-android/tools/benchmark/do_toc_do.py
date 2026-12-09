# -*- coding: utf-8 -*-
"""
Đo tốc độ các truy vấn của BeautyStore (phiên bản 1.3) trên database mô phỏng.
Ví dụ:
    python do_toc_do.py                    (đo file bench.db)
    python do_toc_do.py --file khac.db
    python do_toc_do.py --he-so 8          (máy điện thoại yếu: chậm hơn máy tính 8 lần)
"""
import sqlite3, time, statistics, os, sys, argparse, datetime, zipfile
try:
    sys.stdout.reconfigure(encoding='utf-8')
except Exception:
    pass
ap = argparse.ArgumentParser(description="Đo tốc độ truy vấn BeautyStore")
ap.add_argument("--file", default="bench.db", help="file database cần đo (mặc định bench.db)")
ap.add_argument("--he-so", type=float, default=6, help="điện thoại chậm hơn máy tính bao nhiêu lần (mặc định 6)")
ap.add_argument("--lan", type=int, default=3, help="số lần chạy mỗi truy vấn, lấy trung vị (mặc định 3)")
ap.add_argument("--sao-luu", action="store_true", help="đo thêm thời gian và dung lượng file sao lưu .zip")
A = ap.parse_args()
if not os.path.exists(A.file):
    sys.exit(f"Không thấy file {A.file}. Hãy chạy trước: python tao_du_lieu.py")

con = sqlite3.connect(A.file)
DAY = 86400000
NOW = int(time.time() * 1000)
def sod(dt): return int(dt.replace(hour=0, minute=0, second=0, microsecond=0).timestamp() * 1000)
now_dt = datetime.datetime.now()
TODAY = sod(now_dt); EOD = TODAY + DAY - 1
MONTH = sod(now_dt.replace(day=1))
YEAR = sod(now_dt.replace(month=1, day=1))
ALL = (0, 2**62)
pid = con.execute("SELECT id FROM products ORDER BY id LIMIT 1 OFFSET (SELECT COUNT(*)/2 FROM products)").fetchone()[0]
barcode = con.execute("SELECT barcode FROM products WHERE id=?", (pid,)).fetchone()[0]
sid = con.execute("SELECT MIN(id) FROM suppliers").fetchone()[0]
cid = con.execute("SELECT MIN(id) FROM customers").fetchone()[0]

PROFIT = ("SELECT oi.productId, MAX(oi.productName), COALESCE(MAX(p.brand),''), COALESCE(MAX(p.imagePath),''), SUM(oi.quantity), "
          "SUM(oi.quantity*oi.unitPrice), SUM(oi.discountShare), SUM(oi.quantity*oi.unitCost) FROM order_items oi "
          "INNER JOIN orders o ON o.id=oi.orderId LEFT JOIN products p ON p.id=oi.productId "
          "WHERE o.status='COMPLETED' AND o.createdAt BETWEEN ? AND ? GROUP BY oi.productId "
          "ORDER BY SUM(oi.quantity*oi.unitPrice)-SUM(oi.discountShare)-SUM(oi.quantity*oi.unitCost) DESC")
SEARCH = "(?='' OR code LIKE '%'||?||'%' OR customerName LIKE '%'||?||'%' OR customerPhone LIKE '%'||?||'%')"
PAGE = f"SELECT * FROM orders WHERE createdAt BETWEEN ? AND ? AND {SEARCH} ORDER BY createdAt DESC LIMIT ?"
SUMM = (f"SELECT COUNT(*), COALESCE(SUM(CASE WHEN status='COMPLETED' THEN 1 ELSE 0 END),0), "
        f"COALESCE(SUM(CASE WHEN status='COMPLETED' THEN total ELSE 0 END),0) FROM orders WHERE createdAt BETWEEN ? AND ? AND {SEARCH}")

Q = [
 ("TRANG ĐẦU", None, None),
 ("Doanh thu hôm nay", "SELECT COUNT(*), COALESCE(SUM(total),0), COALESCE(SUM(totalCost),0) FROM orders WHERE status='COMPLETED' AND createdAt BETWEEN ? AND ?", (TODAY, EOD)),
 ("Doanh thu tháng", "SELECT COUNT(*), COALESCE(SUM(total),0), COALESCE(SUM(totalCost),0) FROM orders WHERE status='COMPLETED' AND createdAt BETWEEN ? AND ?", (MONTH, EOD)),
 ("Top 5 lãi tháng", PROFIT + " LIMIT 5", (MONTH, EOD)),
 ("Cảnh báo hạn sử dụng", "SELECT b.id, b.productId, p.name, p.variant, p.brand, b.lotNumber, b.expiryDate, b.quantity, b.costPrice, p.salePrice FROM batches b INNER JOIN products p ON p.id=b.productId WHERE b.quantity>0 AND p.active=1 AND b.expiryDate IS NOT NULL AND b.expiryDate<=? ORDER BY b.expiryDate, p.name", (TODAY + 90 * DAY,)),
 ("Giá trị tồn kho", "SELECT COALESCE(SUM(b.quantity*b.costPrice),0) FROM (SELECT productId, quantity, costPrice FROM batches WHERE quantity>0 LIMIT -1) b INNER JOIN products p ON p.id=b.productId WHERE p.active=1", ()),
 ("Sắp hết hàng (5 dòng + đếm)", "SELECT *, (SELECT COUNT(*) FROM products WHERE active=1 AND stock<=minStock) FROM products WHERE active=1 AND stock<=minStock ORDER BY stock, name LIMIT 5", ()),
 ("5 đơn gần đây", "SELECT * FROM orders ORDER BY createdAt DESC LIMIT 5", ()),
 ("BÁN HÀNG", None, None),
 ("Danh sách sản phẩm", "SELECT * FROM products WHERE active=1 ORDER BY name", ()),
 ("Tồn còn hạn (chạy lại sau mỗi đơn)", "SELECT productId, SUM(quantity), MIN(expiryDate) FROM (SELECT productId, quantity, expiryDate FROM batches WHERE quantity>0 AND (expiryDate IS NULL OR expiryDate>=?) LIMIT -1) GROUP BY productId", (TODAY,)),
 ("Tìm theo mã vạch", "SELECT * FROM products WHERE barcode=? AND barcode!='' LIMIT 1", (barcode,)),
 ("Chọn lô xuất kho khi thanh toán", "SELECT * FROM batches WHERE productId=? AND quantity>0 AND (expiryDate IS NULL OR expiryDate>=?) ORDER BY CASE WHEN expiryDate IS NULL THEN 1 ELSE 0 END, expiryDate, createdAt, id", (pid, TODAY)),
 ("Sinh mã hóa đơn", "SELECT COUNT(*) FROM orders WHERE createdAt BETWEEN ? AND ?", (TODAY, EOD)),
 ("ĐƠN HÀNG", None, None),
 ("Hôm nay (trang đầu 200 đơn)", PAGE, (TODAY, EOD, '', '', '', '', 200)),
 ("Tháng này (trang đầu 200 đơn)", PAGE, (MONTH, EOD, '', '', '', '', 200)),
 ("Tất cả (trang đầu 200 đơn)", PAGE, (*ALL, '', '', '', '', 200)),
 ("Tất cả: đếm + tổng tiền", SUMM, (*ALL, '', '', '', '')),
 ("Tìm SĐT '0812' trong tất cả", PAGE, (*ALL, '0812', '0812', '0812', '0812', 200)),
 ("CHI TIẾT", None, None),
 ("Sản phẩm: lô hàng", "SELECT * FROM batches WHERE productId=? ORDER BY CASE WHEN quantity>0 THEN 0 ELSE 1 END, CASE WHEN expiryDate IS NULL THEN 1 ELSE 0 END, expiryDate, createdAt", (pid,)),
 ("Sản phẩm: lịch sử nhập", "SELECT pi.id, r.id, r.code, r.createdAt, r.supplierId, r.supplierName, pi.quantity, pi.unitCost, pi.lotNumber, pi.expiryDate FROM purchase_items pi INNER JOIN purchase_receipts r ON r.id=pi.receiptId WHERE pi.productId=? ORDER BY r.createdAt DESC", (pid,)),
 ("Sản phẩm: lãi thực tế (mọi thời gian)", "SELECT COALESCE(SUM(oi.quantity),0), COALESCE(SUM(oi.quantity*oi.unitPrice),0), COALESCE(SUM(oi.discountShare),0), COALESCE(SUM(oi.quantity*oi.unitCost),0) FROM order_items oi INNER JOIN orders o ON o.id=oi.orderId WHERE o.status='COMPLETED' AND oi.productId=?", (pid,)),
 ("Khách hàng: danh sách", "SELECT * FROM customers ORDER BY name", ()),
 ("Khách hàng: lịch sử mua", "SELECT * FROM orders WHERE customerId=? ORDER BY createdAt DESC", (cid,)),
 ("NCC: sản phẩm đã cung cấp", "SELECT pi.productId, MAX(pi.productName), SUM(pi.quantity), SUM(pi.quantity*pi.unitCost), MIN(pi.unitCost), MAX(pi.unitCost), (SELECT pi2.unitCost FROM purchase_items pi2 INNER JOIN purchase_receipts r2 ON r2.id=pi2.receiptId WHERE pi2.productId=pi.productId AND r2.supplierId=? ORDER BY r2.createdAt DESC, pi2.id DESC LIMIT 1), MAX(r.createdAt) FROM purchase_items pi INNER JOIN purchase_receipts r ON r.id=pi.receiptId WHERE r.supplierId=? GROUP BY pi.productId ORDER BY MAX(r.createdAt) DESC", (sid, sid)),
 ("NCC: lãi từ hàng NCC (mọi thời gian)", "SELECT COALESCE(SUM(oi.quantity),0), COALESCE(SUM(oi.quantity*oi.unitPrice),0), COALESCE(SUM(oi.discountShare),0), COALESCE(SUM(oi.quantity*oi.unitCost),0) FROM order_items oi INNER JOIN orders o ON o.id=oi.orderId WHERE o.status='COMPLETED' AND oi.supplierId=?", (sid,)),
 ("BÁO CÁO", None, None),
 ("Tháng: doanh thu theo ngày", "SELECT strftime('%Y-%m-%d', createdAt/1000, 'unixepoch', 'localtime') AS day, SUM(total), SUM(total-totalCost) FROM orders WHERE status='COMPLETED' AND createdAt BETWEEN ? AND ? GROUP BY day ORDER BY day", (MONTH, EOD)),
 ("Năm: doanh thu theo ngày", "SELECT strftime('%Y-%m-%d', createdAt/1000, 'unixepoch', 'localtime') AS day, SUM(total), SUM(total-totalCost) FROM orders WHERE status='COMPLETED' AND createdAt BETWEEN ? AND ? GROUP BY day ORDER BY day", (YEAR, EOD)),
 ("Năm: lãi theo sản phẩm", PROFIT, (YEAR, EOD)),
 ("Năm: lãi theo nhà cung cấp", "SELECT MAX(oi.supplierId), oi.supplierName, COUNT(DISTINCT oi.productId), SUM(oi.quantity), SUM(oi.quantity*oi.unitPrice), SUM(oi.discountShare), SUM(oi.quantity*oi.unitCost) FROM order_items oi INNER JOIN orders o ON o.id=oi.orderId WHERE o.status='COMPLETED' AND o.createdAt BETWEEN ? AND ? GROUP BY oi.supplierName ORDER BY 5 DESC", (YEAR, EOD)),
]

counts = con.execute("SELECT (SELECT COUNT(*) FROM products),(SELECT COUNT(*) FROM orders),(SELECT COUNT(*) FROM order_items),(SELECT COUNT(*) FROM batches),(SELECT COUNT(*) FROM customers)").fetchone()
print(f"Database: {A.file}  ({os.path.getsize(A.file)/1e6:.0f} MB)")
print(f"  {counts[0]:,} mã hàng • {counts[1]:,} hóa đơn • {counts[2]:,} dòng hàng • {counts[3]:,} lô • {counts[4]:,} khách")
print(f"  Ước tính điện thoại = máy tính × {A.he_so:g}\n")
print(f"{'Thao tác':<40}{'Máy tính':>11}{'Điện thoại':>13}{'Số dòng':>11}   Đánh giá")
print("-" * 92)
slow = ok = fast = 0
for name, sql, args in Q:
    if sql is None:
        print(f"\n[{name}]"); continue
    ts = []
    for _ in range(A.lan):
        t = time.perf_counter(); rows = con.execute(sql, args).fetchall(); ts.append((time.perf_counter() - t) * 1000)
    ms = statistics.median(ts); phone = ms * A.he_so
    if phone < 150: verdict = "tức thì"; fast += 1
    elif phone < 600: verdict = "hơi trễ, chấp nhận được"; ok += 1
    else: verdict = "CHẬM"; slow += 1
    print(f"  {name:<38}{ms:8.1f} ms{phone:9.0f} ms{len(rows):>11,}   {verdict}")
print("-" * 92)
print(f"Tổng kết: {fast} tức thì (<150 ms) • {ok} chấp nhận được (150–600 ms) • {slow} chậm (>600 ms) trên điện thoại")

if A.sao_luu:
    print("\nĐo sao lưu (.zip chứa file database)...")
    t = time.perf_counter()
    with zipfile.ZipFile("_thu_sao_luu.zip", "w", zipfile.ZIP_DEFLATED, compresslevel=5) as z:
        z.write(A.file, "database.db")
    sec = time.perf_counter() - t
    print(f"  File sao lưu: {os.path.getsize('_thu_sao_luu.zip')/1e6:.0f} MB, mất {sec:.1f} giây trên máy tính (~{sec*A.he_so:.0f} giây trên điện thoại, chạy ngầm)")
    os.remove("_thu_sao_luu.zip")
con.close()
