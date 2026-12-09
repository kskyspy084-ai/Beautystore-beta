package com.beautystore.customer.data

/** Sản phẩm trong danh mục công khai (bảng xem v_catalog - không có giá vốn, nhà cung cấp, số lô) */
data class CatalogItem(
    val id: Long = 0,
    val sku: String? = null,
    val name: String? = null,
    val brand: String? = null,
    val origin: String? = null,
    val categoryId: Long? = null,
    val categoryName: String? = null,
    /** Nhóm lớn chứa danh mục của sản phẩm (cây danh mục) */
    val categoryParentId: Long? = null,
    val categoryGroup: String? = null,
    val variant: String? = null,
    val unit: String? = null,
    val salePrice: Long = 0,
    val description: String? = null,
    val imageUrl: String? = null,
    val inStock: Boolean = false,
    val stockHint: Int = 0,
    val nearestExpiry: Long? = null,
    val createdAt: Long = 0,
    // Ưu đãi đang chạy (nếu có)
    val dealPrice: Long? = null,
    val dealKind: String? = null,
    val dealTitle: String? = null,
    val dealEndAt: Long? = null,
    val dealId: Long? = null,
    /** Số suất ưu đãi còn lại (null = không giới hạn) */
    val dealRemaining: Int? = null
) {
    val title: String get() = name.orEmpty() + if (variant.isNullOrBlank()) "" else " ($variant)"
    val onDeal: Boolean get() = dealPrice != null && dealPrice in 1 until salePrice
    /** Giá khách trả: giá ưu đãi nếu đang có, không thì giá bán */
    val price: Long get() = if (onDeal) dealPrice ?: salePrice else salePrice
    val percentOff: Int get() = if (onDeal && salePrice > 0) Math.round((salePrice - price) * 100.0 / salePrice).toInt() else 0
}

/** Nhãn loại ưu đãi */
fun dealKindLabel(kind: String?) = when (kind) {
    "SALE" -> "Khuyến mại"
    "DISCOUNT" -> "Giảm giá"
    "CLEARANCE" -> "Thanh lý"
    else -> "Ưu đãi"
}

/** Hàng khuyến mại / giảm giá / thanh lý đang chạy (bảng xem v_deals) */
data class DealItem(
    val id: Long = 0,
    val productId: Long = 0,
    val kind: String? = null,
    val dealPrice: Long = 0,
    val title: String? = null,
    val note: String? = null,
    val startAt: Long = 0,
    val endAt: Long = 0,
    val name: String? = null,
    val brand: String? = null,
    val variant: String? = null,
    val unit: String? = null,
    val categoryName: String? = null,
    val salePrice: Long = 0,
    val inStock: Boolean = false,
    val stockHint: Int = 0,
    val nearestExpiry: Long? = null,
    val percentOff: Int = 0,
    val quantityLimit: Int? = null,
    /** Số suất còn lại (null = không giới hạn) */
    val remaining: Int? = null,
    val imageUrl: String? = null
) {
    val productTitle: String get() = name.orEmpty() + if (variant.isNullOrBlank()) "" else " ($variant)"
}

data class CategoryItem(val id: Long = 0, val name: String? = null, val parentId: Long? = null, val sortOrder: Int = 0, val icon: String? = null)

/** Cây danh mục: nhóm lớn -> danh mục con; sản phẩm chưa có danh mục thuộc nhóm "Sản phẩm khác" */
class CategoryTree(all: List<CategoryItem>) {
    private val sorter = compareBy<CategoryItem>({ it.sortOrder }, { it.name.orEmpty().lowercase() })
    val groups: List<CategoryItem> = all.filter { it.parentId == null }.sortedWith(sorter)
    val children: Map<Long, List<CategoryItem>> = all.filter { it.parentId != null }.groupBy { it.parentId!! }.mapValues { it.value.sortedWith(sorter) }
    /** Mã danh mục cần lọc khi chọn nhóm / danh mục con */
    fun ids(group: Long, child: Long?): List<Long> = child?.let { listOf(it) } ?: (listOf(group) + children[group].orEmpty().map { it.id })
    fun isOther(group: Long?): Boolean = group != null && groups.firstOrNull { it.id == group }?.name == "Sản phẩm khác"
}

