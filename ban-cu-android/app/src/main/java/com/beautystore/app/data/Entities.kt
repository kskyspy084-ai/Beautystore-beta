package com.beautystore.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.beautystore.app.i18n.tr

// ===================== HẰNG SỐ NGHIỆP VỤ =====================

object Role {
    const val ADMIN = "ADMIN"
    const val STAFF = "STAFF"
    fun label(role: String) = if (role == ADMIN) tr("Quản trị") else tr("Nhân viên")
}

object OrderStatus {
    const val COMPLETED = "COMPLETED"
    const val CANCELLED = "CANCELLED"
}

object PaymentMethod {
    const val CASH = "Tiền mặt"
    const val TRANSFER = "Chuyển khoản"
    const val CARD = "Quẹt thẻ"
    const val EWALLET = "Ví điện tử"
    val all = listOf(CASH, TRANSFER, CARD, EWALLET)
}

/** Đơn vị tính thường dùng cho mỹ phẩm (lưu tiếng Việt, hiển thị qua tr()) */
object ProductUnit {
    val all = listOf("Chai", "Tuýp", "Hộp", "Lọ", "Hũ", "Thỏi", "Cây", "Gói", "Miếng", "Bộ", "Cái")
}

// ===================== ENTITY =====================

@Entity(tableName = "users", indices = [Index(value = ["username"], unique = true)])
data class User(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val username: String,
    val passwordHash: String,
    val fullName: String,
    val role: String = Role.STAFF,
    val active: Boolean = true
)

@Entity(tableName = "categories")
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** Nhóm lớn chứa danh mục này (null = chính nó là nhóm lớn) */
    val parentId: Long? = null,
    val sortOrder: Int = 0,
    /** Biểu tượng của nhóm lớn (emoji) */
    val icon: String = ""
)

@Entity(
    tableName = "products",
    indices = [Index(value = ["sku"], unique = true), Index("categoryId"), Index("barcode")]
)
data class Product(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sku: String,
    val name: String,
    val barcode: String = "",          // Mã vạch trên bao bì
    val imagePath: String = "",        // Ảnh sản phẩm (file trong bộ nhớ ứng dụng)
    val brand: String = "",            // Thương hiệu
    val origin: String = "",           // Xuất xứ
    val categoryId: Long? = null,
    val variant: String = "",          // Dung tích / màu: "50ml", "3g - Màu 06"
    val unit: String = "Chai",         // Đơn vị tính
    val costPrice: Long = 0,           // Giá vốn bình quân
    val salePrice: Long = 0,
    val stock: Int = 0,                // Tổng tồn (gồm cả lô đã hết hạn chưa xuất hủy)
    val minStock: Int = 3,             // Ngưỡng cảnh báo sắp hết hàng
    val trackExpiry: Boolean = true,   // Quản lý theo lô & hạn sử dụng
    val description: String = "",
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    /** Ảnh trên web (link ngoài / kho ảnh Supabase). Ảnh chụp trong máy ([imagePath]) được ưu tiên khi hiển thị */
    @ColumnInfo(defaultValue = "") val imageUrl: String = ""
)

/**
 * Lô hàng: MỖI LẦN NHẬP một sản phẩm tạo ra một lô (kể cả sản phẩm không có HSD).
 * Lô ghi lại nguồn gốc chính xác: nhà cung cấp, phiếu nhập, ngày nhập, giá nhập.
 * Khi bán, hàng được xuất theo lô nên biết chính xác giá vốn và nguồn gốc từng món.
 */
@Entity(
    tableName = "batches",
    indices = [
        Index("productId"), Index("expiryDate"), Index("supplierId"),
        // Chỉ mục "phủ" cho truy vấn tồn còn hạn: chỉ đọc các lô còn hàng (vài nghìn) thay vì toàn bộ lịch sử lô
        Index(value = ["quantity", "productId", "expiryDate"])
    ]
)
data class Batch(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val lotNumber: String = "",
    val expiryDate: Long? = null,      // 00:00 ngày hết hạn; null = sản phẩm không có HSD
    val manufactureDate: Long? = null,
    val quantity: Int,                 // Số lượng còn lại
    val initialQuantity: Int,
    val costPrice: Long,               // Giá nhập của lô
    val receiptId: Long? = null,
    val receiptCode: String = "",      // "" = tồn đầu kỳ / điều chỉnh kiểm kê
    val supplierId: Long? = null,
    val supplierName: String = "",
    val createdAt: Long = System.currentTimeMillis()   // Ngày nhập
)

