package com.beautystore.app.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Query("SELECT * FROM users ORDER BY role, fullName")
    fun observeAll(): Flow<List<User>>

    @Query("SELECT * FROM users WHERE username = :username LIMIT 1")
    suspend fun findByUsername(username: String): User?

    @Query("SELECT COUNT(*) FROM users")
    suspend fun count(): Int

    @Insert
    suspend fun insert(user: User): Long

    @Update
    suspend fun update(user: User)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<Category>>

    /** Xóa nhóm lớn: danh mục con thành nhóm lớn riêng (giống máy chủ) */
    @Query("UPDATE categories SET parentId = NULL WHERE parentId = :id")
    suspend fun detachChildren(id: Long)

    @Query("SELECT * FROM categories")
    suspend fun getAll(): List<Category>

    @Insert
    suspend fun insert(category: Category): Long

    @Update
    suspend fun update(category: Category)

    @Delete
    suspend fun delete(category: Category)
}

@Dao
interface ProductDao {
    @Query("SELECT * FROM products ORDER BY name")
    fun observeAll(): Flow<List<Product>>

    @Query("SELECT * FROM products WHERE active = 1 ORDER BY name")
    fun observeActive(): Flow<List<Product>>

    @Query("SELECT * FROM products WHERE active = 1 ORDER BY name")
    suspend fun getAllActive(): List<Product>

    @Query("SELECT * FROM products WHERE id = :id")
    fun observe(id: Long): Flow<Product?>

    @Query("SELECT * FROM products WHERE id = :id")
    suspend fun get(id: Long): Product?

    @Query("SELECT * FROM products WHERE active = 1 AND stock <= minStock ORDER BY stock, name LIMIT :limit")
    fun observeLowStock(limit: Int): Flow<List<Product>>

    @Query("SELECT COUNT(*) FROM products WHERE active = 1 AND stock <= minStock")
    fun observeLowStockCount(): Flow<Int>

    @Query(
        "SELECT COALESCE(SUM(b.quantity * b.costPrice), 0) FROM " +
            "(SELECT productId, quantity, costPrice FROM batches WHERE quantity > 0 LIMIT -1) b " +
            "INNER JOIN products p ON p.id = b.productId WHERE p.active = 1"
    )
    fun observeInventoryValue(): Flow<Long>

    @Query("SELECT * FROM products")
    suspend fun getAll(): List<Product>

    /** Một truy vấn duy nhất tìm sản phẩm không có HSD bị thiếu lô (thay vì truy vấn từng sản phẩm) */
    @Query(
        "SELECT p.id AS productId, p.costPrice AS costPrice, p.createdAt AS createdAt, " +
            "p.stock - (SELECT COALESCE(SUM(b.quantity), 0) FROM batches b WHERE b.productId = p.id) AS diff " +
            "FROM products p WHERE p.trackExpiry = 0 " +
            "AND p.stock > (SELECT COALESCE(SUM(b.quantity), 0) FROM batches b WHERE b.productId = p.id)"
    )
    suspend fun findStockGaps(): List<StockGap>

    @Query("SELECT COUNT(*) FROM products WHERE sku = :sku AND id != :excludeId")
    suspend fun countSku(sku: String, excludeId: Long): Int

    @Query("SELECT COUNT(*) FROM products WHERE barcode = :barcode AND barcode != '' AND id != :excludeId")
    suspend fun countBarcode(barcode: String, excludeId: Long): Int

    @Query("SELECT * FROM products WHERE barcode = :code AND barcode != '' LIMIT 1")
    suspend fun findByBarcode(code: String): Product?

    @Query("SELECT * FROM products WHERE sku = :sku COLLATE NOCASE LIMIT 1")
    suspend fun findBySku(sku: String): Product?

    @Insert
    suspend fun insert(product: Product): Long

    @Update
    suspend fun update(product: Product)

    @Query("UPDATE products SET stock = stock + :delta WHERE id = :id")
    suspend fun adjustStock(id: Long, delta: Int)

    @Query("UPDATE products SET categoryId = NULL WHERE categoryId = :categoryId")
    suspend fun clearCategory(categoryId: Long)
}

