package com.beautystore.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import kotlin.math.floor

// ===================== CẤU HÌNH =====================

/** Cấu hình tích điểm (lưu trong cài đặt, dùng chung cho cả cửa hàng) */
data class LoyaltyConfig(
    val enabled: Boolean = true,
    /** Chi tiêu bao nhiêu đồng (sau giảm giá) được 1 điểm */
    val earnStep: Long = StoreRepository.POINT_EARN_STEP,
    /** Giá trị 1 điểm khi dùng để thanh toán */
    val pointValue: Long = StoreRepository.POINT_VALUE,
    /** Số điểm tối thiểu mỗi lần dùng (0 = không giới hạn) */
    val minRedeemPoints: Int = 0,
    /** Tối đa bao nhiêu % tiền hóa đơn (sau giảm giá) được trả bằng điểm */
    val maxRedeemPercent: Int = 100,
    /** Hạng tính theo chi tiêu trong bao nhiêu tháng gần nhất (0 = toàn thời gian) */
    val tierMonths: Int = 0
)

/** Loại giao dịch điểm */
object PointTxType {
    const val EARN = "EARN"
    const val REDEEM_ORDER = "REDEEM_ORDER"
    const val REDEEM_GIFT = "REDEEM_GIFT"
    const val REVERSE = "REVERSE"
    const val GIFT_REFUND = "GIFT_REFUND"
    const val ADJUST = "ADJUST"
    const val OPENING = "OPENING"
    val all = listOf(EARN, REDEEM_ORDER, REDEEM_GIFT, REVERSE, GIFT_REFUND, ADJUST, OPENING)

    /** Nhãn tiếng Việt (hiển thị qua tr()) */
    fun label(type: String) = when (type) {
        EARN -> "Tích điểm"
        REDEEM_ORDER -> "Dùng điểm khi mua"
        REDEEM_GIFT -> "Đổi quà"
        REVERSE -> "Hoàn do hủy đơn"
        GIFT_REFUND -> "Hoàn do hủy đổi quà"
        ADJUST -> "Điều chỉnh"
        OPENING -> "Số dư đầu kỳ"
        else -> type
    }
}

object RedemptionStatus {
    /** Khách đổi trên app khách, chờ nhận quà tại shop */
    const val PENDING = "PENDING"
    const val DONE = "DONE"
    const val CANCELLED = "CANCELLED"
    /** Quá hạn nhận (máy chủ tự hoàn điểm) */
    const val EXPIRED = "EXPIRED"
}

// ===================== ENTITY =====================

