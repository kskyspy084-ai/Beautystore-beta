package com.beautystore.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.sqlite.db.SupportSQLiteDatabase
import com.beautystore.app.i18n.tr
import com.beautystore.app.util.DateUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/** Cấu hình dữ liệu demo */
data class DemoConfig(
    val products: Int = 3000,
    val stockUnits: Int = 4000,
    val orders: Int = 300_000,
    val years: Int = 5,
    val customers: Int = 15_000,
    val suppliers: Int = 30
)

/** Trạng thái tạo dữ liệu (Compose state, đọc được từ mọi màn hình) */
object DemoJob {
    var running by mutableStateOf(false)
    var progress by mutableStateOf(0f)
    var message by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
}

/**
 * Tạo database demo cỡ lớn trong file RIÊNG (beautystore_demo.db), dữ liệu thật không bị đụng tới.
 * Ghi bằng câu lệnh SQL biên dịch sẵn trong các transaction lớn để đạt tốc độ cao.
 */
object DemoDataGenerator {
    private const val DAY = DateUtils.DAY

    private val types = listOf(
        "Sữa rửa mặt" to "Chăm sóc da", "Nước tẩy trang" to "Chăm sóc da", "Toner" to "Chăm sóc da",
        "Serum" to "Chăm sóc da", "Kem dưỡng ẩm" to "Chăm sóc da", "Mặt nạ" to "Chăm sóc da",
        "Kem chống nắng" to "Chống nắng", "Xịt chống nắng" to "Chống nắng",
        "Son kem" to "Trang điểm", "Son thỏi" to "Trang điểm", "Kem nền" to "Trang điểm", "Phấn phủ" to "Trang điểm",
        "Mascara" to "Trang điểm", "Kẻ mắt" to "Trang điểm", "Má hồng" to "Trang điểm",
        "Dầu gội" to "Chăm sóc tóc", "Dầu xả" to "Chăm sóc tóc", "Tinh dầu dưỡng tóc" to "Chăm sóc tóc",
        "Sữa tắm" to "Chăm sóc cơ thể", "Sữa dưỡng thể" to "Chăm sóc cơ thể", "Tẩy da chết body" to "Chăm sóc cơ thể",
        "Nước hoa" to "Nước hoa", "Body mist" to "Nước hoa",
        "Cọ trang điểm" to "Dụng cụ trang điểm", "Bông tẩy trang" to "Dụng cụ trang điểm", "Mút trang điểm" to "Dụng cụ trang điểm"
    )
    private val brands = listOf(
        "La Roche-Posay", "Bioderma", "CeraVe", "Innisfree", "Cocoon", "Anessa", "Maybelline", "MAC", "Romand",
        "Tsubaki", "L'Oréal", "Vaseline", "Dior", "Laneige", "Some By Mi", "Klairs", "Hada Labo", "Senka",
        "Vichy", "Eucerin", "3CE", "Black Rouge", "Shiseido", "Sulwhasoo", "Garnier", "Nivea", "Simple", "Cetaphil"
    )
    private val variants = listOf("30ml", "50ml", "100ml", "150ml", "200ml", "250ml", "400ml", "Màu 01", "Màu 02", "Màu 05", "Màu 08", "Tone 120")
    private val ho = listOf("Nguyễn", "Trần", "Lê", "Phạm", "Hoàng", "Vũ", "Đặng", "Bùi", "Đỗ", "Hồ", "Ngô", "Dương")
    private val dem = listOf("Thị", "Thu", "Ngọc", "Minh", "Thanh", "Hoài", "Phương", "Bảo", "Khánh")
    private val ten = listOf("Lan", "Hương", "Trang", "Linh", "Anh", "Hà", "Mai", "Yến", "Ngân", "Thảo", "Vy", "Nhung", "Quỳnh", "Hạnh")

    private fun customerName(i: Int) = "${ho[i % ho.size]} ${dem[(i / ho.size) % dem.size]} ${ten[(i / 7) % ten.size]}"
    private fun customerPhone(i: Int) = "09" + "%08d".format(10_000_000 + i)