data class PromotionItem(
    val id: Long = 0,
    val name: String? = null,
    val multiplier: Double = 1.0,
    val bonusPoints: Int = 0,
    val minOrder: Long = 0,
    val startAt: Long = 0,
    val endAt: Long = 0,
    val note: String? = null
)

data class GiftItem(
    val id: Long = 0,
    val name: String? = null,
    val description: String? = null,
    val pointsCost: Int = 0,
    val unlimited: Boolean = false,
    val stock: Int? = null
) {
    val available: Boolean get() = unlimited || (stock ?: 0) > 0
}

data class PostItem(
    val id: Long = 0,
    val kind: String? = null,
    val title: String? = null,
    val body: String? = null,
    val imageUrl: String? = null,
    val link: String? = null,
    val createdAt: Long = 0,
    /** Bài shop gửi riêng cho khách này */
    val personal: Boolean = false
)

data class TierItem(val name: String? = null, val minSpend: Long = 0, val multiplier: Double = 1.0, val color: String? = null)

/** Hồ sơ khách (hàm my_account) */
data class Account(
    val phone: String? = null,
    val fullName: String? = null,
    val linked: Boolean = false,
    val customer: AccountCustomer? = null,
    val spend: Long = 0,
    val tier: AccountTier? = null,
    val nextTier: AccountTier? = null,
    val toNext: Long = 0,
    val loyaltyEnabled: Boolean = true,
    val pointValue: Long = 1000,
    val earnStep: Long = 100000,
    /** "" | "1995-03-14" | "0000-03-14" (không rõ năm) */
    val birthday: String? = null,
    /** "" | FEMALE | MALE | OTHER */
    val gender: String? = null
) {
    val points: Int get() = customer?.points ?: 0
    val displayName: String get() = customer?.name ?: fullName.orEmpty()
}

data class AccountCustomer(val id: Long = 0, val name: String? = null, val phone: String? = null, val points: Int = 0, val since: Long = 0)

data class AccountTier(val name: String? = null, val multiplier: Double = 1.0, val color: String? = null, val minSpend: Long = 0)

/** Mã xác minh tại shop (hàm my_link_code) */
data class LinkCode(val code: String? = null, val qr: String? = null, val expiresAt: Long = 0)

data class PointTx(
    val id: Long = 0,
    val type: String? = null,
    val points: Int = 0,
    val balanceAfter: Int = 0,
    val note: String? = null,
    val createdAt: Long = 0
) {
    val label: String
        get() = when (type) {
            "EARN" -> "Tích điểm"
            "REDEEM_ORDER" -> "Dùng điểm khi mua"
            "REDEEM_GIFT" -> "Đổi quà"
            "REVERSE" -> "Điều chỉnh do hủy đơn"
            "GIFT_REFUND" -> "Hoàn điểm đổi quà"
            "ADJUST" -> "Điều chỉnh"
            "OPENING" -> "Số dư đầu kỳ"
            else -> type.orEmpty()
        }
}

data class OrderSummary(
    val id: Long = 0,
    val code: String? = null,
    val createdAt: Long = 0,
    val total: Long = 0,
    val pointsUsed: Int = 0,
    val pointsEarned: Int = 0,
    val status: String? = null,
    val paymentMethod: String? = null
)

data class OrderLine(val productName: String? = null, val quantity: Int = 0, val unitPrice: Long = 0)

/** Phiếu đổi quà. status: PENDING (chờ nhận) | DONE (đã nhận) | CANCELLED | EXPIRED */
data class Redemption(
    val id: Long = 0,
    val giftName: String? = null,
    val quantity: Int = 0,
    val points: Int = 0,
    val status: String? = null,
    val code: String? = null,
    val createdAt: Long = 0,
    val expiresAt: Long? = null,
    val receivedAt: Long? = null
) {
    val statusLabel: String
        get() = when (status) {
            "PENDING" -> "Chờ nhận tại shop"
            "DONE" -> "Đã nhận"
            "CANCELLED" -> "Đã hủy"
            "EXPIRED" -> "Quá hạn"
            else -> status.orEmpty()
        }
}

/** Thông tin cửa hàng (bảng xem v_store) */
data class StoreInfo(val name: String = "", val address: String = "", val phone: String = "", val footer: String = "")