@Dao
interface BatchDao {
    @Query(
        "SELECT * FROM batches WHERE productId = :productId ORDER BY CASE WHEN quantity > 0 THEN 0 ELSE 1 END, " +
            "CASE WHEN expiryDate IS NULL THEN 1 ELSE 0 END, expiryDate, createdAt"
    )
    fun observeByProduct(productId: Long): Flow<List<Batch>>

    /**
     * Lô có thể bán: còn hàng, còn hạn (hoặc không có HSD).
     * Thứ tự xuất: HSD gần nhất trước (FEFO), không có HSD thì nhập trước xuất trước (FIFO).
     */
    @Query(
        "SELECT * FROM batches WHERE productId = :productId AND quantity > 0 AND (expiryDate IS NULL OR expiryDate >= :today) " +
            "ORDER BY CASE WHEN expiryDate IS NULL THEN 1 ELSE 0 END, expiryDate, createdAt, id"
    )
    suspend fun sellable(productId: Long, today: Long): List<Batch>

    /** Tất cả lô còn hàng (kể cả hết hạn), dùng khi kiểm kê */
    @Query(
        "SELECT * FROM batches WHERE productId = :productId AND quantity > 0 " +
            "ORDER BY CASE WHEN expiryDate IS NULL THEN 1 ELSE 0 END, expiryDate, createdAt, id"
    )
    suspend fun inStock(productId: Long): List<Batch>

    @Query("SELECT * FROM batches WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<Batch>

    @Query("SELECT COALESCE(SUM(quantity), 0) FROM batches WHERE productId = :productId")
    suspend fun totalQty(productId: Long): Int

    @Query("SELECT COALESCE(SUM(quantity), 0) AS qty, COALESCE(SUM(quantity * costPrice), 0) AS value FROM batches WHERE supplierId = :supplierId AND quantity > 0")
    fun observeSupplierStock(supplierId: Long): Flow<StockValue>

    @Query("SELECT * FROM batches WHERE id = :id")
    suspend fun get(id: Long): Batch?

    @Insert
    suspend fun insert(batch: Batch): Long

    @Update
    suspend fun update(batch: Batch)

    @Query("UPDATE batches SET quantity = quantity + :delta WHERE id = :id")
    suspend fun adjust(id: Long, delta: Int)

    /**
     * Truy vấn con có LIMIT -1 để SQLite lọc lô còn hàng qua chỉ mục (quantity, productId, expiryDate)
     * trước rồi mới gộp nhóm. Đo trên 62.000 lô: 50 ms -> 1 ms.
     */
    @Query(
        "SELECT productId, SUM(quantity) AS qty, MIN(expiryDate) AS nearestExpiry FROM " +
            "(SELECT productId, quantity, expiryDate FROM batches " +
            "WHERE quantity > 0 AND (expiryDate IS NULL OR expiryDate >= :today) LIMIT -1) " +
            "GROUP BY productId"
    )
    fun observeSellable(today: Long): Flow<List<SellableStock>>

    /** Các lô còn hàng có HSD đến hết ngày [until] (gồm cả lô đã hết hạn) */
    @Query(
        "SELECT b.id AS batchId, b.productId AS productId, p.name AS productName, p.variant AS variant, " +
            "p.brand AS brand, b.lotNumber AS lotNumber, b.expiryDate AS expiryDate, b.quantity AS quantity, " +
            "b.costPrice AS costPrice, p.salePrice AS salePrice " +
            "FROM batches b INNER JOIN products p ON p.id = b.productId " +
            "WHERE b.quantity > 0 AND p.active = 1 AND b.expiryDate IS NOT NULL AND b.expiryDate <= :until ORDER BY b.expiryDate, p.name"
    )
    fun observeExpiringUntil(until: Long): Flow<List<ExpiringBatch>>
}

@Dao
interface SupplierDao {
    @Query("SELECT * FROM suppliers ORDER BY name")
    fun observeAll(): Flow<List<Supplier>>

    @Query("SELECT * FROM suppliers WHERE id = :id")
    fun observe(id: Long): Flow<Supplier?>