    private inline fun SupportSQLiteDatabase.tx(block: () -> Unit) {
        beginTransaction()
        try {
            block()
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
    }

    suspend fun generate(context: Context, cfg: DemoConfig, onProgress: (Float, String) -> Unit) = withContext(Dispatchers.IO) {
        context.deleteDatabase(AppDatabase.DEMO_DB)
        val room = AppDatabase.create(context, AppDatabase.DEMO_DB)
        try {
            val db = room.openHelper.writableDatabase   // Room tạo bảng đúng cấu trúc
            val rnd = Random(2024)
            val now = System.currentTimeMillis()
            val start = DateUtils.startOfDay(now - cfg.years * 365L * DAY)
            val dayFmt = SimpleDateFormat("yyMMdd", Locale.US)

            // ---------- 1. Tài khoản, danh mục, nhà cung cấp ----------
            onProgress(0.01f, tr("Tạo danh mục, nhà cung cấp..."))
            val catNames = types.map { it.second }.distinct()
            val catIds = HashMap<String, Long>()
            db.tx {
                val u = db.compileStatement("INSERT INTO users (username, passwordHash, fullName, role, active) VALUES (?,?,?,?,1)")
                listOf(
                    arrayOf("admin", StoreRepository.hash("admin123"), "Quản trị viên", Role.ADMIN),
                    arrayOf("nhanvien", StoreRepository.hash("123456"), "Trần Thu Hương", Role.STAFF)
                ).forEach { a -> a.forEachIndexed { i, v -> u.bindString(i + 1, v) }; u.executeInsert(); u.clearBindings() }
                val cst = db.compileStatement("INSERT INTO categories (name) VALUES (?)")
                catNames.forEach { n -> cst.bindString(1, n); catIds[n] = cst.executeInsert(); cst.clearBindings() }
                val s = db.compileStatement("INSERT INTO suppliers (name, phone, address, note) VALUES (?,?,?,?)")
                for (i in 1..cfg.suppliers) {
                    s.bindString(1, tr("Nhà cung cấp %s", i)); s.bindString(2, "024" + "%07d".format(i))
                    s.bindString(3, "Hà Nội"); s.bindString(4, ""); s.executeInsert(); s.clearBindings()
                }
            }

            // ---------- 2. Sản phẩm ----------
            onProgress(0.03f, tr("Tạo %s sản phẩm...", cfg.products))
            val np = cfg.products
            val pName = Array(np) { "" }
            val pCost = LongArray(np)
            val pPrice = LongArray(np)
            val pTrack = BooleanArray(np)
            db.tx {
                val st = db.compileStatement(
                    "INSERT INTO products (sku, name, barcode, imagePath, brand, origin, categoryId, variant, unit, costPrice, salePrice, " +
                        "stock, minStock, trackExpiry, description, active, createdAt) VALUES (?,?,?,'',?,?,?,?,?,?,?,0,3,?,'',1,?)"
                )
                for (i in 0 until np) {
                    val (type, cat) = types[i % types.size]
                    val brand = brands[(i / types.size) % brands.size]
                    val variant = variants[rnd.nextInt(variants.size)]
                    val cost = (20 + rnd.nextInt(60) * rnd.nextInt(1, 20)).toLong() * 1000
                    val price = (cost * (1.3 + rnd.nextDouble() * 0.4) / 1000).toLong() * 1000
                    val track = cat != "Dụng cụ trang điểm"
                    pName[i] = "$type $brand"; pCost[i] = cost; pPrice[i] = price; pTrack[i] = track
                    st.bindString(1, "SP%05d".format(i + 1)); st.bindString(2, pName[i]); st.bindString(3, "893" + "%010d".format(i + 1))
                    st.bindString(4, brand); st.bindString(5, "Hàn Quốc"); st.bindLong(6, catIds[cat] ?: 1L)
                    st.bindString(7, variant); st.bindString(8, if (track) "Chai" else "Cái")
                    st.bindLong(9, cost); st.bindLong(10, price); st.bindLong(11, if (track) 1 else 0); st.bindLong(12, start)
                    st.executeInsert(); st.clearBindings()
                }
            }

            // ---------- 3. Khách hàng ----------
            onProgress(0.05f, tr("Tạo %s khách hàng...", cfg.customers))
            db.tx {
                val st = db.compileStatement("INSERT INTO customers (name, phone, address, points, createdAt) VALUES (?,?,'',?,?)")
                for (i in 0 until cfg.customers) {
                    st.bindString(1, customerName(i)); st.bindString(2, customerPhone(i))
                    st.bindLong(3, rnd.nextInt(0, 300).toLong()); st.bindLong(4, start + rnd.nextLong(cfg.years * 365L) * DAY)
                    st.executeInsert(); st.clearBindings()
                }
            }

            // ---------- 4. Phiếu nhập + lô hàng (lên kế hoạch trong bộ nhớ trước) ----------
            onProgress(0.08f, tr("Tạo phiếu nhập và lô hàng..."))
            val receiptsPerWeek = 6
            val linesPerReceipt = 40
            val nReceipts = cfg.years * 52 * receiptsPerWeek
            val nb = nReceipts * linesPerReceipt
            val bProduct = IntArray(nb); val bQty = IntArray(nb); val bInit = IntArray(nb)
            val bCost = LongArray(nb); val bExpiry = LongArray(nb); val bSupplier = IntArray(nb)
            val bReceipt = IntArray(nb); val bTime = LongArray(nb)
            val rTime = LongArray(nReceipts); val rSupplier = IntArray(nReceipts)
            val productBatches = Array(np) { ArrayList<Int>() }
            for (r in 0 until nReceipts) {
                val t = start + (r / receiptsPerWeek) * 7 * DAY + (r % receiptsPerWeek) * DAY + 9 * DateUtils.HOUR
                rTime[r] = t; rSupplier[r] = 1 + rnd.nextInt(cfg.suppliers)
                for (l in 0 until linesPerReceipt) {
                    val b = r * linesPerReceipt + l
                    val p = rnd.nextInt(np)
                    bProduct[b] = p; bInit[b] = 5 + rnd.nextInt(26); bReceipt[b] = r; bTime[b] = t
                    bCost[b] = (pCost[p] * (0.92 + rnd.nextDouble() * 0.16) / 1000).toLong() * 1000
                    bExpiry[b] = if (pTrack[p]) t + (365 + rnd.nextInt(735)) * DAY else 0L
                    bSupplier[b] = rSupplier[r]
                    productBatches[p].add(b)
                }
            }
            // Tồn kho hiện tại: phân bổ vào 10% lô gần đây nhất; một số lô cận date / hết hạn
            val recentFrom = (nb * 0.9).toInt()
            var left = minOf(cfg.stockUnits, (recentFrom until nb).sumOf { bInit[it] })
            while (left > 0) {
                val b = recentFrom + rnd.nextInt(nb - recentFrom)
                val add = minOf(left, 1 + rnd.nextInt(4), bInit[b] - bQty[b])   // không vượt số đã nhập
                if (add <= 0) continue
                bQty[b] += add; left -= add
            }
            repeat(minOf(120, nb / 10)) {
                val b = recentFrom + rnd.nextInt(nb - recentFrom)
                if (bExpiry[b] != 0L) {
                    bExpiry[b] = DateUtils.startOfDay(now) + (rnd.nextInt(120) - 30) * DAY
                    if (bQty[b] == 0) bQty[b] = minOf(bInit[b], 1 + rnd.nextInt(3))
                }
            }

            // Chuỗi dùng lại nhiều lần: tạo sẵn một lần
            val supplierNames = Array(cfg.suppliers + 1) { tr("Nhà cung cấp %s", it) }
            val lotNames = Array(nb) { "L%06d".format(it + 1) }
            val receiptIds = LongArray(nReceipts)
            val batchIds = LongArray(nb)
            db.tx {
                val rs = db.compileStatement(
                    "INSERT INTO purchase_receipts (code, supplierId, supplierName, userId, userName, total, note, createdAt) VALUES (?,?,?,1,'Quản trị viên',?,'',?)"
                )
                val seq = HashMap<String, Int>()
                for (r in 0 until nReceipts) {
                    var total = 0L
                    for (l in 0 until linesPerReceipt) { val b = r * linesPerReceipt + l; total += bCost[b] * bInit[b] }
                    val day = dayFmt.format(Date(rTime[r])); val n = (seq[day] ?: 0) + 1; seq[day] = n
                    rs.bindString(1, "PN%s-%03d".format(day, n)); rs.bindLong(2, rSupplier[r].toLong())
                    rs.bindString(3, supplierNames[rSupplier[r]]); rs.bindLong(4, total); rs.bindLong(5, rTime[r])
                    receiptIds[r] = rs.executeInsert(); rs.clearBindings()
                }
            }
            onProgress(0.12f, tr("Ghi %s lô hàng...", nb))
            val codes = Array(nReceipts) { "" }
            db.query("SELECT id, code FROM purchase_receipts").use { cur ->
                val map = HashMap<Long, String>()
                while (cur.moveToNext()) map[cur.getLong(0)] = cur.getString(1)
                for (r in 0 until nReceipts) codes[r] = map[receiptIds[r]] ?: ""
            }
            db.tx {
                val pi = db.compileStatement(
                    "INSERT INTO purchase_items (receiptId, productId, productName, quantity, unitCost, lotNumber, expiryDate, manufactureDate) VALUES (?,?,?,?,?,?,?,NULL)"
                )
                val bs = db.compileStatement(
                    "INSERT INTO batches (productId, lotNumber, expiryDate, manufactureDate, quantity, initialQuantity, costPrice, receiptId, receiptCode, supplierId, supplierName, createdAt) " +
                        "VALUES (?,?,?,NULL,?,?,?,?,?,?,?,?)"
                )
                for (b in 0 until nb) {
                    val p = bProduct[b]; val lot = lotNames[b]; val r = bReceipt[b]
                    pi.bindLong(1, receiptIds[r]); pi.bindLong(2, p + 1L); pi.bindString(3, pName[p]); pi.bindLong(4, bInit[b].toLong())
                    pi.bindLong(5, bCost[b]); pi.bindString(6, lot)
                    if (bExpiry[b] != 0L) pi.bindLong(7, bExpiry[b]) else pi.bindNull(7)
                    pi.executeInsert(); pi.clearBindings()

                    bs.bindLong(1, p + 1L); bs.bindString(2, lot)
                    if (bExpiry[b] != 0L) bs.bindLong(3, bExpiry[b]) else bs.bindNull(3)
                    bs.bindLong(4, bQty[b].toLong()); bs.bindLong(5, bInit[b].toLong()); bs.bindLong(6, bCost[b])
                    bs.bindLong(7, receiptIds[r]); bs.bindString(8, codes[r]); bs.bindLong(9, bSupplier[b].toLong())
                    bs.bindString(10, supplierNames[bSupplier[b]]); bs.bindLong(11, bTime[b])
                    batchIds[b] = bs.executeInsert(); bs.clearBindings()
                }
                // Tồn kho sản phẩm = tổng các lô
                val stock = IntArray(np)
                for (b in 0 until nb) stock[bProduct[b]] += bQty[b]
                val up = db.compileStatement("UPDATE products SET stock = ? WHERE id = ?")
                for (p in 0 until np) if (stock[p] > 0) {
                    up.bindLong(1, stock[p].toLong()); up.bindLong(2, p + 1L); up.executeUpdateDelete(); up.clearBindings()
                }
            }

            // ---------- 5. Hóa đơn ----------
            val methods = PaymentMethod.all
            val totalDays = (cfg.years * 365L).coerceAtLeast(1)
            val chunk = 5000
            val orderSt = db.compileStatement(
                "INSERT INTO orders (code, customerId, customerName, customerPhone, userId, userName, subtotal, discount, pointsUsed, pointsEarned, " +
                    "total, totalCost, paymentMethod, amountPaid, status, note, createdAt) VALUES (?,?,?,?,2,'Trần Thu Hương',?,?,0,?,?,?,?,?,?,'',?)"
            )
            val itemSt = db.compileStatement(
                "INSERT INTO order_items (orderId, productId, productName, quantity, unitPrice, unitCost, batchId, lotNumber, expiryDate, discountShare, supplierId, supplierName) " +
                    "VALUES (?,?,?,?,?,?,?,?,?,?,?,?)"
            )
            val lineP = IntArray(5); val lineB = IntArray(5); val lineQ = IntArray(5); val lineShare = LongArray(5)
            var seqDay = ""; var seq = 0
            var done = 0
            while (done < cfg.orders) {
                val end = minOf(cfg.orders, done + chunk)
                db.tx {
                    for (i in done until end) {
                        val dayIdx = (i.toLong() * totalDays / cfg.orders)
                        val t = start + dayIdx * DAY + 8 * DateUtils.HOUR + rnd.nextLong(13 * DateUtils.HOUR)
                        val n = when (rnd.nextInt(100)) { in 0..39 -> 1; in 40..69 -> 2; in 70..84 -> 3; in 85..94 -> 4; else -> 5 }
                        var subtotal = 0L; var cost = 0L
                        for (k in 0 until n) {
                            var p = rnd.nextInt(np)
                            if (productBatches[p].isEmpty()) p = bProduct[rnd.nextInt(nb)]
                            val list = productBatches[p]
                            var b = list[rnd.nextInt(list.size)]
                            if (bTime[b] > t) b = list[0]
                            val q = when (rnd.nextInt(6)) { 0, 1, 2 -> 1; 3, 4 -> 2; else -> 3 }
                            lineP[k] = p; lineB[k] = b; lineQ[k] = q
                            subtotal += pPrice[p] * q; cost += bCost[b] * q
                        }
                        val discount = if (rnd.nextInt(100) < 15) subtotal / 10 / 1000 * 1000 else 0L
                        val total = subtotal - discount
                        // Phân bổ giảm giá theo tỷ lệ tiền hàng
                        var used = 0L; var largest = 0
                        for (k in 0 until n) {
                            val amt = pPrice[lineP[k]] * lineQ[k]
                            lineShare[k] = if (subtotal > 0) amt * discount / subtotal else 0L
                            used += lineShare[k]
                            if (amt > pPrice[lineP[largest]] * lineQ[largest]) largest = k
                        }
                        lineShare[largest] += discount - used

                        val day = dayFmt.format(Date(t))
                        if (day != seqDay) { seqDay = day; seq = 0 }
                        seq++
                        val cus = if (rnd.nextInt(100) < 60) rnd.nextInt(cfg.customers) else -1
                        orderSt.bindString(1, "HD%s-%03d".format(day, seq))
                        if (cus >= 0) {
                            orderSt.bindLong(2, cus + 1L); orderSt.bindString(3, customerName(cus)); orderSt.bindString(4, customerPhone(cus))
                        } else {
                            orderSt.bindNull(2); orderSt.bindString(3, "Khách lẻ"); orderSt.bindString(4, "")
                        }
                        orderSt.bindLong(5, subtotal); orderSt.bindLong(6, discount)
                        orderSt.bindLong(7, if (cus >= 0) total / 100_000 else 0L)
                        orderSt.bindLong(8, total); orderSt.bindLong(9, cost); orderSt.bindString(10, methods[rnd.nextInt(methods.size)])
                        orderSt.bindLong(11, total); orderSt.bindString(12, if (rnd.nextInt(100) == 0) OrderStatus.CANCELLED else OrderStatus.COMPLETED)
                        orderSt.bindLong(13, t)
                        val orderId = orderSt.executeInsert(); orderSt.clearBindings()

                        for (k in 0 until n) {
                            val p = lineP[k]; val b = lineB[k]
                            itemSt.bindLong(1, orderId); itemSt.bindLong(2, p + 1L); itemSt.bindString(3, pName[p])
                            itemSt.bindLong(4, lineQ[k].toLong()); itemSt.bindLong(5, pPrice[p]); itemSt.bindLong(6, bCost[b])
                            itemSt.bindLong(7, batchIds[b]); itemSt.bindString(8, lotNames[b])
                            if (bExpiry[b] != 0L) itemSt.bindLong(9, bExpiry[b]) else itemSt.bindNull(9)
                            itemSt.bindLong(10, lineShare[k]); itemSt.bindLong(11, bSupplier[b].toLong())
                            itemSt.bindString(12, supplierNames[bSupplier[b]])
                            itemSt.executeInsert(); itemSt.clearBindings()
                        }
                    }
                }
                done = end
                onProgress(0.15f + 0.8f * done / cfg.orders, tr("Đã tạo %s / %s hóa đơn", done, cfg.orders))
            }

            onProgress(0.97f, tr("Tối ưu database..."))
            db.execSQL("ANALYZE")
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            onProgress(1f, tr("Hoàn tất"))
        } finally {
            room.close()
        }
    }

    /** Các bảng sao chép khi nhập database từ máy tính (theo thứ tự) */
    private val importTables = listOf(
        "users", "categories", "suppliers", "customers", "products", "batches",
        "purchase_receipts", "purchase_items", "orders", "order_items"
    )

    /**
     * Nhập database tạo trên máy tính (tools/benchmark/tao_du_lieu.py) vào database demo của ứng dụng.
     * Database demo được Room tạo đúng cấu trúc, sau đó dữ liệu được chép từng bảng bằng ATTACH + INSERT...SELECT
     * (chỉ chép các cột có ở cả hai bên) nên không phụ thuộc phiên bản file nguồn.
     */
    suspend fun importDatabase(context: Context, uri: Uri, onProgress: (Float, String) -> Unit) = withContext(Dispatchers.IO) {
        onProgress(0.02f, tr("Đang chép file vào máy..."))
        val src = java.io.File(context.cacheDir, "import_source.db")
        val input = context.contentResolver.openInputStream(uri) ?: error(tr("Không mở được file"))
        input.use { inp -> src.outputStream().use { inp.copyTo(it, 256 * 1024) } }
        try {
            // Kiểm tra file nguồn
            onProgress(0.15f, tr("Đang kiểm tra file..."))
            val srcDb = try {
                SQLiteDatabase.openDatabase(src.path, null, SQLiteDatabase.OPEN_READONLY)
            } catch (e: Exception) {
                error(tr("File không phải database SQLite hợp lệ"))
            }
            val srcTables = HashSet<String>()
            srcDb.use { d ->
                d.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                    while (c.moveToNext()) srcTables += c.getString(0)
                }
            }
            check("products" in srcTables && "orders" in srcTables && "order_items" in srcTables) {
                tr("File không có dữ liệu BeautyStore (thiếu bảng products / orders / order_items)")
            }

            context.deleteDatabase(AppDatabase.DEMO_DB)
            val room = AppDatabase.create(context, AppDatabase.DEMO_DB)
            try {
                val db = room.openHelper.writableDatabase
                db.execSQL("ATTACH DATABASE ? AS src", arrayOf<Any>(src.path))
                try {
                    val tables = importTables.filter { it in srcTables }
                    db.beginTransaction()
                    try {
                        tables.forEachIndexed { i, t ->
                            onProgress(0.2f + 0.7f * i / tables.size, tr("Đang chép bảng %s...", t))
                            val mainCols = columns(db, "main", t)
                            val cols = columns(db, "src", t).filter { it in mainCols }
                            if (cols.isNotEmpty()) {
                                val list = cols.joinToString(", ") { "`$it`" }
                                db.execSQL("INSERT INTO main.`$t` ($list) SELECT $list FROM src.`$t`")
                            }
                        }
                        // Bảo đảm đăng nhập được: chưa có quản trị viên thì tạo admin / admin123
                        val hasAdmin = db.query("SELECT COUNT(*) FROM users WHERE role = 'ADMIN' AND active = 1").use { c ->
                            c.moveToFirst() && c.getInt(0) > 0
                        }
                        if (!hasAdmin) {
                            db.execSQL(
                                "INSERT OR REPLACE INTO users (username, passwordHash, fullName, role, active) VALUES ('admin', ?, 'Quản trị viên', 'ADMIN', 1)",
                                arrayOf<Any>(StoreRepository.hash("admin123"))
                            )
                        }
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                } finally {
                    db.execSQL("DETACH DATABASE src")
                }
                onProgress(0.95f, tr("Tối ưu database..."))
                db.execSQL("ANALYZE")
                db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
                onProgress(1f, tr("Hoàn tất"))
            } finally {
                room.close()
            }
        } finally {
            src.delete()
        }
    }

    private fun columns(db: SupportSQLiteDatabase, schema: String, table: String): List<String> =
        db.query("PRAGMA $schema.table_info(`$table`)").use { c ->
            val nameIdx = c.getColumnIndex("name")
            val out = ArrayList<String>()
            while (c.moveToNext()) out += c.getString(nameIdx)
            out
        }
}
