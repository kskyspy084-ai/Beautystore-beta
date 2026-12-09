package com.beautystore.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Loại ưu đãi sản phẩm */
object DealKind {
    const val SALE = "SALE"
    const val DISCOUNT = "DISCOUNT"
    const val CLEARANCE = "CLEARANCE"
    val all = listOf(SALE, DISCOUNT, CLEARANCE)

    /** Nhãn tiếng Việt (hiển thị qua tr()) */
    fun label(kind: String) = when (kind) {
        SALE -> "Khuyến mại"
        DISCOUNT -> "Giảm giá"
        CLEARANCE -> "Thanh lý"
        else -> kind
    }
}

/**
 * Hàng khuyến mại / giảm giá / thanh lý: bán sản phẩm với [dealPrice] trong khoảng [startAt]..[endAt].
 * Giá ưu đãi được áp dụng tự động khi bán (app quản lý + máy chủ) và hiển thị trên app khách.
 */
@Entity(tableName = "product_deals", indices = [Index("productId")])
data class ProductDeal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val kind: String = DealKind.SALE,
    val dealPrice: Long,
    val title: String = "",
    val note: String = "",
    val startAt: Long,
    val endAt: Long,
    val active: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    /** Số suất ưu đãi (null = không giới hạn) */
    val quantityLimit: Int? = null,
    /** Đã bán theo giá ưu đãi / đang được khách giữ (máy chủ cập nhật) */
    @ColumnInfo(defaultValue = "0") val soldQty: Int = 0,
    @ColumnInfo(defaultValue = "0") val reservedQty: Int = 0,
    /** Lúc bán hết suất (để báo quản trị); null = chưa hết / đã thêm suất */
    val soldOutAt: Long? = null
) {
    fun runningAt(time: Long) = active && time in startAt..endAt

    /** Số suất còn lại (null = không giới hạn) */
    val remaining: Int? get() = quantityLimit?.let { (it - soldQty - reservedQty).coerceAtLeast(0) }

    /** Đang chạy và còn suất -> áp giá ưu đãi */
    fun applicableAt(time: Long) = runningAt(time) && (remaining == null || remaining!! > 0)

    /** Đã bán hết suất, đang chờ quản trị quyết định tiếp tục hay dừng */
    val needsDecision: Boolean get() = active && soldOutAt != null
}

/** Ưu đãi kèm thông tin sản phẩm (danh sách quản lý) */
data class DealRow(
    @Embedded val deal: ProductDeal,
    val productName: String,
    val variant: String,
    val brand: String,
    val salePrice: Long
) {
    val percentOff: Int get() = if (salePrice > 0) Math.round((salePrice - deal.dealPrice) * 100.0 / salePrice).toInt() else 0
}

@Dao
interface DealDao {
    @Query(
        "SELECT d.*, p.name AS productName, p.variant AS variant, p.brand AS brand, p.salePrice AS salePrice " +
            "FROM product_deals d INNER JOIN products p ON p.id = d.productId ORDER BY d.endAt DESC, d.id DESC"
    )
    fun observeRows(): Flow<List<DealRow>>

    /** Ưu đãi hết suất đang chờ quản trị quyết định */
    @Query(
        "SELECT d.*, p.name AS productName, p.variant AS variant, p.brand AS brand, p.salePrice AS salePrice " +
            "FROM product_deals d INNER JOIN products p ON p.id = d.productId WHERE d.active = 1 AND d.soldOutAt IS NOT NULL ORDER BY d.soldOutAt DESC"
    )
    fun observeSoldOut(): Flow<List<DealRow>>

    @Query("SELECT * FROM product_deals WHERE id = :id")
    suspend fun get(id: Long): ProductDeal?

    /** Ưu đãi đang bật (lọc theo thời gian ở nơi dùng) */
    @Query("SELECT * FROM product_deals WHERE active = 1")
    fun observeActive(): Flow<List<ProductDeal>>

    /** Ưu đãi đang chạy của sản phẩm tại thời điểm [at] (nhiều ưu đãi cùng lúc: lấy giá thấp nhất) */
    @Query(
        "SELECT * FROM product_deals WHERE productId = :productId AND active = 1 AND startAt <= :at AND endAt >= :at " +
            "AND (quantityLimit IS NULL OR quantityLimit - soldQty - reservedQty > 0) ORDER BY dealPrice LIMIT 1"
    )
    suspend fun activeFor(productId: Long, at: Long): ProductDeal?

    @Query("SELECT * FROM product_deals")
    suspend fun getAll(): List<ProductDeal>

    /** Ưu đãi của một sản phẩm (mới nhất trước) */
    @Query("SELECT * FROM product_deals WHERE productId = :productId ORDER BY endAt DESC, id DESC")
    fun observeForProduct(productId: Long): Flow<List<ProductDeal>>

    @Insert suspend fun insert(d: ProductDeal): Long
    @Update suspend fun update(d: ProductDeal)
    @Delete suspend fun delete(d: ProductDeal)
}