@Entity(tableName = "suppliers")
data class Supplier(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val note: String = ""
)

@Entity(tableName = "customers", indices = [Index(value = ["phone"], unique = true)])
data class Customer(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String,
    val address: String = "",
    val points: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    /** Ngày sinh: "" | "1995-03-14" | "0000-03-14" (không rõ năm) - xem [Birthday] */
    @ColumnInfo(defaultValue = "") val birthday: String = "",
    /** Giới tính: "" | FEMALE | MALE | OTHER - xem [Gender] */
    @ColumnInfo(defaultValue = "") val gender: String = ""
)

@Entity(tableName = "purchase_receipts", indices = [Index("createdAt"), Index("supplierId")])
data class PurchaseReceipt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val code: String,
    val supplierId: Long?,
    val supplierName: String,
    val userId: Long,
    val userName: String,
    val total: Long,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "purchase_items", indices = [Index("receiptId"), Index("productId")])
data class PurchaseItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val receiptId: Long,
    val productId: Long,
    val productName: String,
    val quantity: Int,
    val unitCost: Long,
    val lotNumber: String = "",
    val expiryDate: Long? = null,
    val manufactureDate: Long? = null
)

@Entity(tableName = "orders", indices = [Index("createdAt"), Index("customerId"), Index("code")])
data class SaleOrder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val code: String,
    val customerId: Long? = null,
    val customerName: String = "Khách lẻ",
    val customerPhone: String = "",
    val userId: Long,
    val userName: String,
    val subtotal: Long,
    val discount: Long,
    val pointsUsed: Int = 0,
    val pointsEarned: Int = 0,
    val total: Long,
    val totalCost: Long,
    val paymentMethod: String,
    val amountPaid: Long,
    val status: String = OrderStatus.COMPLETED,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    /** false: hóa đơn nhập từ Excel ở chế độ "chỉ lưu lịch sử" (không trừ kho) -> hủy đơn không hoàn kho */
    @ColumnInfo(defaultValue = "1") val stockDeducted: Boolean = true,
    /** Số tiền đã trừ bằng điểm (giá trị điểm có thể thay đổi theo cấu hình) */
    @ColumnInfo(defaultValue = "0") val pointDiscount: Long = 0
)

/**
 * Một dòng hàng bán, tách theo từng lô đã xuất.
 * Lãi của dòng = tiền hàng - phần giảm giá được phân bổ - giá vốn của lô.
 */
@Entity(tableName = "order_items", indices = [Index("orderId"), Index("productId"), Index("batchId"), Index("supplierId")])
data class OrderItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderId: Long,
    val productId: Long,
    val productName: String,
    val quantity: Int,
    val unitPrice: Long,
    val unitCost: Long,
    val batchId: Long? = null,
    val lotNumber: String = "",
    val expiryDate: Long? = null,
    val discountShare: Long = 0,       // Phần giảm giá + điểm của đơn phân bổ cho dòng này
    val supplierId: Long? = null,
    val supplierName: String = ""
)

// ===================== KẾT QUẢ TRUY VẤN (POJO) =====================

data class SummaryStats(val orderCount: Int, val revenue: Long, val cost: Long)

data class DailyRevenue(val day: String, val revenue: Long, val profit: Long)

data class TopProduct(val productName: String, val qty: Int, val revenue: Long)

data class PaymentStat(val method: String, val cnt: Int, val amount: Long)

/** Tồn có thể bán (còn hạn) của một sản phẩm + HSD gần nhất (null nếu không có HSD) */
data class SellableStock(val productId: Long, val qty: Int, val nearestExpiry: Long?)

/** Một lần nhập hàng của sản phẩm */
data class PurchaseHistory(
    val itemId: Long,
    val receiptId: Long,
    val receiptCode: String,
    val receivedAt: Long,
    val supplierId: Long?,
    val supplierName: String,
    val quantity: Int,
    val unitCost: Long,
    val lotNumber: String,
    val expiryDate: Long?
)

