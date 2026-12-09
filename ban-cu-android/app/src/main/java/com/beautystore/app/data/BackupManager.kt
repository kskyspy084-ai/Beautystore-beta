package com.beautystore.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.withTransaction
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import com.beautystore.app.i18n.tr

/** Nội dung bản sao lưu kiểu cũ (JSON, phiên bản trước 1.3) - chỉ còn dùng để khôi phục file cũ */
data class BackupData(
    val app: String,
    val version: Int,
    val createdAt: Long,
    val users: List<User>,
    val categories: List<Category>,
    val products: List<Product>,
    val suppliers: List<Supplier>,
    val customers: List<Customer>,
    val batches: List<Batch>,
    val purchaseReceipts: List<PurchaseReceipt>,
    val purchaseItems: List<PurchaseItem>,
    val orders: List<SaleOrder>,
    val orderItems: List<OrderItem>
) {
    fun summary(): String =
        tr("%s sản phẩm, %s đơn hàng, ", products.orEmpty().size, orders.orEmpty().size) +
            tr("%s khách hàng, %s lô hàng", customers.orEmpty().size, batches.orEmpty().size)
}

/** Thông tin mô tả trong file sao lưu .zip */
data class BackupMeta(
    val app: String,
    val format: Int,
    val dbVersion: Int,
    val createdAt: Long,
    val products: Int,
    val customers: Int,
    val orders: Int,
    val batches: Int,
    val images: Int,
    val demo: Boolean
) {
    fun summary(): String =
        tr("%s sản phẩm, %s đơn hàng, ", products, orders) +
            tr("%s khách hàng, %s lô hàng", customers, batches) +
            (if (images > 0) tr(", %s ảnh", images) else "")
}

/** Bản sao lưu đã đọc, chờ người dùng xác nhận khôi phục */
sealed class BackupPreview {
    abstract val createdAt: Long
    abstract val summary: String

    /** Định dạng mới: file .zip chứa database + ảnh */
    class Full(val meta: BackupMeta, val zipFile: File) : BackupPreview() {
        override val createdAt: Long get() = meta.createdAt
        override val summary: String get() = meta.summary()
    }

    /** Định dạng cũ: JSON */
    class Legacy(val data: BackupData) : BackupPreview() {
        override val createdAt: Long get() = data.createdAt
        override val summary: String get() = data.summary()
    }
}

/** Thông tin một file sao lưu nằm trong bộ nhớ máy */
data class LocalBackup(val file: File, val kind: String, val createdAt: Long, val sizeKb: Double)

/**
 * Quản lý sao lưu (định dạng 2):
 * - File .zip gồm bản sao NGUYÊN file database + ảnh sản phẩm + thông tin mô tả.
 *   Sao chép file trực tiếp nên không tốn bộ nhớ dù có hàng trăm nghìn hóa đơn
 *   (đo thực tế: 300.000 hóa đơn -> file nén khoảng 55 MB; kiểu JSON cũ: 334 MB và phải nạp hết vào RAM).
 * - Khôi phục: kiểm tra file, thay database rồi khởi động lại ứng dụng
 *   (database cũ hơn sẽ tự được nâng cấp khi mở).
 * - Vẫn khôi phục được file JSON của phiên bản cũ.
 */
