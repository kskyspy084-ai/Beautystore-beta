package com.beautystore.app.data

/**
 * Các thao tác GHI khi dùng máy chủ. StoreRepository chuyển lời gọi sang đây (nếu đã bật chế độ máy chủ),
 * máy chủ thực hiện nghiệp vụ rồi dữ liệu được đồng bộ về bản sao trong máy.
 */
interface RemoteGateway {
    suspend fun checkout(
        lines: List<OrderLineInput>, customerId: Long?, discount: Long, pointsUsed: Int, paymentMethod: String,
        amountPaid: Long, note: String, code: String?, createdAt: Long?, deductStock: Boolean, awardPoints: Boolean
    ): Long
    suspend fun cancelOrder(orderId: Long, reason: String)
    suspend fun receiveGoods(supplierId: Long?, lines: List<ReceiptLine>, note: String): Long
    suspend fun adjustBatch(batchId: Long, actual: Int)
    suspend fun adjustStock(productId: Long, actual: Int)
    suspend fun saveProduct(p: Product): Long
    suspend fun saveCustomer(c: Customer): Long
    suspend fun saveSupplier(s: Supplier): Long
    suspend fun deleteSupplier(id: Long)
    suspend fun saveCategory(c: Category): Long
    suspend fun deleteCategory(id: Long)
    suspend fun changePassword(newPassword: String)
    suspend fun saveDeal(d: ProductDeal): Long
    // Tích điểm (chế độ máy chủ)
    suspend fun redeemGift(customerId: Long, giftId: Long, quantity: Int, note: String): Long
    suspend fun cancelRedemption(id: Long)
    suspend fun adjustPoints(customerId: Long, delta: Int, reason: String)
    suspend fun saveTier(t: LoyaltyTier): Long
    suspend fun deleteTier(id: Long)
    suspend fun saveGift(g: Gift): Long
    suspend fun savePromotion(p: Promotion): Long
    suspend fun deletePromotion(id: Long)
    // Đơn giữ hàng từ app khách
    suspend fun acceptReservation(id: Long)
    suspend fun completeReservation(id: Long, paymentMethod: String): Long
    suspend fun cancelReservation(id: Long, reason: String)
    suspend fun expireReservations()
    suspend fun deleteDeal(id: Long)
}