/** Nhật ký điểm: mỗi lần cộng / trừ điểm một dòng, kèm số dư sau giao dịch */
@Entity(tableName = "point_transactions", indices = [Index("customerId"), Index("createdAt"), Index("type")])
data class PointTransaction(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val customerId: Long,
    val customerName: String,
    val type: String,
    val points: Int,
    val balanceAfter: Int,
    val orderId: Long? = null,
    val redemptionId: Long? = null,
    val note: String = "",
    val userName: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

/** Hạng thành viên: đạt mức chi tiêu [minSpend] thì được nhân điểm [multiplier] */
@Entity(tableName = "loyalty_tiers")
data class LoyaltyTier(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val minSpend: Long,
    val multiplier: Double = 1.0,
    /** Màu nhãn hạng dạng #RRGGBB */
    val color: String = "#6B7280"
) {
    companion object {
        fun defaults() = listOf(
            LoyaltyTier(name = "Thường", minSpend = 0, multiplier = 1.0, color = "#6B7280"),
            LoyaltyTier(name = "Bạc", minSpend = 3_000_000, multiplier = 1.2, color = "#94A3B8"),
            LoyaltyTier(name = "Vàng", minSpend = 8_000_000, multiplier = 1.5, color = "#D4A017"),
            LoyaltyTier(name = "Kim cương", minSpend = 20_000_000, multiplier = 2.0, color = "#2B7BE4")
        )
    }
}

/** Quà tặng đổi bằng điểm */
@Entity(tableName = "gifts")
data class Gift(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val pointsCost: Int,
    val stock: Int = 0,
    /** true: không giới hạn số lượng */
    val unlimited: Boolean = false,
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

/** Phiếu đổi quà */
@Entity(tableName = "gift_redemptions", indices = [Index("customerId"), Index("createdAt")])
data class GiftRedemption(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val giftId: Long,
    val giftName: String,
    val customerId: Long,
    val customerName: String,
    val customerPhone: String,
    val quantity: Int,
    val points: Int,
    val status: String = RedemptionStatus.DONE,
    val userName: String = "",
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    /** Mã phiếu (QT-xxxx-xx), hạn nhận, lúc nhận - có khi đổi qua máy chủ / app khách */
    val code: String? = null,
    val expiresAt: Long? = null,
    val receivedAt: Long? = null
)

/** Khuyến mại điểm: nhân điểm và / hoặc thưởng điểm cố định cho đơn đạt [minOrder] trong thời gian chạy */
@Entity(tableName = "promotions")
data class Promotion(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val multiplier: Double = 1.0,
    val bonusPoints: Int = 0,
    val minOrder: Long = 0,
    val startAt: Long,
    val endAt: Long,
    val active: Boolean = true,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    fun runningAt(time: Long) = active && time in startAt..endAt
}

// ===================== KẾT QUẢ TÍNH TOÁN =====================

/** Chi tiêu tính hạng của một khách */
data class CustomerSpend(val customerId: Long, val name: String, val phone: String, val points: Int, val spend: Long)

/** Hạng hiện tại + hạng kế tiếp của khách */
data class CustomerStanding(val spend: Long, val tier: LoyaltyTier?, val next: LoyaltyTier?) {
    val toNext: Long get() = next?.let { (it.minSpend - spend).coerceAtLeast(0) } ?: 0
    val multiplier: Double get() = tier?.multiplier ?: 1.0
}

/** Số điểm được cộng cho một hóa đơn và lý do */
data class EarnResult(
    val points: Int,
    val tier: LoyaltyTier?,
    val promoMultiplier: Double,
    val bonus: Int,
    val promotions: List<String>
)

/** Quy tắc tích điểm (thuần tính toán, không truy cập database) */
object LoyaltyRules {
    /** Hạng ứng với mức chi tiêu: hạng có mức cao nhất mà khách đã đạt */
    fun standing(spend: Long, tiers: List<LoyaltyTier>): CustomerStanding {
        val sorted = tiers.sortedBy { it.minSpend }
        val tier = sorted.lastOrNull { spend >= it.minSpend } ?: sorted.firstOrNull()
        val next = sorted.firstOrNull { it.minSpend > spend }
        return CustomerStanding(spend, tier, next)
    }

    /**
     * Điểm = (tiền hóa đơn × hệ số hạng × hệ số khuyến mại cao nhất) / mức chi tiêu mỗi điểm, làm tròn xuống
     * + tổng điểm thưởng của các khuyến mại áp dụng.
     */
    fun earn(total: Long, cfg: LoyaltyConfig, standing: CustomerStanding?, promotions: List<Promotion>): EarnResult {
        if (!cfg.enabled || total <= 0 || cfg.earnStep <= 0) return EarnResult(0, standing?.tier, 1.0, 0, emptyList())
        val applied = promotions.filter { total >= it.minOrder }
        val promoMult = applied.maxOfOrNull { it.multiplier }?.coerceAtLeast(1.0) ?: 1.0
        val bonus = applied.sumOf { it.bonusPoints }
        val tierMult = standing?.multiplier ?: 1.0
        val base = floor(total.toDouble() * tierMult * promoMult / cfg.earnStep).toInt()
        return EarnResult(base + bonus, standing?.tier, promoMult, bonus, applied.map { it.name })
    }
}

/** Tiền đã trừ bằng điểm của hóa đơn (hóa đơn cũ chưa ghi số tiền: tính theo 1 điểm = 1.000đ) */
val SaleOrder.pointMoney: Long
    get() = if (pointDiscount > 0) pointDiscount else pointsUsed * StoreRepository.POINT_VALUE

// ===================== DAO =====================

@Dao
interface LoyaltyDao {
    // ----- Hạng -----
    @Query("SELECT * FROM loyalty_tiers ORDER BY minSpend")
    fun observeTiers(): Flow<List<LoyaltyTier>>

    @Query("SELECT * FROM loyalty_tiers ORDER BY minSpend")
    suspend fun getTiers(): List<LoyaltyTier>

    @Query("SELECT COUNT(*) FROM loyalty_tiers")
    suspend fun countTiers(): Int

    @Insert suspend fun insertTier(t: LoyaltyTier): Long
    @Insert suspend fun insertTiers(list: List<LoyaltyTier>)
    @Update suspend fun updateTier(t: LoyaltyTier)
    @Delete suspend fun deleteTier(t: LoyaltyTier)

    // ----- Quà tặng -----
    @Query("SELECT * FROM gifts ORDER BY active DESC, pointsCost")
    fun observeGifts(): Flow<List<Gift>>

    @Query("SELECT * FROM gifts WHERE id = :id")
    suspend fun getGift(id: Long): Gift?

    @Insert suspend fun insertGift(g: Gift): Long
    @Update suspend fun updateGift(g: Gift)

    @Query("SELECT * FROM gift_redemptions ORDER BY createdAt DESC LIMIT :limit")
    fun observeRedemptions(limit: Int): Flow<List<GiftRedemption>>

    @Query("SELECT * FROM gift_redemptions WHERE id = :id")
    suspend fun getRedemption(id: Long): GiftRedemption?

    @Insert suspend fun insertRedemption(r: GiftRedemption): Long
    @Update suspend fun updateRedemption(r: GiftRedemption)

    // ----- Khuyến mại -----
    @Query("SELECT * FROM promotions ORDER BY endAt DESC")
    fun observePromotions(): Flow<List<Promotion>>

    @Query("SELECT * FROM promotions WHERE active = 1 AND startAt <= :time AND endAt >= :time")
    suspend fun runningAt(time: Long): List<Promotion>

    @Query("SELECT COUNT(*) FROM promotions WHERE active = 1 AND startAt <= :time AND endAt >= :time")
    suspend fun countRunning(time: Long): Int

    @Insert suspend fun insertPromotion(p: Promotion): Long
    @Update suspend fun updatePromotion(p: Promotion)
    @Delete suspend fun deletePromotion(p: Promotion)

    // ----- Nhật ký điểm -----
    @Insert suspend fun insertTx(t: PointTransaction): Long

    @Query(
        "SELECT * FROM point_transactions WHERE (:type = '' OR type = :type) " +
            "AND (:q = '' OR customerName LIKE '%' || :q || '%' OR note LIKE '%' || :q || '%') " +
            "ORDER BY createdAt DESC, id DESC LIMIT :limit"
    )
    fun observeTx(type: String, q: String, limit: Int): Flow<List<PointTransaction>>

    @Query("SELECT * FROM point_transactions WHERE customerId = :customerId ORDER BY createdAt DESC, id DESC LIMIT :limit")
    fun observeCustomerTx(customerId: Long, limit: Int): Flow<List<PointTransaction>>

    // ----- Đọc toàn bộ (đẩy dữ liệu lên máy chủ) -----
    @Query("SELECT * FROM gifts") suspend fun getGifts(): List<Gift>
    @Query("SELECT * FROM promotions") suspend fun getPromotions(): List<Promotion>
    @Query("SELECT * FROM gift_redemptions") suspend fun getRedemptions(): List<GiftRedemption>
    @Query("SELECT * FROM point_transactions") suspend fun getAllTx(): List<PointTransaction>

    // ----- Thống kê -----
    @Query("SELECT COALESCE(SUM(points), 0) FROM customers")
    suspend fun circulatingPoints(): Long

    @Query("SELECT COUNT(*) FROM customers WHERE points > 0")
    suspend fun customersWithPoints(): Int

    @Query("SELECT COALESCE(SUM(points), 0) FROM point_transactions WHERE type = 'EARN' AND createdAt >= :since")
    suspend fun earnedSince(since: Long): Long

    @Query("SELECT COALESCE(-SUM(points), 0) FROM point_transactions WHERE type IN ('REDEEM_ORDER', 'REDEEM_GIFT') AND createdAt >= :since")
    suspend fun usedSince(since: Long): Long

    /** Chi tiêu (hóa đơn hoàn thành) của một khách trong khoảng thời gian */
    @Query(
        "SELECT COALESCE(SUM(total), 0) FROM orders WHERE status = 'COMPLETED' AND customerId = :customerId " +
            "AND createdAt >= :since AND createdAt < :until"
    )
    suspend fun customerSpend(customerId: Long, since: Long, until: Long): Long

    /** Chi tiêu tính hạng của tất cả khách (một truy vấn) */
    @Query(
        "SELECT c.id AS customerId, c.name AS name, c.phone AS phone, c.points AS points, COALESCE(s.spend, 0) AS spend " +
            "FROM customers c LEFT JOIN (SELECT customerId, SUM(total) AS spend FROM orders " +
            "WHERE status = 'COMPLETED' AND customerId IS NOT NULL AND createdAt >= :since GROUP BY customerId) s " +
            "ON s.customerId = c.id"
    )
    suspend fun customerSpends(since: Long): List<CustomerSpend>
}
