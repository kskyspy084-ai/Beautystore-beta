package com.beautystore.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/** Ảnh sản phẩm lưu riêng từng máy - giữ lại khi đồng bộ dữ liệu sản phẩm từ máy chủ */
data class ProductImageRef(val id: Long, val imagePath: String)

/** Ghi dữ liệu nhận từ máy chủ vào bản sao trong máy (ghi đè theo id) */
@Dao
interface SyncDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertUsers(list: List<User>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertCategories(list: List<Category>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertSuppliers(list: List<Supplier>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertCustomers(list: List<Customer>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertProducts(list: List<Product>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertBatches(list: List<Batch>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertReceipts(list: List<PurchaseReceipt>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertReceiptItems(list: List<PurchaseItem>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertOrders(list: List<SaleOrder>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertOrderItems(list: List<OrderItem>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertDeals(list: List<ProductDeal>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertPointTx(list: List<PointTransaction>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertTiers(list: List<LoyaltyTier>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertGifts(list: List<Gift>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertRedemptions(list: List<GiftRedemption>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertPromotions(list: List<Promotion>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertReservations(list: List<Reservation>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertReservationItems(list: List<ReservationItem>)

    @Query("DELETE FROM loyalty_tiers WHERE id IN (:ids)") suspend fun deleteTiers(ids: List<Long>)
    @Query("DELETE FROM gifts WHERE id IN (:ids)") suspend fun deleteGifts(ids: List<Long>)
    @Query("DELETE FROM promotions WHERE id IN (:ids)") suspend fun deletePromotions(ids: List<Long>)

    @Query("DELETE FROM product_deals WHERE id IN (:ids)")
    suspend fun deleteDeals(ids: List<Long>)

    @Query("SELECT id, imagePath FROM products WHERE id IN (:ids) AND imagePath != ''")
    suspend fun localImages(ids: List<Long>): List<ProductImageRef>

    @Query("DELETE FROM categories WHERE id IN (:ids)")
    suspend fun deleteCategories(ids: List<Long>)

    @Query("UPDATE products SET categoryId = NULL WHERE categoryId IN (:ids)")
    suspend fun clearCategoryRefs(ids: List<Long>)

    @Query("DELETE FROM suppliers WHERE id IN (:ids)")
    suspend fun deleteSuppliers(ids: List<Long>)

    // Đọc từng trang các bảng lớn khi đẩy dữ liệu lên máy chủ (tránh tràn bộ nhớ)
    @Query("SELECT * FROM batches WHERE id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pageBatches(afterId: Long, limit: Int): List<Batch>

    @Query("SELECT * FROM purchase_items WHERE id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pagePurchaseItems(afterId: Long, limit: Int): List<PurchaseItem>

    @Query("SELECT * FROM orders WHERE id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pageOrders(afterId: Long, limit: Int): List<SaleOrder>

    @Query("SELECT * FROM order_items WHERE id > :afterId ORDER BY id LIMIT :limit")
    suspend fun pageOrderItems(afterId: Long, limit: Int): List<OrderItem>

    @Query("SELECT COUNT(*) FROM orders") suspend fun countOrders(): Int
    @Query("SELECT COUNT(*) FROM order_items") suspend fun countOrderItems(): Int
    @Query("SELECT COUNT(*) FROM batches") suspend fun countBatches(): Int
    @Query("SELECT COUNT(*) FROM purchase_items") suspend fun countPurchaseItems(): Int
}
