package com.beautystore.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        User::class, Category::class, Product::class, Batch::class, Supplier::class, Customer::class,
        PurchaseReceipt::class, PurchaseItem::class, SaleOrder::class, OrderItem::class,
        PointTransaction::class, LoyaltyTier::class, Gift::class, GiftRedemption::class, Promotion::class,
        ProductDeal::class, Reservation::class, ReservationItem::class
    ],
    version = 12,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun categoryDao(): CategoryDao
    abstract fun productDao(): ProductDao
    abstract fun batchDao(): BatchDao
    abstract fun supplierDao(): SupplierDao
    abstract fun customerDao(): CustomerDao
    abstract fun purchaseDao(): PurchaseDao
    abstract fun orderDao(): OrderDao
    abstract fun backupDao(): BackupDao
    abstract fun syncDao(): SyncDao
    abstract fun loyaltyDao(): LoyaltyDao
    abstract fun dealDao(): DealDao
    abstract fun reservationDao(): ReservationDao

    companion object {
        /**
         * v1 -> v2 (giữ nguyên toàn bộ dữ liệu):
         * - Sản phẩm: thêm ảnh
         * - Lô hàng: HSD được phép trống (sản phẩm không có HSD cũng theo lô),
         *   thêm nhà cung cấp + mã phiếu nhập (lấy từ phiếu nhập cũ)
         * - Dòng hóa đơn: thêm phần giảm giá phân bổ + nhà cung cấp
         * Lô "tồn đầu kỳ" cho sản phẩm không có HSD được tạo tự động khi mở ứng dụng.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN imagePath TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS batches_new (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, productId INTEGER NOT NULL, lotNumber TEXT NOT NULL, " +
                        "expiryDate INTEGER, manufactureDate INTEGER, quantity INTEGER NOT NULL, initialQuantity INTEGER NOT NULL, " +
                        "costPrice INTEGER NOT NULL, receiptId INTEGER, receiptCode TEXT NOT NULL DEFAULT '', supplierId INTEGER, " +
                        "supplierName TEXT NOT NULL DEFAULT '', createdAt INTEGER NOT NULL)"
                )
                db.execSQL(
                    "INSERT INTO batches_new (id, productId, lotNumber, expiryDate, manufactureDate, quantity, initialQuantity, " +
                        "costPrice, receiptId, receiptCode, supplierId, supplierName, createdAt) " +
                        "SELECT b.id, b.productId, b.lotNumber, b.expiryDate, b.manufactureDate, b.quantity, b.initialQuantity, " +
                        "b.costPrice, b.receiptId, COALESCE(r.code, ''), r.supplierId, COALESCE(r.supplierName, ''), " +
                        "COALESCE(r.createdAt, b.createdAt) " +
                        "FROM batches b LEFT JOIN purchase_receipts r ON r.id = b.receiptId"
                )
                db.execSQL("DROP TABLE batches")
                db.execSQL("ALTER TABLE batches_new RENAME TO batches")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_batches_productId ON batches (productId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_batches_expiryDate ON batches (expiryDate)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_batches_supplierId ON batches (supplierId)")

                db.execSQL("ALTER TABLE order_items ADD COLUMN discountShare INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE order_items ADD COLUMN supplierId INTEGER")
                db.execSQL("ALTER TABLE order_items ADD COLUMN supplierName TEXT NOT NULL DEFAULT ''")
                // Phân bổ giảm giá của các đơn cũ theo tỷ lệ tiền hàng
                db.execSQL(
                    "UPDATE order_items SET discountShare = COALESCE((SELECT CASE WHEN o.subtotal > 0 " +
                        "THEN (order_items.quantity * order_items.unitPrice) * (o.subtotal - o.total) / o.subtotal ELSE 0 END " +
                        "FROM orders o WHERE o.id = order_items.orderId), 0)"
                )
                db.execSQL(
                    "UPDATE order_items SET supplierId = (SELECT b.supplierId FROM batches b WHERE b.id = order_items.batchId), " +
                        "supplierName = COALESCE((SELECT b.supplierName FROM batches b WHERE b.id = order_items.batchId), '') " +
                        "WHERE batchId IS NOT NULL"
                )
            }
        }

        /** v2 -> v3: thêm chỉ mục để các màn lịch sử nhập, nhà cung cấp, báo cáo chạy nhanh khi dữ liệu lớn */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_purchase_items_productId ON purchase_items (productId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_purchase_receipts_supplierId ON purchase_receipts (supplierId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_order_items_supplierId ON order_items (supplierId)")
            }
        }

        /** v3 -> v4: chỉ mục phủ cho truy vấn tồn còn hạn (dữ liệu lớn) */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_batches_quantity_productId_expiryDate ON batches (quantity, productId, expiryDate)"
                )
            }
        }

        /** v4 -> v5: nhập Excel - chỉ mục mã hóa đơn (kiểm tra trùng) + cờ "đã trừ kho" */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE orders ADD COLUMN stockDeducted INTEGER NOT NULL DEFAULT 1")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_orders_code ON orders (code)")
            }
        }

        /** v5 -> v6: tích điểm - nhật ký điểm, hạng, quà tặng, phiếu đổi quà, khuyến mại; tiền trừ bằng điểm trên hóa đơn */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `point_transactions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`customerId` INTEGER NOT NULL, `customerName` TEXT NOT NULL, `type` TEXT NOT NULL, `points` INTEGER NOT NULL, " +
                        "`balanceAfter` INTEGER NOT NULL, `orderId` INTEGER, `redemptionId` INTEGER, `note` TEXT NOT NULL, " +
                        "`userName` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_point_transactions_customerId` ON `point_transactions` (`customerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_point_transactions_createdAt` ON `point_transactions` (`createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_point_transactions_type` ON `point_transactions` (`type`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `loyalty_tiers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, `minSpend` INTEGER NOT NULL, `multiplier` REAL NOT NULL, `color` TEXT NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `gifts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`description` TEXT NOT NULL, `pointsCost` INTEGER NOT NULL, `stock` INTEGER NOT NULL, `unlimited` INTEGER NOT NULL, " +
                        "`active` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `gift_redemptions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`giftId` INTEGER NOT NULL, `giftName` TEXT NOT NULL, `customerId` INTEGER NOT NULL, `customerName` TEXT NOT NULL, " +
                        "`customerPhone` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `points` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
                        "`userName` TEXT NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gift_redemptions_customerId` ON `gift_redemptions` (`customerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gift_redemptions_createdAt` ON `gift_redemptions` (`createdAt`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `promotions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`multiplier` REAL NOT NULL, `bonusPoints` INTEGER NOT NULL, `minOrder` INTEGER NOT NULL, `startAt` INTEGER NOT NULL, " +
                        "`endAt` INTEGER NOT NULL, `active` INTEGER NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                // Hóa đơn cũ: điểm đã dùng tính theo 1 điểm = 1.000đ
                db.execSQL("ALTER TABLE orders ADD COLUMN pointDiscount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE orders SET pointDiscount = pointsUsed * 1000 WHERE pointsUsed > 0")
                // Điểm khách đang có -> dòng "số dư đầu kỳ" trong nhật ký
                db.execSQL(
                    "INSERT INTO point_transactions (customerId, customerName, type, points, balanceAfter, orderId, redemptionId, note, userName, createdAt) " +
                        "SELECT id, name, 'OPENING', points, points, NULL, NULL, 'Số dư điểm khi bắt đầu dùng nhật ký điểm', '', " +
                        (System.currentTimeMillis()).toString() + " FROM customers WHERE points > 0"
                )
            }
        }

        /** v6 -> v7: hàng khuyến mại / giảm giá / thanh lý */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `product_deals` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`productId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `dealPrice` INTEGER NOT NULL, `title` TEXT NOT NULL, " +
                        "`note` TEXT NOT NULL, `startAt` INTEGER NOT NULL, `endAt` INTEGER NOT NULL, `active` INTEGER NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_product_deals_productId` ON `product_deals` (`productId`)")
            }
        }

        /** v7 -> v8: phiếu đổi quà có mã phiếu, hạn nhận, lúc nhận (đổi quà từ app khách) */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE gift_redemptions ADD COLUMN code TEXT")
                db.execSQL("ALTER TABLE gift_redemptions ADD COLUMN expiresAt INTEGER")
                db.execSQL("ALTER TABLE gift_redemptions ADD COLUMN receivedAt INTEGER")
            }
        }

        /** v8 -> v9: số suất ưu đãi + đơn giữ hàng từ app khách */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE product_deals ADD COLUMN quantityLimit INTEGER")
                db.execSQL("ALTER TABLE product_deals ADD COLUMN soldQty INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE product_deals ADD COLUMN reservedQty INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE product_deals ADD COLUMN soldOutAt INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reservations` (`id` INTEGER NOT NULL, `code` TEXT NOT NULL, `customerId` INTEGER, " +
                        "`customerName` TEXT NOT NULL, `customerPhone` TEXT NOT NULL, `type` TEXT NOT NULL, `address` TEXT NOT NULL, " +
                        "`note` TEXT NOT NULL, `status` TEXT NOT NULL, `total` INTEGER NOT NULL, `orderId` INTEGER, `holdUntil` INTEGER NOT NULL, " +
                        "`cancelReason` TEXT NOT NULL, `userName` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `confirmedAt` INTEGER, " +
                        "`completedAt` INTEGER, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reservations_status` ON `reservations` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reservations_code` ON `reservations` (`code`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reservation_items` (`id` INTEGER NOT NULL, `reservationId` INTEGER NOT NULL, " +
                        "`productId` INTEGER NOT NULL, `productName` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `unitPrice` INTEGER NOT NULL, " +
                        "`dealId` INTEGER, PRIMARY KEY(`id`))"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_reservation_items_reservationId` ON `reservation_items` (`reservationId`)")
            }
        }

        /** v9 -> v10: ngày sinh, giới tính của khách hàng */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE customers ADD COLUMN birthday TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE customers ADD COLUMN gender TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v10 -> v11: đường dẫn ảnh sản phẩm trên web */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE products ADD COLUMN imageUrl TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v11 -> v12: cây danh mục (nhóm lớn -> danh mục con), thứ tự, biểu tượng */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE categories ADD COLUMN parentId INTEGER")
                db.execSQL("ALTER TABLE categories ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE categories ADD COLUMN icon TEXT NOT NULL DEFAULT ''")
            }
        }

        const val MAIN_DB = "beautystore.db"
        const val DEMO_DB = "beautystore_demo.db"
        /** Bản sao dữ liệu máy chủ (chế độ máy chủ) - tách riêng để dữ liệu trong máy không bị ghi đè */
        const val CLOUD_DB = "beautystore_cloud.db"
        const val CURRENT_VERSION = 12

        fun create(context: Context, name: String = MAIN_DB): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12)
                .build()
    }
}