    @Query("SELECT * FROM suppliers")
    suspend fun getAll(): List<Supplier>

    @Insert
    suspend fun insert(supplier: Supplier): Long

    @Update
    suspend fun update(supplier: Supplier)

    @Delete
    suspend fun delete(supplier: Supplier)
}

@Dao
interface CustomerDao {
    @Query("SELECT * FROM customers ORDER BY name")
    fun observeAll(): Flow<List<Customer>>

    @Query("SELECT * FROM customers ORDER BY name")
    suspend fun getAll(): List<Customer>

    @Query("SELECT * FROM customers WHERE id = :id")
    fun observe(id: Long): Flow<Customer?>

    @Query("SELECT * FROM customers WHERE id = :id")
    suspend fun get(id: Long): Customer?

    @Query("SELECT * FROM customers WHERE phone = :phone LIMIT 1")
    suspend fun findByPhone(phone: String): Customer?

    @Insert
    suspend fun insert(customer: Customer): Long

    @Update
    suspend fun update(customer: Customer)

    @Query("UPDATE customers SET points = MAX(0, points + :delta) WHERE id = :id")
    suspend fun addPoints(id: Long, delta: Int)
}

@Dao
interface PurchaseDao {
    @Insert
    suspend fun insertReceipt(receipt: PurchaseReceipt): Long

    @Insert
    suspend fun insertItems(list: List<PurchaseItem>)

    @Query("SELECT * FROM purchase_receipts ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PurchaseReceipt>>

    @Query("SELECT * FROM purchase_receipts WHERE id = :id")
    fun observe(id: Long): Flow<PurchaseReceipt?>

    @Query("SELECT * FROM purchase_items WHERE receiptId = :receiptId")
    fun observeItems(receiptId: Long): Flow<List<PurchaseItem>>

    @Query("SELECT COUNT(*) FROM purchase_receipts WHERE createdAt BETWEEN :from AND :to")
    suspend fun countBetween(from: Long, to: Long): Int

    /** Lịch sử nhập hàng của một sản phẩm: nhà cung cấp, ngày, giá */
    @Query(
        "SELECT pi.id AS itemId, r.id AS receiptId, r.code AS receiptCode, r.createdAt AS receivedAt, " +
            "r.supplierId AS supplierId, r.supplierName AS supplierName, pi.quantity AS quantity, pi.unitCost AS unitCost, " +
            "pi.lotNumber AS lotNumber, pi.expiryDate AS expiryDate " +
            "FROM purchase_items pi INNER JOIN purchase_receipts r ON r.id = pi.receiptId " +
            "WHERE pi.productId = :productId ORDER BY r.createdAt DESC"
    )
    fun observeHistory(productId: Long): Flow<List<PurchaseHistory>>

    @Query("SELECT * FROM purchase_receipts WHERE supplierId = :supplierId ORDER BY createdAt DESC")
    fun observeBySupplier(supplierId: Long): Flow<List<PurchaseReceipt>>

    @Query(
        "SELECT pi.productId AS productId, MAX(pi.productName) AS productName, SUM(pi.quantity) AS qty, " +
            "SUM(pi.quantity * pi.unitCost) AS amount, MIN(pi.unitCost) AS minCost, MAX(pi.unitCost) AS maxCost, " +
            "(SELECT pi2.unitCost FROM purchase_items pi2 INNER JOIN purchase_receipts r2 ON r2.id = pi2.receiptId " +
            "WHERE pi2.productId = pi.productId AND r2.supplierId = :supplierId ORDER BY r2.createdAt DESC, pi2.id DESC LIMIT 1) AS lastCost, " +
            "MAX(r.createdAt) AS lastDate " +
            "FROM purchase_items pi INNER JOIN purchase_receipts r ON r.id = pi.receiptId " +
            "WHERE r.supplierId = :supplierId GROUP BY pi.productId ORDER BY lastDate DESC"
    )
    fun observeSuppliedProducts(supplierId: Long): Flow<List<SuppliedProduct>>
}

@Dao
interface OrderDao {
    @Insert
    suspend fun insertOrder(order: SaleOrder): Long

    @Insert
    suspend fun insertItems(list: List<OrderItem>)

