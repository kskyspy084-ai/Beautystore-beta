package com.beautystore.app.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** Trạng thái đơn giữ hàng (đồng bộ từ máy chủ) */
object ReservationStatus {
    const val PENDING = "PENDING"
    const val CONFIRMED = "CONFIRMED"
    const val COMPLETED = "COMPLETED"
    const val CANCELLED = "CANCELLED"
    const val EXPIRED = "EXPIRED"

    fun label(s: String) = when (s) {
        PENDING -> "Chờ nhận đơn"
        CONFIRMED -> "Đã nhận, chờ thanh toán"
        COMPLETED -> "Đã thanh toán"
        CANCELLED -> "Đã hủy"
        EXPIRED -> "Quá hạn"
        else -> s
    }
}

object ReservationType {
    const val PICKUP = "PICKUP"
    const val DELIVERY = "DELIVERY"
    fun label(t: String) = if (t == DELIVERY) "Giao hàng" else "Giữ hàng tại shop"
}

/** Đơn giữ hàng / đặt hàng từ app khách (tạo và xử lý trên máy chủ) */
@Entity(tableName = "reservations", indices = [Index("status"), Index("code")])
data class Reservation(
    @PrimaryKey val id: Long = 0,
    val code: String = "",
    val customerId: Long? = null,
    val customerName: String = "",
    val customerPhone: String = "",
    val type: String = ReservationType.PICKUP,
    val address: String = "",
    val note: String = "",
    val status: String = ReservationStatus.PENDING,
    val total: Long = 0,
    val orderId: Long? = null,
    val holdUntil: Long = 0,
    val cancelReason: String = "",
    val userName: String = "",
    val createdAt: Long = 0,
    val confirmedAt: Long? = null,
    val completedAt: Long? = null
) {
    val open: Boolean get() = status == ReservationStatus.PENDING || status == ReservationStatus.CONFIRMED
}

@Entity(tableName = "reservation_items", indices = [Index("reservationId")])
data class ReservationItem(
    @PrimaryKey val id: Long = 0,
    val reservationId: Long = 0,
    val productId: Long = 0,
    val productName: String = "",
    val quantity: Int = 0,
    val unitPrice: Long = 0,
    val dealId: Long? = null
)

@Dao
interface ReservationDao {
    @Query("SELECT * FROM reservations WHERE (:statuses = '' OR instr(:statuses, status) > 0) ORDER BY createdAt DESC LIMIT 300")
    fun observe(statuses: String): Flow<List<Reservation>>

    @Query("SELECT * FROM reservations WHERE id = :id")
    fun observeOne(id: Long): Flow<Reservation?>

    @Query("SELECT * FROM reservation_items WHERE reservationId = :id ORDER BY id")
    fun observeItems(id: Long): Flow<List<ReservationItem>>

    @Query("SELECT COUNT(*) FROM reservations WHERE status IN ('PENDING', 'CONFIRMED')")
    fun observeOpenCount(): Flow<Int>

    @Query("SELECT * FROM reservations WHERE code = :code LIMIT 1")
    suspend fun findByCode(code: String): Reservation?
}