/** Một dòng trong giỏ giữ hàng (chỉ trong máy, chưa gửi) */
data class HoldItem(
    val productId: Long,
    val name: String,
    val price: Long,
    val originalPrice: Long,
    val dealId: Long?,
    val quantity: Int,
    /** Tối đa có thể giữ (tồn kho / số suất ưu đãi) */
    val max: Int,
    val imageUrl: String? = null
)

/** Đơn giữ hàng / đặt hàng của khách (hàm my_reservations) */
data class MyReservation(
    val id: Long = 0,
    val code: String? = null,
    val type: String? = null,
    val address: String? = null,
    val note: String? = null,
    val status: String? = null,
    val total: Long = 0,
    val holdUntil: Long = 0,
    val cancelReason: String? = null,
    val createdAt: Long = 0,
    val confirmedAt: Long? = null,
    val completedAt: Long? = null,
    val items: List<MyReservationItem>? = null
) {
    val open: Boolean get() = status == "PENDING" || status == "CONFIRMED"
    val typeLabel: String get() = if (type == "DELIVERY") "Giao hàng" else "Giữ hàng tại shop"
    val statusLabel: String
        get() = when (status) {
            "PENDING" -> "Chờ shop xác nhận"
            "CONFIRMED" -> if (type == "DELIVERY") "Shop đã nhận, chuẩn bị giao" else "Shop đã giữ hàng, mời bạn đến lấy"
            "COMPLETED" -> "Đã thanh toán"
            "CANCELLED" -> "Đã hủy"
            "EXPIRED" -> "Quá hạn giữ hàng"
            else -> status.orEmpty()
        }
}

data class MyReservationItem(val productName: String? = null, val quantity: Int = 0, val unitPrice: Long = 0, val dealId: Long? = null)

/** Ngày sinh: lưu "1995-03-14" / "0000-03-14" (không rõ năm); nhập / hiện "14/03/1995" hoặc "14/03" */
object Birthday {
    /**
     * Ô nhập ngày sinh: chỉ cần gõ số, tự chèn "/" -> "02" → "02/", "0213" → "02/13/", "02131984" → "02/13/1984".
     * Xóa lùi không bị chèn lại "/"; gõ "2/" tự thành "02/".
     */
    fun mask(value: String, prev: String = ""): String {
        val parts = value.split('/').toMutableList()
        for (i in 0 until minOf(2, parts.size - 1)) { val d = parts[i].filter { it.isDigit() }; if (d.length == 1) parts[i] = "0$d" }
        val d = parts.joinToString("").filter { it.isDigit() }.take(8)
        val adding = value.length > prev.length
        val sb = StringBuilder(d.take(2))
        if (d.length > 2 || (adding && d.length == 2)) sb.append('/').append(d.drop(2).take(2))
        if (d.length > 4 || (adding && d.length == 4)) sb.append('/').append(d.drop(4))
        return sb.toString()
    }

    fun parse(input: String): String? {
        val s = input.trim()
        if (s.isEmpty()) return ""
        val p = s.split('/', '-', '.', ' ').filter { it.isNotBlank() }
        if (p.size !in 2..3 || p.any { x -> x.any { !it.isDigit() } }) return null
        val d = p[0].toInt(); val m = p[1].toInt()
        var y = if (p.size == 3) p[2].toInt() else 0
        val now = java.time.LocalDate.now().year
        if (p.size == 3 && p[2].length <= 2) y += if (y > now % 100) 1900 else 2000
        if (m !in 1..12 || d !in 1..31 || (y != 0 && (y < 1900 || y > now))) return null
        try { java.time.LocalDate.of(if (y == 0) 2000 else y, m, d) } catch (e: Exception) { return null }
        return "%04d-%02d-%02d".format(y, m, d)
    }

    fun format(b: String?): String {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").matchEntire(b ?: "") ?: return ""
        val (y, mo, d) = m.destructured
        return if (y == "0000") "$d/$mo" else "$d/$mo/$y"
    }

    fun isToday(b: String?): Boolean {
        val m = Regex("""^\d{4}-(\d{2})-(\d{2})$""").matchEntire(b ?: "") ?: return false
        val t = java.time.LocalDate.now()
        return m.groupValues[1].toInt() == t.monthValue && m.groupValues[2].toInt() == t.dayOfMonth
    }
}

val GENDERS = listOf("FEMALE" to "Nữ", "MALE" to "Nam", "OTHER" to "Khác")
fun genderLabel(g: String?) = GENDERS.firstOrNull { it.first == g }?.second ?: ""