    @Update
    suspend fun updateOrder(order: SaleOrder)

    @Query("SELECT * FROM orders WHERE id = :id")
    fun observe(id: Long): Flow<SaleOrder?>

    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun get(id: Long): SaleOrder?

    @Query("SELECT * FROM order_items WHERE orderId = :orderId")
    fun observeItems(orderId: Long): Flow<List<OrderItem>>

    @Query("SELECT * FROM order_items WHERE orderId = :orderId")
    suspend fun getItems(orderId: Long): List<OrderItem>

    @Query("SELECT * FROM orders WHERE createdAt BETWEEN :from AND :to ORDER BY createdAt DESC")
    fun observeRange(from: Long, to: Long): Flow<List<SaleOrder>>

    /** Danh sách đơn theo trang + tìm kiếm ngay trong database (không nạp 300.000 đơn vào bộ nhớ) */
    @Query(
        "SELECT * FROM orders WHERE createdAt BETWEEN :from AND :to " +
            "AND (:q = '' OR code LIKE '%' || :q || '%' OR customerName LIKE '%' || :q || '%' OR customerPhone LIKE '%' || :q || '%') " +
            "ORDER BY createdAt DESC LIMIT :limit"
    )
    fun observePage(from: Long, to: Long, q: String, limit: Int): Flow<List<SaleOrder>>

    @Query(
        "SELECT COUNT(*) AS totalCount, " +
            "COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END), 0) AS completedCount, " +
            "COALESCE(SUM(CASE WHEN status = 'COMPLETED' THEN total ELSE 0 END), 0) AS completedTotal " +
            "FROM orders WHERE createdAt BETWEEN :from AND :to " +
            "AND (:q = '' OR code LIKE '%' || :q || '%' OR customerName LIKE '%' || :q || '%' OR customerPhone LIKE '%' || :q || '%')"
    )
    fun observeListSummary(from: Long, to: Long, q: String): Flow<OrderListSummary>

    @Query(
        "SELECT (SELECT COUNT(*) FROM products) AS products, (SELECT COUNT(*) FROM customers) AS customers, " +
            "(SELECT COUNT(*) FROM orders) AS orders, (SELECT COUNT(*) FROM order_items) AS orderItems, " +
            "(SELECT COUNT(*) FROM batches) AS batches"
    )
    fun observeCounts(): Flow<DataCounts>