class BackupManager(
    private val context: Context,
    private val db: AppDatabase,
    private val dbName: String,
    private val isDemo: Boolean
) {
    private val dao = db.backupDao()
    private val gson = Gson()
    private val prefs = context.getSharedPreferences("backup_prefs", Context.MODE_PRIVATE)

    companion object {
        const val APP_ID = "BeautyStore"
        const val LEGACY_VERSION = 1
        const val FORMAT = 2
        const val KEEP_LOCAL = 3
        const val KIND_AUTO = "auto"
        const val KIND_MANUAL = "thucong"
        const val KIND_BEFORE_RESTORE = "truockhoiphuc"
        private const val ENTRY_META = "meta.json"
        private const val ENTRY_DB = "database.db"
        private const val ENTRY_WAL = "database.db-wal"
        private const val ENTRY_IMAGES = "images/"

        fun kindLabel(kind: String) = when (kind) {
            KIND_AUTO -> tr("Tự động")
            KIND_MANUAL -> tr("Thủ công")
            KIND_BEFORE_RESTORE -> tr("Trước khi khôi phục")
            else -> tr("Khác")
        }
    }

    private val localDir: File
        get() = File(context.filesDir, "backups").apply { mkdirs() }

    private val imagesDir: File
        get() = File(context.filesDir, "product_images").apply { mkdirs() }

    /** Thời điểm sao lưu ra file gần nhất (0 nếu chưa từng) */
    val lastFileBackupAt: Long
        get() = prefs.getLong("last_file_backup", 0L)

    // ===================== TẠO BẢN SAO LƯU =====================

    private fun readMeta(): BackupMeta {
        db.openHelper.readableDatabase.query(
            "SELECT (SELECT COUNT(*) FROM products), (SELECT COUNT(*) FROM customers), " +
                "(SELECT COUNT(*) FROM orders), (SELECT COUNT(*) FROM batches)"
        ).use { c ->
            c.moveToFirst()
            return BackupMeta(
                app = APP_ID, format = FORMAT, dbVersion = AppDatabase.CURRENT_VERSION,
                createdAt = System.currentTimeMillis(),
                products = c.getInt(0), customers = c.getInt(1), orders = c.getInt(2), batches = c.getInt(3),
                images = imagesDir.listFiles()?.size ?: 0, demo = isDemo
            )
        }
    }

    /**
     * Chụp nhanh database ra thư mục tạm:
     * 1. Gộp nhật ký ghi (WAL) vào file chính
     * 2. Giữ khóa ghi trong lúc chép file chính + file WAL (chỉ vài giây) để bản chụp nhất quán
     */
    private fun snapshotDatabase(): Pair<File, File?> {
        val tmp = File(context.cacheDir, "backup_snapshot").apply { deleteRecursively(); mkdirs() }
        val dbFile = context.getDatabasePath(dbName)
        val walFile = File(dbFile.path + "-wal")
        val outDb = File(tmp, ENTRY_DB)
        val outWal = File(tmp, ENTRY_WAL)
        try {
            db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        db.runInTransaction(Runnable {
            dbFile.copyTo(outDb, overwrite = true)
            if (walFile.exists() && walFile.length() > 0) walFile.copyTo(outWal, overwrite = true)
        })
        return outDb to outWal.takeIf { it.exists() }
    }

    private fun writeZip(out: OutputStream): BackupMeta {
        val meta = readMeta()
        val (snapDb, snapWal) = snapshotDatabase()
        try {
            ZipOutputStream(BufferedOutputStream(out, 64 * 1024)).use { zip ->
                zip.setLevel(5)
                zip.putNextEntry(ZipEntry(ENTRY_META))
                zip.write(gson.toJson(meta).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry(ENTRY_DB))
                snapDb.inputStream().use { it.copyTo(zip, 64 * 1024) }
                zip.closeEntry()
                if (snapWal != null) {
                    zip.putNextEntry(ZipEntry(ENTRY_WAL))
                    snapWal.inputStream().use { it.copyTo(zip, 64 * 1024) }
                    zip.closeEntry()
                }
                imagesDir.listFiles()?.forEach { f ->
                    zip.putNextEntry(ZipEntry(ENTRY_IMAGES + f.name))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        } finally {
            snapDb.parentFile?.deleteRecursively()
        }
        return meta
    }

    suspend fun backupToUri(uri: Uri): BackupMeta = withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(uri, "wt")
            ?: context.contentResolver.openOutputStream(uri)
            ?: error(tr("Không mở được file để ghi"))
        val meta = out.use { writeZip(it) }
        if (!isDemo) prefs.edit().putLong("last_file_backup", meta.createdAt).apply()
        meta
    }

    suspend fun backupToLocal(kind: String = KIND_MANUAL): File = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(localDir, "${kind}_$stamp.zip")
        val tmp = File(localDir, "${kind}_$stamp.zip.tmp")
        tmp.outputStream().use { writeZip(it) }
        tmp.renameTo(file)
        cleanupLocal()
        file
    }

    /** Gọi khi mở ứng dụng: mỗi ngày tạo 1 bản tự động (không chạy ở chế độ demo) */
    suspend fun autoBackupIfNeeded() {
        if (isDemo) return
        val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val done = localDir.listFiles()?.any { it.name.startsWith("${KIND_AUTO}_$today") && !it.name.endsWith(".tmp") } == true
        if (!done) backupToLocal(KIND_AUTO)
    }

    fun localBackups(): List<LocalBackup> =
        (localDir.listFiles() ?: emptyArray())
            .filter { it.extension == "zip" || it.extension == "json" }
            .sortedByDescending { it.lastModified() }
            .map { f ->
                LocalBackup(
                    file = f,
                    kind = f.nameWithoutExtension.substringBefore("_"),
                    createdAt = f.lastModified(),
                    sizeKb = f.length() / 1024.0
                )
            }

    fun deleteLocal(file: File) {
        file.delete()
    }

    private fun cleanupLocal() {
        val files = (localDir.listFiles() ?: emptyArray())
        files.filter { it.name.endsWith(".tmp") && System.currentTimeMillis() - it.lastModified() > 3_600_000 }.forEach { it.delete() }
        files.filter { it.extension == "zip" || it.extension == "json" }
            .sortedByDescending { it.lastModified() }
            .drop(KEEP_LOCAL)
            .forEach { it.delete() }
    }

    // ===================== ĐỌC BẢN SAO LƯU =====================

    private fun isZip(file: File): Boolean = file.inputStream().use { s ->
        val b = ByteArray(2)
        s.read(b) == 2 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()
    }

    private fun preview(file: File): BackupPreview {
        if (!isZip(file)) return BackupPreview.Legacy(parseLegacy(file.readText(Charsets.UTF_8)))
        ZipFile(file).use { zip ->
            val metaEntry = zip.getEntry(ENTRY_META) ?: error(tr("File không phải bản sao lưu BeautyStore hoặc đã bị hỏng"))
            val meta = zip.getInputStream(metaEntry).use { gson.fromJson(it.reader(Charsets.UTF_8), BackupMeta::class.java) }
            check(meta != null && meta.app == APP_ID && zip.getEntry(ENTRY_DB) != null) {
                tr("File không phải bản sao lưu BeautyStore hoặc đã bị hỏng")
            }
            check(meta.dbVersion <= AppDatabase.CURRENT_VERSION) {
                tr("Bản sao lưu được tạo từ phiên bản ứng dụng mới hơn, hãy cập nhật ứng dụng")
            }
            return BackupPreview.Full(meta, file)
        }
    }

    suspend fun readFromUri(uri: Uri): BackupPreview = withContext(Dispatchers.IO) {
        // Chép về bộ nhớ tạm để đọc (file zip cần truy cập ngẫu nhiên)
        val tmp = File(context.cacheDir, "restore_source.bin")
        val input = context.contentResolver.openInputStream(uri) ?: error(tr("Không mở được file"))
        input.use { inp -> tmp.outputStream().use { inp.copyTo(it, 64 * 1024) } }
        preview(tmp)
    }

    suspend fun readFromFile(file: File): BackupPreview = withContext(Dispatchers.IO) { preview(file) }

    @Suppress("SENSELESS_COMPARISON")
    private fun parseLegacy(text: String): BackupData {
        val data: BackupData? = try {
            gson.fromJson(text, BackupData::class.java)
        } catch (e: Exception) {
            null
        }
        check(data != null && data.app == APP_ID) { tr("File không phải bản sao lưu BeautyStore hoặc đã bị hỏng") }
        check(data.version <= LEGACY_VERSION) { tr("Bản sao lưu được tạo từ phiên bản ứng dụng mới hơn, hãy cập nhật ứng dụng") }
        check(data.users != null && data.users.any { it.role == Role.ADMIN && it.active }) {
            tr("Bản sao lưu không có tài khoản quản trị hợp lệ")
        }
        return data
    }

    // ===================== KHÔI PHỤC =====================

    /**
     * Khôi phục. Luôn tạo một bản sao lưu dữ liệu hiện tại trước để có thể hoàn tác.
     * @return true nếu cần KHỞI ĐỘNG LẠI ứng dụng (định dạng mới: database đã được thay file)
     */
    suspend fun restore(preview: BackupPreview): Boolean = withContext(Dispatchers.IO) {
        if (!isDemo) {
            try {
                backupToLocal(KIND_BEFORE_RESTORE)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        when (preview) {
            is BackupPreview.Legacy -> {
                restoreLegacy(preview.data)
                false
            }
            is BackupPreview.Full -> {
                restoreFull(preview.zipFile)
                true
            }
        }
    }

    private fun restoreFull(zipFile: File) {
        val work = File(context.cacheDir, "restore_work").apply { deleteRecursively(); mkdirs() }
        val newDb = File(work, "restore.db")
        val newImages = File(work, "images").apply { mkdirs() }
        ZipFile(zipFile).use { zip ->
            zip.getInputStream(zip.getEntry(ENTRY_DB)).use { inp -> newDb.outputStream().use { inp.copyTo(it, 64 * 1024) } }
            zip.getEntry(ENTRY_WAL)?.let { e ->
                zip.getInputStream(e).use { inp -> File(newDb.path + "-wal").outputStream().use { inp.copyTo(it, 64 * 1024) } }
            }
            for (e in zip.entries().asSequence()) {
                if (!e.isDirectory && e.name.startsWith(ENTRY_IMAGES)) {
                    val name = File(e.name).name   // chống đường dẫn độc hại
                    zip.getInputStream(e).use { inp -> File(newImages, name).outputStream().use { inp.copyTo(it) } }
                }
            }
        }

        // Kiểm tra database và sửa đường dẫn ảnh theo máy hiện tại
        val imagePrefix = imagesDir.absolutePath + "/"
        val sdb = SQLiteDatabase.openDatabase(newDb.path, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            check(sdb.version <= AppDatabase.CURRENT_VERSION) {
                tr("Bản sao lưu được tạo từ phiên bản ứng dụng mới hơn, hãy cập nhật ứng dụng")
            }
            sdb.rawQuery("SELECT COUNT(*) FROM users WHERE role = 'ADMIN' AND active = 1", null).use { c ->
                check(c.moveToFirst() && c.getInt(0) > 0) { tr("Bản sao lưu không có tài khoản quản trị hợp lệ") }
            }
            sdb.execSQL(
                "UPDATE products SET imagePath = ? || substr(imagePath, instr(imagePath, 'product_images/') + 15) " +
                    "WHERE instr(imagePath, 'product_images/') > 0",
                arrayOf(imagePrefix)
            )
        } finally {
            sdb.close()   // đóng kết nối cuối -> SQLite tự gộp WAL vào file chính
        }

        // Thay database: đóng Room, chép đè file, xóa nhật ký cũ
        db.close()
        val target = context.getDatabasePath(dbName)
        listOf("", "-wal", "-shm", "-journal").forEach { File(target.path + it).delete() }
        newDb.copyTo(target, overwrite = true)

        // Ảnh sản phẩm
        newImages.listFiles()?.forEach { it.copyTo(File(imagesDir, it.name), overwrite = true) }
        work.deleteRecursively()
    }

    private suspend fun restoreLegacy(data: BackupData) {
        db.withTransaction {
            dao.clearOrderItems()
            dao.clearOrders()
            dao.clearPurchaseItems()
            dao.clearPurchaseReceipts()
            dao.clearBatches()
            dao.clearProducts()
            dao.clearCategories()
            dao.clearSuppliers()
            dao.clearCustomers()
            dao.clearUsers()

            dao.insertUsers(data.users.orEmpty())
            dao.insertCategories(data.categories.orEmpty())
            dao.insertProducts(data.products.orEmpty().map { p ->
                // Bản sao lưu cũ chưa có mã vạch -> Gson để null, chuyển thành chuỗi rỗng
                val barcode: String? = p.barcode
                val image: String? = p.imagePath
                p.copy(barcode = barcode ?: "", imagePath = image ?: "")
            })
            dao.insertSuppliers(data.suppliers.orEmpty())
            dao.insertCustomers(data.customers.orEmpty())
            dao.insertBatches(data.batches.orEmpty().map { b ->
                // Bản sao lưu cũ chưa có thông tin nhà cung cấp trên lô
                val code: String? = b.receiptCode
                val supplier: String? = b.supplierName
                val lot: String? = b.lotNumber
                b.copy(receiptCode = code ?: "", supplierName = supplier ?: "", lotNumber = lot ?: "")
            })
            dao.insertPurchaseReceipts(data.purchaseReceipts.orEmpty())
            dao.insertPurchaseItems(data.purchaseItems.orEmpty())
            // Bản sao lưu JSON cũ chưa có cờ "đã trừ kho": mọi hóa đơn cũ đều là bán thật (đã trừ kho)
            dao.insertOrders(data.orders.orEmpty().map { it.copy(stockDeducted = true) })
            dao.insertOrderItems(data.orderItems.orEmpty().map { oi ->
                val supplier: String? = oi.supplierName
                val lot: String? = oi.lotNumber
                oi.copy(supplierName = supplier ?: "", lotNumber = lot ?: "")
            })
        }
    }
}