/** Lợi nhuận theo sản phẩm trong một khoảng thời gian */
data class ProductProfit(
    val productId: Long,
    val productName: String,
    val brand: String,
    val imagePath: String,
    val qty: Int,
    val revenue: Long,
    val discount: Long,
    val cost: Long
)

/** Lợi nhuận theo nhà cung cấp (nguồn hàng của các món đã bán) */
data class SupplierProfit(
    val supplierId: Long?,
    val supplierName: String,
    val productCount: Int,
    val qty: Int,
    val revenue: Long,
    val discount: Long,
    val cost: Long
)

/** Tổng hợp bán hàng */
data class SalesStats(val qty: Int, val revenue: Long, val discount: Long, val cost: Long)

/** Sản phẩm một nhà cung cấp đã cung cấp */
data class SuppliedProduct(
    val productId: Long,
    val productName: String,
    val qty: Int,
    val amount: Long,
    val minCost: Long,
    val maxCost: Long,
    val lastCost: Long,
    val lastDate: Long
)

data class StockValue(val qty: Int, val value: Long)

/** Tổng hợp danh sách đơn hàng (đếm và cộng trong database, không nạp từng đơn vào bộ nhớ) */
data class OrderListSummary(val totalCount: Int, val completedCount: Int, val completedTotal: Long)

/** Số lượng bản ghi chính trong database */
data class DataCounts(val products: Int, val customers: Int, val orders: Int, val orderItems: Int, val batches: Int)

/** Sản phẩm không có HSD có tồn kho lớn hơn tổng các lô (cần tạo lô "tồn đầu kỳ") */
data class StockGap(val productId: Long, val costPrice: Long, val createdAt: Long, val diff: Int)

/** Lô hàng kèm thông tin sản phẩm, dùng cho cảnh báo hạn sử dụng */
data class ExpiringBatch(
    val batchId: Long,
    val productId: Long,
    val productName: String,
    val variant: String,
    val brand: String,
    val lotNumber: String,
    val expiryDate: Long,
    val quantity: Int,
    val costPrice: Long,
    val salePrice: Long
)

// ===================== MODEL DÙNG TRONG NGHIỆP VỤ =====================

/**
 * Dòng giỏ hàng. [dealId] khác null: dòng bán theo giá ưu đãi ([product].salePrice đã là giá ưu đãi).
 * [batchId] khác null: nhân viên đã chọn lô (theo HSD trên hộp khách mua); null = tự động hạn gần nhất.
 */
data class CartLine(val product: Product, val quantity: Int, val dealId: Long? = null, val batchId: Long? = null)

/** Dòng hàng đầu vào khi tạo hóa đơn. unitPrice = null: dùng giá bán hiện tại của sản phẩm */
data class OrderLineInput(val product: Product, val quantity: Int, val unitPrice: Long?, val dealId: Long? = null, val batchId: Long? = null)

data class ReceiptLine(
    val product: Product,
    val quantity: Int,
    val unitCost: Long,
    val lotNumber: String = "",
    val expiryDate: Long? = null,
    val manufactureDate: Long? = null
)

// ----- Công thức lợi nhuận (dùng chung toàn ứng dụng) -----
val ProductProfit.netRevenue: Long get() = revenue - discount
val ProductProfit.profit: Long get() = revenue - discount - cost
val SupplierProfit.netRevenue: Long get() = revenue - discount
val SupplierProfit.profit: Long get() = revenue - discount - cost
val SalesStats.netRevenue: Long get() = revenue - discount
val SalesStats.profit: Long get() = revenue - discount - cost
val OrderItem.lineAmount: Long get() = unitPrice * quantity
val OrderItem.lineProfit: Long get() = unitPrice * quantity - discountShare - unitCost * quantity

/** Tỷ suất lợi nhuận (%) trên doanh thu thuần */
fun marginPercent(profit: Long, netRevenue: Long): Double = if (netRevenue > 0) profit * 100.0 / netRevenue else 0.0

/** Ảnh dùng để hiển thị: ảnh chụp trong máy, không có thì ảnh từ đường dẫn web */
val Product.photo: String get() = imagePath.ifBlank { imageUrl }

val Product.displayName: String
    get() = if (variant.isBlank()) name else "$name ($variant)"

/** Kết quả tra cứu mã quét được */
sealed class ScanResult {
    data class Found(val product: Product) : ScanResult()
    data class NotFound(val code: String) : ScanResult()
}