    @Query("SELECT * FROM orders ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<SaleOrder>>

    @Query("SELECT * FROM orders WHERE customerId = :customerId ORDER BY createdAt DESC")
    fun observeByCustomer(customerId: Long): Flow<List<SaleOrder>>

    @Query("SELECT COUNT(*) FROM orders WHERE createdAt BETWEEN :from AND :to")
    suspend fun countBetween(from: Long, to: Long): Int

    @Query("SELECT COUNT(*) FROM orders WHERE code = :code")
    suspend fun countByCode(code: String): Int

    /** Mã hóa đơn đã tồn tại trong danh sách (gọi theo từng nhóm tối đa 500 mã) */
    @Query("SELECT code FROM orders WHERE code IN (:codes)")
    suspend fun existingCodes(codes: List<String>): List<String>

    // ---------- Báo cáo ----------
    @Query(
        "SELECT COUNT(*) AS orderCount, COALESCE(SUM(total), 0) AS revenue, COALESCE(SUM(totalCost), 0) AS cost " +
            "FROM orders WHERE status = 'COMPLETED' AND createdAt BETWEEN :from AND :to"
    )
    fun summary(from: Long, to: Long): Flow<SummaryStats>

    @Query(
        "SELECT strftime('%Y-%m-%d', createdAt / 1000, 'unixepoch', 'localtime') AS day, " +
            "SUM(total) AS revenue, SUM(total - totalCost) AS profit " +
            "FROM orders WHERE status = 'COMPLETED' AND createdAt BETWEEN :from AND :to " +
            "GROUP BY day ORDER BY day"
    )
    fun dailyRevenue(from: Long, to: Long): Flow<List<DailyRevenue>>

    /** Doanh thu từng ngày chỉ tính các hình thức thanh toán chỉ định (sổ doanh thu thuế S2a-HKD) */
    @Query(
        "SELECT strftime('%Y-%m-%d', createdAt / 1000, 'unixepoch', 'localtime') AS day, " +
            "SUM(total) AS revenue, SUM(total - totalCost) AS profit " +
            "FROM orders WHERE status = 'COMPLETED' AND paymentMethod IN (:methods) AND createdAt BETWEEN :from AND :to " +
            "GROUP BY day ORDER BY day"
    )
    suspend fun dailyRevenueByMethods(from: Long, to: Long, methods: List<String>): List<DailyRevenue>

    @Query(
        "SELECT oi.productName AS productName, SUM(oi.quantity) AS qty, SUM(oi.quantity * oi.unitPrice) AS revenue " +
            "FROM order_items oi INNER JOIN orders o ON o.id = oi.orderId " +
            "WHERE o.status = 'COMPLETED' AND o.createdAt BETWEEN :from AND :to " +
            "GROUP BY oi.productId, oi.productName ORDER BY qty DESC, revenue DESC LIMIT :limit"
    )
    fun topProducts(from: Long, to: Long, limit: Int): Flow<List<TopProduct>>

    @Query(
        "SELECT paymentMethod AS method, COUNT(*) AS cnt, SUM(total) AS amount " +
            "FROM orders WHERE status = 'COMPLETED' AND createdAt BETWEEN :from AND :to " +
            "GROUP BY paymentMethod ORDER BY amount DESC"
    )
    fun paymentStats(from: Long, to: Long): Flow<List<PaymentStat>>

    // ---------- Lợi nhuận chi tiết ----------
    @Query(
        "SELECT oi.productId AS productId, MAX(oi.productName) AS productName, " +
            "COALESCE(MAX(p.brand), '') AS brand, COALESCE(MAX(p.imagePath), '') AS imagePath, SUM(oi.quantity) AS qty, " +
            "SUM(oi.quantity * oi.unitPrice) AS revenue, SUM(oi.discountShare) AS discount, SUM(oi.quantity * oi.unitCost) AS cost " +
            "FROM order_items oi INNER JOIN orders o ON o.id = oi.orderId LEFT JOIN products p ON p.id = oi.productId " +
            "WHERE o.status = 'COMPLETED' AND o.createdAt BETWEEN :from AND :to " +
            "GROUP BY oi.productId " +
            "ORDER BY SUM(oi.quantity * oi.unitPrice) - SUM(oi.discountShare) - SUM(oi.quantity * oi.unitCost) DESC"
    )
    fun productProfit(from: Long, to: Long): Flow<List<ProductProfit>>

    /** Top sản phẩm lãi cao (trang đầu) - chỉ lấy vài dòng cho nhẹ */
    @Query(
        "SELECT oi.productId AS productId, MAX(oi.productName) AS productName, " +
            "COALESCE(MAX(p.brand), '') AS brand, COALESCE(MAX(p.imagePath), '') AS imagePath, SUM(oi.quantity) AS qty, " +
            "SUM(oi.quantity * oi.unitPrice) AS revenue, SUM(oi.discountShare) AS discount, SUM(oi.quantity * oi.unitCost) AS cost " +
            "FROM order_items oi INNER JOIN orders o ON o.id = oi.orderId LEFT JOIN products p ON p.id = oi.productId " +
            "WHERE o.status = 'COMPLETED' AND o.createdAt BETWEEN :from AND :to " +
            "GROUP BY oi.productId " +
            "ORDER BY SUM(oi.quantity * oi.unitPrice) - SUM(oi.discountShare) - SUM(oi.quantity * oi.unitCost) DESC LIMIT :limit"
    )
    fun topProductProfit(from: Long, to: Long, limit: Int): Flow<List<ProductProfit>>

    @Query(
        "SELECT MAX(oi.supplierId) AS supplierId, oi.supplierName AS supplierName, COUNT(DISTINCT oi.productId) AS productCount, " +
            "SUM(oi.quantity) AS qty, SUM(oi.quantity * oi.unitPrice) AS revenue, SUM(oi.discountShare) AS discount, " +
            "SUM(oi.quantity * oi.unitCost) AS cost " +
            "FROM order_items oi INNER JOIN orders o ON o.id = oi.orderId " +
            "WHERE o.status = 'COMPLETED' AND o.createdAt BETWEEN :from AND :to " +
            "GROUP BY oi.supplierName ORDER BY revenue DESC"
    )
    fun supplierProfit(from: Long, to: Long): Flow<List<SupplierProfit>>

    @Query(
        "SELECT COALESCE(SUM(oi.quantity), 0) AS qty, COALESCE(SUM(oi.quantity * oi.unitPrice), 0) AS revenue, " +
            "COALESCE(SUM(oi.discountShare), 0) AS discount, COALESCE(SUM(oi.quantity * oi.unitCost), 0) AS cost " +
            "FROM order_items oi INNER JOIN orders o ON o.id = oi.orderId " +
            "WHERE o.status = 'COMPLETED' AND oi.supplierId = :supplierId"
    )
    fun supplierSales(supplierId: Long): Flow<SalesStats>

    @Query(
        "SELECT COALESCE(SUM(oi.quantity), 0) AS qty, COALESCE(SUM(oi.quantity * oi.unitPrice), 0) AS revenue, " +
            "COALESCE(SUM(oi.discountShare), 0) AS discount, COALESCE(SUM(oi.quantity * oi.unitCost), 0) AS cost " +
            "FROM order_items oi INNER JOIN orders o ON o.id = oi.orderId " +
            "WHERE o.status = 'COMPLETED' AND oi.productId = :productId"
    )
    fun productSales(productId: Long): Flow<SalesStats>

}

/** Truy vấn phục vụ sao lưu / khôi phục toàn bộ dữ liệu */
@Dao
interface BackupDao {
    @Query("SELECT * FROM users") suspend fun users(): List<User>
    @Query("SELECT * FROM categories") suspend fun categories(): List<Category>
    @Query("SELECT * FROM products") suspend fun products(): List<Product>
    @Query("SELECT * FROM suppliers") suspend fun suppliers(): List<Supplier>
    @Query("SELECT * FROM customers") suspend fun customers(): List<Customer>
    @Query("SELECT * FROM batches") suspend fun batches(): List<Batch>
    @Query("SELECT * FROM purchase_receipts") suspend fun purchaseReceipts(): List<PurchaseReceipt>
    @Query("SELECT * FROM purchase_items") suspend fun purchaseItems(): List<PurchaseItem>
    @Query("SELECT * FROM orders") suspend fun orders(): List<SaleOrder>
    @Query("SELECT * FROM order_items") suspend fun orderItems(): List<OrderItem>

