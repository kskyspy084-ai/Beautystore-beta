# -*- coding: utf-8 -*-
"""
Kiểm tra toàn vẹn dữ liệu BeautyStore: đối chiếu các quy tắc nghiệp vụ trên toàn bộ database.
Cùng bộ quy tắc với màn hình "Kiểm tra hiệu năng › Kiểm tra toàn vẹn dữ liệu" trong ứng dụng.
    python kiem_tra_toan_ven.py [--file bench.db]
"""
import sqlite3, sys, time, argparse
try:
    sys.stdout.reconfigure(encoding='utf-8')
except Exception:
    pass
ap = argparse.ArgumentParser(); ap.add_argument("--file", default="bench.db"); A = ap.parse_args()
con = sqlite3.connect(A.file)
CHECKS = [
 ("Tồn kho sản phẩm = tổng số lượng các lô",
  "SELECT COUNT(*) FROM products p WHERE p.stock != (SELECT COALESCE(SUM(b.quantity),0) FROM batches b WHERE b.productId=p.id)"),
 ("Không có lô hàng số lượng âm", "SELECT COUNT(*) FROM batches WHERE quantity < 0"),
 ("Không có lô còn lại nhiều hơn số đã nhập", "SELECT COUNT(*) FROM batches WHERE quantity > initialQuantity"),
 ("Tổng tiền = tiền hàng − giảm giá − điểm",
  "SELECT COUNT(*) FROM orders WHERE total != MAX(0, subtotal - discount - pointsUsed*1000)"),
 ("Tiền hàng hóa đơn = tổng các dòng",
  "SELECT COUNT(*) FROM orders o LEFT JOIN (SELECT orderId, SUM(quantity*unitPrice) s FROM order_items GROUP BY orderId) x ON x.orderId=o.id WHERE o.subtotal != COALESCE(x.s,0)"),
 ("Giá vốn hóa đơn = tổng giá vốn các dòng",
  "SELECT COUNT(*) FROM orders o LEFT JOIN (SELECT orderId, SUM(quantity*unitCost) c FROM order_items GROUP BY orderId) x ON x.orderId=o.id WHERE o.totalCost != COALESCE(x.c,0)"),
 ("Giảm giá phân bổ khớp đúng từng hóa đơn",
  "SELECT COUNT(*) FROM orders o LEFT JOIN (SELECT orderId, SUM(discountShare) d FROM order_items GROUP BY orderId) x ON x.orderId=o.id WHERE (o.subtotal - o.total) != COALESCE(x.d,0)"),
 ("Dòng hàng trỏ tới sản phẩm tồn tại",
  "SELECT COUNT(*) FROM order_items oi LEFT JOIN products p ON p.id=oi.productId WHERE p.id IS NULL"),
 ("Dòng hàng trỏ tới lô tồn tại",
  "SELECT COUNT(*) FROM order_items oi LEFT JOIN batches b ON b.id=oi.batchId WHERE oi.batchId IS NOT NULL AND b.id IS NULL"),
 ("Lô của dòng hàng đúng là lô của sản phẩm đó",
  "SELECT COUNT(*) FROM order_items oi JOIN batches b ON b.id=oi.batchId WHERE b.productId != oi.productId"),
 ("Giá vốn dòng hàng = giá nhập của lô đã xuất",
  "SELECT COUNT(*) FROM order_items oi JOIN batches b ON b.id=oi.batchId WHERE oi.unitCost != b.costPrice"),
 ("Phiếu nhập: tổng tiền = tổng các dòng",
  "SELECT COUNT(*) FROM purchase_receipts r LEFT JOIN (SELECT receiptId, SUM(quantity*unitCost) s FROM purchase_items GROUP BY receiptId) x ON x.receiptId=r.id WHERE r.total != COALESCE(x.s,0)"),
 ("Mã hóa đơn không bị trùng", "SELECT COUNT(*) FROM (SELECT code FROM orders GROUP BY code HAVING COUNT(*) > 1)"),
 ("Có tài khoản quản trị đang hoạt động", "SELECT CASE WHEN COUNT(*) > 0 THEN 0 ELSE 1 END FROM users WHERE role='ADMIN' AND active=1"),
]
print(f"Kiểm tra toàn vẹn: {A.file}\n")
bad = 0; t_all = time.perf_counter()
for name, sql in CHECKS:
    t = time.perf_counter(); n = con.execute(sql).fetchone()[0]; ms = (time.perf_counter() - t) * 1000
    ok = n == 0; bad += 0 if ok else 1
    print(f"  {'✓' if ok else '✗'} {name:<48} {'đạt' if ok else f'{n:,} bản ghi sai'}   ({ms:.0f} ms)")
print(f"\n{'TẤT CẢ ĐỀU ĐẠT' if bad == 0 else f'{bad} QUY TẮC KHÔNG ĐẠT'}  -  tổng {time.perf_counter()-t_all:.1f} giây")
