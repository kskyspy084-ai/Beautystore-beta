package com.beautystore.app.data

import com.beautystore.app.i18n.tr
import com.beautystore.app.util.Expiry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.random.Random

/** Kết quả một quy tắc kiểm tra toàn vẹn */
data class IntegrityResult(val name: String, val violations: Long, val ms: Double) {
    val ok: Boolean get() = violations == 0L
}

/** Kết quả bán thử tự động */
data class StressResult(
    val requested: Int,
    val succeeded: Int,
    val cancelled: Int,
    val errors: Int,
    val firstError: String?,
    val avgMs: Double,
    val p95Ms: Double,
    val maxMs: Double,
    val avgCancelMs: Double,
    val totalSeconds: Double
)

/**
 * Công cụ kiểm thử với dữ liệu lớn:
 * - [integrityCheck]: đối chiếu các quy tắc nghiệp vụ trên TOÀN BỘ database (chỉ đọc)
 * - [stressSales]: bán thử hàng loạt bằng đúng hàm thanh toán / hủy đơn của ứng dụng (ghi dữ liệu - chỉ dùng ở chế độ demo)
 */
object LoadTester {

    /** Mỗi truy vấn trả về số bản ghi vi phạm (0 = đạt) */
    private val checks = listOf(
        "Tồn kho sản phẩm = tổng số lượng các lô" to
            "SELECT COUNT(*) FROM products p WHERE p.stock != (SELECT COALESCE(SUM(b.quantity), 0) FROM batches b WHERE b.productId = p.id)",
        "Không có lô hàng số lượng âm" to
            "SELECT COUNT(*) FROM batches WHERE quantity < 0",
        "Không có lô còn lại nhiều hơn số đã nhập" to
            "SELECT COUNT(*) FROM batches WHERE quantity > initialQuantity",
        "Tổng tiền = tiền hàng − giảm giá − điểm" to
            "SELECT COUNT(*) FROM orders WHERE total != MAX(0, subtotal - discount - pointDiscount)",
        "Tiền hàng hóa đơn = tổng các dòng" to
            "SELECT COUNT(*) FROM orders o LEFT JOIN (SELECT orderId, SUM(quantity * unitPrice) s FROM order_items GROUP BY orderId) x " +
            "ON x.orderId = o.id WHERE o.subtotal != COALESCE(x.s, 0)",
        "Giá vốn hóa đơn = tổng giá vốn các dòng" to
            "SELECT COUNT(*) FROM orders o LEFT JOIN (SELECT orderId, SUM(quantity * unitCost) c FROM order_items GROUP BY orderId) x " +
            "ON x.orderId = o.id WHERE o.totalCost != COALESCE(x.c, 0)",
        "Giảm giá phân bổ khớp đúng từng hóa đơn" to
            "SELECT COUNT(*) FROM orders o LEFT JOIN (SELECT orderId, SUM(discountShare) d FROM order_items GROUP BY orderId) x " +
            "ON x.orderId = o.id WHERE (o.subtotal - o.total) != COALESCE(x.d, 0)",
        "Dòng hàng trỏ tới sản phẩm tồn tại" to
            "SELECT COUNT(*) FROM order_items oi LEFT JOIN products p ON p.id = oi.productId WHERE p.id IS NULL",
        "Dòng hàng trỏ tới lô tồn tại" to
            "SELECT COUNT(*) FROM order_items oi LEFT JOIN batches b ON b.id = oi.batchId WHERE oi.batchId IS NOT NULL AND b.id IS NULL",
        "Lô của dòng hàng đúng là lô của sản phẩm đó" to
            "SELECT COUNT(*) FROM order_items oi JOIN batches b ON b.id = oi.batchId WHERE b.productId != oi.productId",
        "Giá vốn dòng hàng = giá nhập của lô đã xuất" to
            "SELECT COUNT(*) FROM order_items oi JOIN batches b ON b.id = oi.batchId WHERE oi.unitCost != b.costPrice",
        "Phiếu nhập: tổng tiền = tổng các dòng" to
            "SELECT COUNT(*) FROM purchase_receipts r LEFT JOIN (SELECT receiptId, SUM(quantity * unitCost) s FROM purchase_items GROUP BY receiptId) x " +
            "ON x.receiptId = r.id WHERE r.total != COALESCE(x.s, 0)",
        "Mã hóa đơn không bị trùng" to
            "SELECT COUNT(*) FROM (SELECT code FROM orders GROUP BY code HAVING COUNT(*) > 1)",
        "Có tài khoản quản trị đang hoạt động" to
            "SELECT CASE WHEN COUNT(*) > 0 THEN 0 ELSE 1 END FROM users WHERE role = 'ADMIN' AND active = 1"
    )