    @Insert suspend fun insertUsers(list: List<User>)
    @Insert suspend fun insertCategories(list: List<Category>)
    @Insert suspend fun insertProducts(list: List<Product>)
    @Insert suspend fun insertSuppliers(list: List<Supplier>)
    @Insert suspend fun insertCustomers(list: List<Customer>)
    @Insert suspend fun insertBatches(list: List<Batch>)
    @Insert suspend fun insertPurchaseReceipts(list: List<PurchaseReceipt>)
    @Insert suspend fun insertPurchaseItems(list: List<PurchaseItem>)
    @Insert suspend fun insertOrders(list: List<SaleOrder>)
    @Insert suspend fun insertOrderItems(list: List<OrderItem>)

    @Query("DELETE FROM users") suspend fun clearUsers()
    @Query("DELETE FROM categories") suspend fun clearCategories()
    @Query("DELETE FROM products") suspend fun clearProducts()
    @Query("DELETE FROM suppliers") suspend fun clearSuppliers()
    @Query("DELETE FROM customers") suspend fun clearCustomers()
    @Query("DELETE FROM batches") suspend fun clearBatches()
    @Query("DELETE FROM purchase_receipts") suspend fun clearPurchaseReceipts()
    @Query("DELETE FROM purchase_items") suspend fun clearPurchaseItems()
    @Query("DELETE FROM orders") suspend fun clearOrders()
    @Query("DELETE FROM order_items") suspend fun clearOrderItems()
}