    suspend fun integrityCheck(db: AppDatabase, onStep: (Int, Int, String) -> Unit): List<IntegrityResult> =
        withContext(Dispatchers.IO) {
            val sdb = db.openHelper.readableDatabase
            checks.mapIndexed { i, (name, sql) ->
                val label = tr(name)
                onStep(i, checks.size, label)
                val t = System.nanoTime()
                val n = sdb.query(sql).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
                IntegrityResult(label, n, (System.nanoTime() - t) / 1_000_000.0)
            }
        }

    /**
     * Bán thử [count] đơn liên tiếp bằng [StoreRepository.checkout] thật:
     * 1–3 sản phẩm mỗi đơn, ~25% đơn có giảm giá, ~50% có khách, thỉnh thoảng đổi điểm;
     * cứ 10 đơn thì hủy 1 đơn bằng [StoreRepository.cancelOrder] để kiểm tra hoàn kho.
     */
    suspend fun stressSales(repo: StoreRepository, user: User, count: Int, onProgress: (Int) -> Unit): StressResult =
        withContext(Dispatchers.IO) {
            val rnd = Random(System.currentTimeMillis())
            val today = Expiry.today()
            val customers = repo.customerDao.getAll()
            val times = ArrayList<Double>(count)
            val cancelTimes = ArrayList<Double>()
            var errors = 0
            var firstError: String? = null
            val start = System.nanoTime()

            for (i in 0 until count) {
                try {
                    val sellable = repo.batchDao.observeSellable(today).first().filter { it.qty > 0 }
                    check(sellable.isNotEmpty()) { tr("Đã hết hàng để bán thử") }
                    val lines = sellable.shuffled(rnd).take(1 + rnd.nextInt(3)).mapNotNull { s ->
                        repo.productDao.get(s.productId)?.let { p -> CartLine(p, minOf(s.qty, 1 + rnd.nextInt(2))) }
                    }
                    val subtotal = lines.sumOf { it.product.salePrice * it.quantity }
                    val discount = if (rnd.nextInt(4) == 0) subtotal / 10 / 1000 * 1000 else 0L
                    val customer = if (customers.isNotEmpty() && rnd.nextBoolean()) {
                        repo.customerDao.get(customers[rnd.nextInt(customers.size)].id)
                    } else null
                    var points = if (customer != null && customer.points >= 20 && rnd.nextInt(5) == 0) 10 else 0
                    if (points * StoreRepository.POINT_VALUE > subtotal - discount) points = 0

                    val t = System.nanoTime()
                    val orderId = repo.checkout(
                        lines, customer, discount, points,
                        PaymentMethod.all[rnd.nextInt(PaymentMethod.all.size)], 0, "Bán thử tự động", user
                    )
                    times += (System.nanoTime() - t) / 1_000_000.0

                    if (i % 10 == 9) {
                        val t2 = System.nanoTime()
                        repo.cancelOrder(orderId, "Bán thử: hủy để kiểm tra hoàn kho")
                        cancelTimes += (System.nanoTime() - t2) / 1_000_000.0
                    }
                } catch (e: Exception) {
                    errors++
                    if (firstError == null) firstError = e.message ?: e.javaClass.simpleName
                }
                onProgress(i + 1)
            }

            val sorted = times.sorted()
            StressResult(
                requested = count,
                succeeded = times.size,
                cancelled = cancelTimes.size,
                errors = errors,
                firstError = firstError,
                avgMs = if (times.isEmpty()) 0.0 else times.average(),
                p95Ms = if (sorted.isEmpty()) 0.0 else sorted[((sorted.size - 1) * 0.95).toInt()],
                maxMs = sorted.lastOrNull() ?: 0.0,
                avgCancelMs = if (cancelTimes.isEmpty()) 0.0 else cancelTimes.average(),
                totalSeconds = (System.nanoTime() - start) / 1_000_000_000.0
            )
        }
}
