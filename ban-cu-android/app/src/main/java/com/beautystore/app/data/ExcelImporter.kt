package com.beautystore.app.data

import androidx.room.withTransaction
import com.beautystore.app.i18n.tr
import com.beautystore.app.util.DateUtils
import com.beautystore.app.util.ImportParse
import com.beautystore.app.util.SpreadsheetReader
import com.beautystore.app.util.date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class ImportType(val label: String, val templateAsset: String, val templateName: String) {
    PRODUCTS("Hàng hóa", "import_templates/mau_hang_hoa.xlsx", "BeautyStore_mau_hang_hoa.xlsx"),
    SUPPLIERS("Nhà cung cấp", "import_templates/mau_nha_cung_cap.xlsx", "BeautyStore_mau_nha_cung_cap.xlsx"),
    CUSTOMERS("Khách hàng", "import_templates/mau_khach_hang.xlsx", "BeautyStore_mau_khach_hang.xlsx"),
    ORDERS("Hóa đơn", "import_templates/mau_hoa_don.xlsx", "BeautyStore_mau_hoa_don.xlsx")
}

/** Một cột trong file nhập. [aliases]: các cách đặt tên cột được chấp nhận (đã chuẩn hóa không dấu) */
data class ImportColumn(val field: String, val title: String, val required: Boolean, val aliases: List<String>, val hint: String)

data class ImportIssue(val row: Int, val message: String, val warning: Boolean = false)

data class ImportOptions(
    val updateExisting: Boolean = true,
    val orderDeductStock: Boolean = true,
    val createCustomers: Boolean = true
)

/** Kết quả kiểm tra file, chờ xác nhận */
class ImportPlan(
    val type: ImportType,
    val fileName: String,
    val dataRows: Int,
    val createCount: Int,
    val updateCount: Int,
    val skipCount: Int,
    val issues: List<ImportIssue>,
    val totalIssues: Int,
    val summary: List<Pair<String, String>>,
    internal val payload: List<Any>
) {
    val readyCount: Int get() = createCount + updateCount
    val errorCount: Int get() = issues.count { !it.warning }
}

data class ImportResult(
    val created: Int,
    val updated: Int,
    val skipped: Int,
    val failed: Int,
    val issues: List<ImportIssue>,
    val seconds: Double
)

/**
 * Nhập dữ liệu từ Excel / CSV:
 * 1. [plan]: đọc file, nhận diện cột theo tiêu đề, kiểm tra từng dòng, đối chiếu dữ liệu đang có
 * 2. [apply]: ghi vào database. Hóa đơn dùng chung lõi tạo đơn với bán hàng tại quầy
 *    nên tồn kho (theo lô), giá vốn, giảm giá, điểm khách hàng luôn được đồng bộ đúng.
 */
class ExcelImporter(private val repo: StoreRepository, private val db: AppDatabase) {

    companion object {
        private const val MAX_ISSUES = 500

        val columns: Map<ImportType, List<ImportColumn>> = mapOf(
            ImportType.PRODUCTS to listOf(
                ImportColumn("sku", "Mã SKU", true, listOf("masku", "sku", "mahang", "mahanghoa", "masp", "masanpham"), "Mã riêng của sản phẩm, dùng để nhận biết khi nhập lại"),
                ImportColumn("name", "Tên sản phẩm", true, listOf("tensanpham", "tenhang", "tenhanghoa", "ten", "tensp"), ""),
                ImportColumn("brand", "Thương hiệu", false, listOf("thuonghieu", "nhanhieu", "hang", "brand"), ""),
                ImportColumn("origin", "Xuất xứ", false, listOf("xuatxu", "nuocsanxuat", "origin"), ""),
                ImportColumn("category", "Danh mục", false, listOf("danhmuc", "nhomhang", "loaihang", "loai", "category"), "Chưa có sẽ tự tạo"),
                ImportColumn("variant", "Dung tích / màu", false, listOf("dungtichmau", "dungtich", "mau", "quycach", "phienban", "variant"), "VD: 50ml, Màu 06"),
                ImportColumn("unit", "Đơn vị tính", false, listOf("donvitinh", "dvt", "donvi", "unit"), "Chai, Tuýp, Hộp..."),
                ImportColumn("barcode", "Mã vạch", false, listOf("mavach", "barcode", "ean"), "Nên định dạng ô là Văn bản (Text)"),
                ImportColumn("cost", "Giá vốn", false, listOf("giavon", "gianhap", "cost"), "Bắt buộc nếu có số lượng nhập kho"),
                ImportColumn("price", "Giá bán", true, listOf("giaban", "gia", "price"), ""),
                ImportColumn("minStock", "Tồn tối thiểu", false, listOf("tontoithieu", "nguongcanhbao", "minstock"), "Ngưỡng cảnh báo sắp hết hàng"),
                ImportColumn("trackExpiry", "Quản lý HSD", false, listOf("quanlyhsd", "quanlyhansudung", "cohsd"), "Có / Không (mặc định Có, trừ dụng cụ)"),
                ImportColumn("active", "Đang kinh doanh", false, listOf("dangkinhdoanh", "kinhdoanh", "active"), "Có / Không (mặc định Có)"),
                ImportColumn("description", "Mô tả", false, listOf("mota", "description"), ""),
                ImportColumn("qty", "Số lượng nhập kho", false, listOf("soluongnhapkho", "soluongnhap", "tondauky", "tonkho", "soluong"), "Để trống nếu chỉ khai báo sản phẩm"),
                ImportColumn("supplier", "Nhà cung cấp", false, listOf("nhacungcap", "ncc", "tennhacungcap"), "Của lô nhập kho; chưa có sẽ tự tạo"),
                ImportColumn("lot", "Số lô", false, listOf("solo", "lot"), ""),
                ImportColumn("expiry", "Hạn sử dụng", false, listOf("hansudung", "hsd", "ngayhethan"), "dd/mm/yyyy - bắt buộc nếu nhập kho hàng có HSD"),
                ImportColumn("mfg", "Ngày sản xuất", false, listOf("ngaysanxuat", "nsx"), "dd/mm/yyyy"),
                ImportColumn(
                    "imageUrl", "Ảnh (đường dẫn)", false,
                    listOf("anhduongdan", "anh", "hinhanh", "anhsanpham", "linkanh", "duongdananh", "urlanh", "image", "imageurl", "hinh"),
                    "Link ảnh bắt đầu bằng https://"
                )
            ),
            ImportType.SUPPLIERS to listOf(
                ImportColumn("name", "Tên nhà cung cấp", true, listOf("tennhacungcap", "nhacungcap", "tenncc", "ncc", "ten"), "Dùng để nhận biết khi nhập lại"),
                ImportColumn("phone", "Điện thoại", false, listOf("dienthoai", "sodienthoai", "sdt"), ""),
                ImportColumn("address", "Địa chỉ", false, listOf("diachi"), ""),
                ImportColumn("note", "Ghi chú", false, listOf("ghichu", "mathangcungcap"), "")
            ),
            ImportType.CUSTOMERS to listOf(
                ImportColumn("name", "Họ tên", true, listOf("hoten", "tenkhachhang", "tenkhach", "khachhang", "ten"), ""),
                ImportColumn("phone", "Số điện thoại", true, listOf("sodienthoai", "sdt", "dienthoai"), "Dùng để nhận biết khi nhập lại"),
                ImportColumn("address", "Địa chỉ", false, listOf("diachi"), ""),
                ImportColumn("points", "Điểm tích lũy", false, listOf("diemtichluy", "diem", "points"), "Để trống: giữ nguyên điểm hiện có"),
                ImportColumn("birthday", "Ngày sinh", false, listOf("ngaysinh", "sinhnhat", "birthday", "dob"), "dd/mm/yyyy hoặc dd/mm (không rõ năm)"),
                ImportColumn("gender", "Giới tính", false, listOf("gioitinh", "gender", "sex"), "Nữ / Nam / Khác")
            ),
            ImportType.ORDERS to listOf(
                ImportColumn("code", "Mã hóa đơn", true, listOf("mahoadon", "sohoadon", "mahd", "madon", "sohd"), "Các dòng cùng mã gộp thành 1 hóa đơn"),
                ImportColumn("date", "Ngày bán", true, listOf("ngayban", "ngay", "ngaygio", "thoigian", "ngayhoadon"), "dd/mm/yyyy hoặc dd/mm/yyyy hh:mm"),
                ImportColumn("sku", "Mã SKU", true, listOf("masku", "sku", "mahang", "masp", "mavach", "barcode"), "Mã SKU hoặc mã vạch của sản phẩm đã có"),
                ImportColumn("qty", "Số lượng", true, listOf("soluong", "sl"), ""),
                ImportColumn("price", "Đơn giá", false, listOf("dongia", "giaban", "gia"), "Để trống: dùng giá bán hiện tại"),
                ImportColumn("customerPhone", "SĐT khách", false, listOf("sdtkhach", "sodienthoaikhach", "sodienthoai", "sdt", "dienthoai"), "Để trống: khách lẻ"),
                ImportColumn("customerName", "Tên khách", false, listOf("tenkhach", "tenkhachhang", "khachhang", "hoten"), ""),
                ImportColumn("discount", "Giảm giá", false, listOf("giamgia", "chietkhau", "giamgiahoadon"), "Giảm giá cả hóa đơn, ghi ở dòng đầu"),
                ImportColumn("method", "Thanh toán", false, listOf("thanhtoan", "phuongthucthanhtoan", "hinhthucthanhtoan", "hinhthuc"), "Tiền mặt / Chuyển khoản / Quẹt thẻ / Ví điện tử"),
                ImportColumn("note", "Ghi chú", false, listOf("ghichu"), "")
            )
        )
    }

    // ---------------- Dòng dữ liệu đã kiểm tra ----------------

    private class ProductRow(
        val row: Int, val sku: String, val name: String, val brand: String?, val origin: String?, val category: String?,
        val variant: String?, val unit: String?, val barcode: String?, val cost: Long?, val price: Long?, val minStock: Int?,
        val trackExpiry: Boolean, val active: Boolean?, val description: String?, val qty: Int,
        val supplier: String?, val lot: String, val expiry: Long?, val mfg: Long?, val existing: Product?,
        val imageUrl: String? = null
    )

    private class SupplierRow(val row: Int, val name: String, val phone: String?, val address: String?, val note: String?, val existing: Supplier?)

    private class CustomerRow(
        val row: Int, val name: String, val phone: String, val address: String?, val points: Int?, val existing: Customer?,
        val birthday: String? = null, val gender: String? = null
    )

    private class OrderLineRow(val row: Int, val product: Product, val qty: Int, val price: Long?)

    private class OrderGroup(
        val code: String, val firstRow: Int, val date: Long, val phone: String, val customerName: String,
        val discount: Long, val method: String, val note: String, val lines: List<OrderLineRow>
    )

    // ---------------- Đọc file ----------------

    /** Bảng đã đọc: tiêu đề -> vị trí cột, các dòng dữ liệu kèm số dòng Excel */
    private class Table(val index: Map<String, Int>, val rows: List<Pair<Int, Array<String>>>)

    private fun readTable(file: File, type: ImportType, issues: MutableList<ImportIssue>): Table? {
        val raw = try {
            SpreadsheetReader.read(file)
        } catch (e: Exception) {
            if (e.message == "TOO_MANY_ROWS") error(tr("File quá lớn (trên %s dòng). Hãy chia thành nhiều file nhỏ hơn.", "%,d".format(SpreadsheetReader.MAX_ROWS)))
            error(tr("Không đọc được file. Hãy lưu dưới dạng .xlsx hoặc .csv (UTF-8). Chi tiết: %s", e.message ?: ""))
        }
        val cols = columns.getValue(type)
        // Tìm dòng tiêu đề trong 10 dòng đầu: dòng khớp nhiều cột nhất
        var bestRow = -1
        var bestIndex = emptyMap<String, Int>()
        for (r in 0 until minOf(10, raw.size)) {
            val idx = matchHeader(raw[r], cols)
            if (idx.size > bestIndex.size) { bestIndex = idx; bestRow = r }
        }
        val missing = cols.filter { it.required && it.field !in bestIndex }
        if (bestRow < 0 || missing.isNotEmpty()) {
            issues += ImportIssue(0, tr("Thiếu cột bắt buộc: %s. Hãy dùng file mẫu của ứng dụng.", missing.joinToString(", ") { tr(it.title) }))
            return null
        }
        val rows = ArrayList<Pair<Int, Array<String>>>()
        for (r in bestRow + 1 until raw.size) {
            val cells = raw[r]
            if (cells.all { it.isBlank() }) continue
            rows += (r + 1) to cells
        }
        return Table(bestIndex, rows)
    }

    private fun matchHeader(cells: Array<String>, cols: List<ImportColumn>): Map<String, Int> {
        val keys = cells.map { ImportParse.key(it) }
        val out = HashMap<String, Int>()
        for (c in cols) {
            val names = c.aliases + ImportParse.key(c.title)
            val i = keys.indexOfFirst { k -> k.isNotEmpty() && k in names && k !in out.values.map { keys[it] } }
            if (i >= 0) out[c.field] = i
        }
        return out
    }

    private fun Table.cell(cells: Array<String>, field: String): String {
        val i = index[field] ?: return ""
        return if (i < cells.size) cells[i].trim() else ""
    }

    private fun ImportType.newIssues() = ArrayList<ImportIssue>()

    // ---------------- 1. KIỂM TRA & LẬP KẾ HOẠCH ----------------

    suspend fun plan(type: ImportType, file: File, fileName: String, options: ImportOptions): ImportPlan = withContext(Dispatchers.IO) {
        val issues = type.newIssues()
        val table = readTable(file, type, issues)
            ?: return@withContext ImportPlan(type, fileName, 0, 0, 0, 0, issues, issues.size, emptyList(), emptyList())
        when (type) {
            ImportType.PRODUCTS -> planProducts(table, fileName, options, issues)
            ImportType.SUPPLIERS -> planSuppliers(table, fileName, options, issues)
            ImportType.CUSTOMERS -> planCustomers(table, fileName, options, issues)
            ImportType.ORDERS -> planOrders(table, fileName, options, issues)
        }
    }

    private fun finish(
        type: ImportType, fileName: String, rows: Int, create: Int, update: Int, skip: Int,
        issues: List<ImportIssue>, summary: List<Pair<String, String>>, payload: List<Any>
    ) = ImportPlan(type, fileName, rows, create, update, skip, issues.take(MAX_ISSUES), issues.size, summary, payload)

    private suspend fun planProducts(t: Table, fileName: String, o: ImportOptions, issues: MutableList<ImportIssue>): ImportPlan {
        val today = DateUtils.startOfDay(System.currentTimeMillis())
        val all = repo.productDao.getAll()
        val bySku = all.associateBy { it.sku.uppercase() }
        val barcodeOwner = all.filter { it.barcode.isNotBlank() }.associate { it.barcode to it.sku.uppercase() }.toMutableMap()
        val seen = HashSet<String>()
        val ok = ArrayList<Any>()
        var create = 0; var update = 0; var skip = 0; var stockUnits = 0L; var stockValue = 0L
        for ((rowNo, c) in t.rows) {
            val sku = t.cell(c, "sku").uppercase()
            if (sku.isEmpty()) { issues += ImportIssue(rowNo, tr("Thiếu mã SKU")); continue }
            if (!seen.add(sku)) { issues += ImportIssue(rowNo, tr("Mã SKU %s bị lặp trong file", sku)); continue }
            val existing = bySku[sku]
            if (existing != null && !o.updateExisting) { skip++; continue }
            val name = t.cell(c, "name")
            if (existing == null && name.isEmpty()) { issues += ImportIssue(rowNo, tr("Thiếu tên sản phẩm")); continue }
            val priceRaw = t.cell(c, "price")
            val price = if (priceRaw.isEmpty()) null else ImportParse.money(priceRaw)
            if (priceRaw.isNotEmpty() && (price == null || price < 0)) { issues += ImportIssue(rowNo, tr("Giá bán không hợp lệ: %s", priceRaw)); continue }
            if (existing == null && (price == null || price <= 0)) { issues += ImportIssue(rowNo, tr("Thiếu giá bán")); continue }
            val costRaw = t.cell(c, "cost")
            val cost = if (costRaw.isEmpty()) null else ImportParse.money(costRaw)
            if (costRaw.isNotEmpty() && (cost == null || cost < 0)) { issues += ImportIssue(rowNo, tr("Giá vốn không hợp lệ: %s", costRaw)); continue }
            val barcode = t.cell(c, "barcode").let { b -> if (b.contains('E') || b.endsWith(".0")) ImportParse.number(b)?.toBigInteger()?.toString() ?: b else b }
            if (barcode.isNotEmpty()) {
                val owner = barcodeOwner[barcode]
                if (owner != null && owner != sku) { issues += ImportIssue(rowNo, tr("Mã vạch %s đã thuộc sản phẩm %s", barcode, owner)); continue }
                barcodeOwner[barcode] = sku
            }
            val category = t.cell(c, "category").ifEmpty { null }
            val trackRaw = t.cell(c, "trackExpiry")
            val track = ImportParse.bool(trackRaw)
                ?: existing?.trackExpiry
                ?: !(category?.let { ImportParse.key(it).contains("dungcu") } ?: false)
            val qtyRaw = t.cell(c, "qty")
            val qty = if (qtyRaw.isEmpty()) 0 else ImportParse.int(qtyRaw) ?: -1
            if (qty < 0) { issues += ImportIssue(rowNo, tr("Số lượng nhập kho không hợp lệ: %s", qtyRaw)); continue }
            val expiryRaw = t.cell(c, "expiry")
            val expiry = if (expiryRaw.isEmpty()) null else ImportParse.date(expiryRaw)
            if (expiryRaw.isNotEmpty() && expiry == null) { issues += ImportIssue(rowNo, tr("Hạn sử dụng không đúng định dạng: %s", expiryRaw)); continue }
            val mfgRaw = t.cell(c, "mfg")
            val mfg = if (mfgRaw.isEmpty()) null else ImportParse.date(mfgRaw)
            if (qty > 0) {
                if ((cost ?: existing?.costPrice ?: 0L) <= 0L) { issues += ImportIssue(rowNo, tr("Có số lượng nhập kho nhưng thiếu giá vốn")); continue }
                if (track && expiry == null) { issues += ImportIssue(rowNo, tr("Hàng quản lý HSD cần cột Hạn sử dụng khi nhập kho")); continue }
                if (track && expiry != null && expiry < today) { issues += ImportIssue(rowNo, tr("Lô hàng đã hết hạn (%s), không thể nhập kho", expiry.date())); continue }
                stockUnits += qty
                stockValue += qty * (cost ?: existing?.costPrice ?: 0L)
            }
            if (existing != null && existing.trackExpiry != track && existing.stock > 0) {
                issues += ImportIssue(rowNo, tr("%s đang có tồn kho nên không đổi được chế độ quản lý HSD", sku), warning = true)
            }
            val imageUrlRaw = t.cell(c, "imageUrl")
            if (imageUrlRaw.isNotEmpty() && !Regex("^https?://\\S+$", RegexOption.IGNORE_CASE).matches(imageUrlRaw)) {
                issues += ImportIssue(rowNo, tr("Đường dẫn ảnh phải bắt đầu bằng http:// hoặc https://")); continue
            }
            ok += ProductRow(
                rowNo, sku, name, t.cell(c, "brand").ifEmpty { null }, t.cell(c, "origin").ifEmpty { null }, category,
                t.cell(c, "variant").ifEmpty { null }, t.cell(c, "unit").ifEmpty { null }, barcode.ifEmpty { null },
                cost, price, t.cell(c, "minStock").let { if (it.isEmpty()) null else ImportParse.int(it) },
                track, ImportParse.bool(t.cell(c, "active")), t.cell(c, "description").ifEmpty { null }, qty,
                t.cell(c, "supplier").ifEmpty { null }, t.cell(c, "lot").uppercase(), expiry, mfg, existing,
                t.cell(c, "imageUrl").ifEmpty { null }
            )
            if (existing == null) create++ else update++
        }
        val summary = listOf(
            tr("Sản phẩm mới") to "$create",
            tr("Sản phẩm cập nhật (theo SKU)") to "$update",
            tr("Số lượng nhập kho") to "%,d".format(stockUnits),
            tr("Giá trị nhập kho") to "%,d".format(stockValue)
        )
        return finish(ImportType.PRODUCTS, fileName, t.rows.size, create, update, skip, issues, summary, ok)
    }

    private suspend fun planSuppliers(t: Table, fileName: String, o: ImportOptions, issues: MutableList<ImportIssue>): ImportPlan {
        val byName = repo.supplierDao.getAll().associateBy { ImportParse.key(it.name) }
        val seen = HashSet<String>()
        val ok = ArrayList<Any>()
        var create = 0; var update = 0; var skip = 0
        for ((rowNo, c) in t.rows) {
            val name = t.cell(c, "name")
            if (name.isEmpty()) { issues += ImportIssue(rowNo, tr("Thiếu tên nhà cung cấp")); continue }
            val k = ImportParse.key(name)
            if (!seen.add(k)) { issues += ImportIssue(rowNo, tr("Nhà cung cấp %s bị lặp trong file", name)); continue }
            val existing = byName[k]
            if (existing != null && !o.updateExisting) { skip++; continue }
            val phoneRaw = t.cell(c, "phone")
            ok += SupplierRow(rowNo, name, if (phoneRaw.isEmpty()) null else ImportParse.phone(phoneRaw).ifEmpty { phoneRaw },
                t.cell(c, "address").ifEmpty { null }, t.cell(c, "note").ifEmpty { null }, existing)
            if (existing == null) create++ else update++
        }
        val summary = listOf(tr("Nhà cung cấp mới") to "$create", tr("Cập nhật (theo tên)") to "$update")
        return finish(ImportType.SUPPLIERS, fileName, t.rows.size, create, update, skip, issues, summary, ok)
    }

    private suspend fun planCustomers(t: Table, fileName: String, o: ImportOptions, issues: MutableList<ImportIssue>): ImportPlan {
        val byPhone = repo.customerDao.getAll().associateBy { it.phone }
        val seen = HashSet<String>()
        val ok = ArrayList<Any>()
        var create = 0; var update = 0; var skip = 0
        for ((rowNo, c) in t.rows) {
            val phoneRaw = t.cell(c, "phone")
            val phone = ImportParse.phone(phoneRaw)
            if (phone.length !in 10..11) { issues += ImportIssue(rowNo, tr("Số điện thoại không hợp lệ: %s", phoneRaw.ifEmpty { tr("(trống)") })); continue }
            if (!seen.add(phone)) { issues += ImportIssue(rowNo, tr("Số điện thoại %s bị lặp trong file", phone)); continue }
            val existing = byPhone[phone]
            if (existing != null && !o.updateExisting) { skip++; continue }
            val name = t.cell(c, "name")
            if (existing == null && name.isEmpty()) { issues += ImportIssue(rowNo, tr("Thiếu họ tên khách hàng")); continue }
            val pointsRaw = t.cell(c, "points")
            val points = if (pointsRaw.isEmpty()) null else ImportParse.int(pointsRaw)
            if (pointsRaw.isNotEmpty() && (points == null || points < 0)) { issues += ImportIssue(rowNo, tr("Điểm tích lũy không hợp lệ: %s", pointsRaw)); continue }
            // Ngày sinh: chữ (14/03/1995, 14/03) hoặc ô ngày của Excel (số)
            val bRaw = t.cell(c, "birthday")
            val birthday = when {
                bRaw.isEmpty() -> null
                bRaw.all { it.isDigit() || it == '.' } && bRaw.length >= 4 && !bRaw.contains('/') ->
                    ImportParse.date(bRaw)?.let { ms ->
                        java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
                    }
                else -> Birthday.parse(bRaw)
            }
            if (bRaw.isNotEmpty() && birthday == null) { issues += ImportIssue(rowNo, tr("Ngày sinh không hợp lệ: %s", bRaw)); continue }
            val gRaw = t.cell(c, "gender")
            val gender = if (gRaw.isEmpty()) null else Gender.parse(gRaw)
            ok += CustomerRow(rowNo, name, phone, t.cell(c, "address").ifEmpty { null }, points, existing, birthday, gender)
            if (existing == null) create++ else update++
        }
        val summary = listOf(tr("Khách hàng mới") to "$create", tr("Cập nhật (theo SĐT)") to "$update")
        return finish(ImportType.CUSTOMERS, fileName, t.rows.size, create, update, skip, issues, summary, ok)
    }

    private fun paymentMethod(raw: String): String {
        val k = ImportParse.key(raw)
        return when {
            k.isEmpty() -> PaymentMethod.CASH
            k.contains("tienmat") || k == "tm" || k == "cash" -> PaymentMethod.CASH
            k.contains("chuyenkhoan") || k == "ck" || k.contains("bank") || k.contains("transfer") -> PaymentMethod.TRANSFER
            k.contains("the") || k.contains("card") || k.contains("pos") -> PaymentMethod.CARD
            k.contains("vi") || k.contains("momo") || k.contains("zalopay") || k.contains("vnpay") || k.contains("shopeepay") -> PaymentMethod.EWALLET
            else -> raw.trim()
        }
    }

    private suspend fun planOrders(t: Table, fileName: String, o: ImportOptions, issues: MutableList<ImportIssue>): ImportPlan {
        val products = repo.productDao.getAll()
        val bySku = products.associateBy { it.sku.uppercase() }
        val byBarcode = products.filter { it.barcode.isNotBlank() }.associateBy { it.barcode }
        // Gom các dòng theo mã hóa đơn (giữ thứ tự xuất hiện)
        val groups = LinkedHashMap<String, MutableList<Pair<Int, Array<String>>>>()
        for ((rowNo, c) in t.rows) {
            val code = t.cell(c, "code")
            if (code.isEmpty()) { issues += ImportIssue(rowNo, tr("Thiếu mã hóa đơn")); continue }
            groups.getOrPut(code) { ArrayList() } += rowNo to c
        }
        // Mã đã có trong hệ thống -> bỏ qua (nhập lại file cũ không bị trùng)
        val existingCodes = HashSet<String>()
        groups.keys.chunked(500).forEach { existingCodes += repo.orderDao.existingCodes(it) }

        val ok = ArrayList<Any>()
        var skip = 0; var lineCount = 0; var amount = 0L
        val newPhones = HashSet<String>()
        val knownPhones = repo.customerDao.getAll().map { it.phone }.toHashSet()
        for ((code, rows) in groups) {
            val firstRow = rows.first().first
            if (code in existingCodes) {
                skip++
                issues += ImportIssue(firstRow, tr("Hóa đơn %s đã có trong hệ thống, bỏ qua", code), warning = true)
                continue
            }
            var bad = false
            val lines = ArrayList<OrderLineRow>()
            var date: Long? = null; var phone = ""; var cusName = ""; var discount = 0L; var method = ""; var note = ""
            for ((rowNo, c) in rows) {
                val ref = t.cell(c, "sku").let { s -> if (s.contains('E') || s.endsWith(".0")) ImportParse.number(s)?.toBigInteger()?.toString() ?: s else s }
                val p = bySku[ref.uppercase()] ?: byBarcode[ref]
                if (p == null) { issues += ImportIssue(rowNo, tr("Không tìm thấy sản phẩm có mã %s (hãy nhập hàng hóa trước)", ref.ifEmpty { tr("(trống)") })); bad = true; continue }
                val qtyRaw = t.cell(c, "qty")
                val qty = ImportParse.int(qtyRaw)
                if (qty == null || qty <= 0) { issues += ImportIssue(rowNo, tr("Số lượng không hợp lệ: %s", qtyRaw.ifEmpty { tr("(trống)") })); bad = true; continue }
                val priceRaw = t.cell(c, "price")
                val price = if (priceRaw.isEmpty()) null else ImportParse.money(priceRaw)
                if (priceRaw.isNotEmpty() && (price == null || price < 0)) { issues += ImportIssue(rowNo, tr("Đơn giá không hợp lệ: %s", priceRaw)); bad = true; continue }
                lines += OrderLineRow(rowNo, p, qty, price)
                if (date == null) {
                    val dRaw = t.cell(c, "date")
                    if (dRaw.isNotEmpty()) {
                        date = ImportParse.date(dRaw)
                        if (date == null) { issues += ImportIssue(rowNo, tr("Ngày bán không đúng định dạng: %s", dRaw)); bad = true }
                    }
                }
                if (phone.isEmpty()) phone = t.cell(c, "customerPhone").let { if (it.isEmpty()) "" else ImportParse.phone(it) }
                if (cusName.isEmpty()) cusName = t.cell(c, "customerName")
                t.cell(c, "discount").takeIf { it.isNotEmpty() }?.let { d -> ImportParse.money(d)?.let { discount = maxOf(discount, it) } }
                if (method.isEmpty()) method = t.cell(c, "method")
                if (note.isEmpty()) note = t.cell(c, "note")
            }
            if (bad) continue
            if (date == null) { issues += ImportIssue(firstRow, tr("Hóa đơn %s thiếu ngày bán", code)); continue }
            if (phone.isNotEmpty() && phone.length !in 10..11) {
                issues += ImportIssue(firstRow, tr("SĐT khách không hợp lệ ở hóa đơn %s, sẽ ghi là khách lẻ", code), warning = true)
                phone = ""
            }
            val subtotal = lines.sumOf { (it.price ?: it.product.salePrice) * it.qty }
            if (discount > subtotal) { issues += ImportIssue(firstRow, tr("Giảm giá lớn hơn tiền hàng ở hóa đơn %s", code)); continue }
            if (phone.isNotEmpty() && phone !in knownPhones) {
                if (o.createCustomers) newPhones += phone
                else issues += ImportIssue(firstRow, tr("Khách %s chưa có, hóa đơn %s sẽ ghi là khách lẻ", phone, code), warning = true)
            }
            ok += OrderGroup(code, firstRow, date, phone, cusName, discount, paymentMethod(method), note, lines)
            lineCount += lines.size
            amount += subtotal - discount
        }
        val summary = listOf(
            tr("Hóa đơn sẽ nhập") to "%,d".format(ok.size),
            tr("Dòng hàng") to "%,d".format(lineCount),
            tr("Tổng tiền") to "%,d".format(amount),
            tr("Khách hàng mới sẽ tạo") to "%,d".format(newPhones.size),
            tr("Chế độ") to (if (o.orderDeductStock) tr("Trừ tồn kho") else tr("Chỉ lưu lịch sử"))
        )
        return finish(ImportType.ORDERS, fileName, t.rows.size, ok.size, 0, skip, issues, summary, ok)
    }

    // ---------------- 2. GHI VÀO DATABASE ----------------

    suspend fun apply(plan: ImportPlan, options: ImportOptions, user: User, onProgress: (Int, Int) -> Unit): ImportResult =
        withContext(Dispatchers.IO) {
            val start = System.nanoTime()
            val issues = ArrayList<ImportIssue>()
            val counts = when (plan.type) {
                ImportType.PRODUCTS -> applyProducts(plan, user, issues, onProgress)
                ImportType.SUPPLIERS -> applySuppliers(plan, onProgress)
                ImportType.CUSTOMERS -> applyCustomers(plan, onProgress)
                ImportType.ORDERS -> applyOrders(plan, options, user, issues, onProgress)
            }
            ImportResult(counts[0], counts[1], plan.skipCount, counts[2], issues.take(MAX_ISSUES), (System.nanoTime() - start) / 1e9)
        }

    private suspend fun findOrCreateSupplier(name: String, cache: MutableMap<String, Supplier>): Supplier {
        val k = ImportParse.key(name)
        cache[k]?.let { return it }
        val s = Supplier(name = name.trim())
        val created = s.copy(id = repo.supplierDao.insert(s))
        cache[k] = created
        return created
    }

    /** [created, updated, failed] */
    private suspend fun applyProducts(plan: ImportPlan, user: User, issues: MutableList<ImportIssue>, onProgress: (Int, Int) -> Unit): IntArray {
        val rows = plan.payload.filterIsInstance<ProductRow>()
        var created = 0; var updated = 0; var failed = 0
        val saved = HashMap<Int, Product>()   // số dòng -> sản phẩm sau khi lưu
        db.withTransaction {
            val cats = repo.categoryDao.getAll().associate { ImportParse.key(it.name) to it.id }.toMutableMap()
            rows.forEachIndexed { i, r ->
                val catId = r.category?.let { name ->
                    cats.getOrPut(ImportParse.key(name)) { repo.categoryDao.insert(Category(name = name.trim())) }
                }
                val fresh = r.existing?.let { repo.productDao.get(it.id) }
                if (fresh != null) {
                    val p = fresh.copy(
                        name = r.name.ifEmpty { fresh.name },
                        brand = r.brand ?: fresh.brand, origin = r.origin ?: fresh.origin,
                        categoryId = catId ?: fresh.categoryId, variant = r.variant ?: fresh.variant,
                        unit = r.unit ?: fresh.unit, barcode = r.barcode ?: fresh.barcode,
                        costPrice = r.cost ?: fresh.costPrice, salePrice = r.price ?: fresh.salePrice,
                        minStock = r.minStock ?: fresh.minStock,
                        trackExpiry = if (fresh.stock == 0) r.trackExpiry else fresh.trackExpiry,
                        active = r.active ?: fresh.active, description = r.description ?: fresh.description,
                        imageUrl = r.imageUrl ?: fresh.imageUrl
                    )
                    repo.productDao.update(p)
                    saved[r.row] = p
                    updated++
                } else {
                    val p = Product(
                        sku = r.sku, name = r.name, brand = r.brand ?: "", origin = r.origin ?: "", categoryId = catId,
                        variant = r.variant ?: "", unit = r.unit ?: "Chai", barcode = r.barcode ?: "",
                        costPrice = r.cost ?: 0L, salePrice = r.price ?: 0L, minStock = r.minStock ?: 3,
                        trackExpiry = r.trackExpiry, active = r.active ?: true, description = r.description ?: "",
                        imageUrl = r.imageUrl ?: ""
                    )
                    saved[r.row] = p.copy(id = repo.productDao.insert(p))
                    created++
                }
                if (i % 50 == 0) onProgress(i, rows.size * 2)
            }
        }
        // Nhập kho: gom theo nhà cung cấp, mỗi nhóm thành phiếu nhập (tối đa 300 dòng / phiếu)
        val stockRows = rows.filter { it.qty > 0 }
        if (stockRows.isNotEmpty()) {
            val supCache = repo.supplierDao.getAll().associateBy { ImportParse.key(it.name) }.toMutableMap()
            var done = 0
            for ((supKey, group) in stockRows.groupBy { it.supplier?.let { s -> ImportParse.key(s) } ?: "" }) {
                val supplier = if (supKey.isEmpty()) null else findOrCreateSupplier(group.first().supplier!!, supCache)
                for (chunk in group.chunked(300)) {
                    val lines = chunk.mapNotNull { r ->
                        val p = saved[r.row]?.let { repo.productDao.get(it.id) } ?: return@mapNotNull null
                        ReceiptLine(
                            product = p, quantity = r.qty, unitCost = r.cost ?: p.costPrice, lotNumber = r.lot,
                            expiryDate = if (p.trackExpiry) r.expiry else null, manufactureDate = r.mfg
                        )
                    }
                    try {
                        repo.receiveGoods(supplier, lines, tr("Nhập từ Excel: %s", plan.fileName), user)
                    } catch (e: Exception) {
                        failed += chunk.size
                        issues += ImportIssue(chunk.first().row, tr("Không nhập kho được nhóm dòng %s–%s: %s", chunk.first().row, chunk.last().row, e.message ?: ""))
                    }
                    done += chunk.size
                    onProgress(rows.size + done * rows.size / stockRows.size, rows.size * 2)
                }
            }
        }
        onProgress(1, 1)
        return intArrayOf(created, updated, failed)
    }

    private suspend fun applySuppliers(plan: ImportPlan, onProgress: (Int, Int) -> Unit): IntArray {
        val rows = plan.payload.filterIsInstance<SupplierRow>()
        var created = 0; var updated = 0
        db.withTransaction {
            rows.forEachIndexed { i, r ->
                val e = r.existing
                if (e != null) {
                    repo.supplierDao.update(e.copy(name = r.name, phone = r.phone ?: e.phone, address = r.address ?: e.address, note = r.note ?: e.note))
                    updated++
                } else {
                    repo.supplierDao.insert(Supplier(name = r.name, phone = r.phone ?: "", address = r.address ?: "", note = r.note ?: ""))
                    created++
                }
                if (i % 50 == 0) onProgress(i, rows.size)
            }
        }
        return intArrayOf(created, updated, 0)
    }

    private suspend fun applyCustomers(plan: ImportPlan, onProgress: (Int, Int) -> Unit): IntArray {
        val rows = plan.payload.filterIsInstance<CustomerRow>()
        var created = 0; var updated = 0
        db.withTransaction {
            rows.forEachIndexed { i, r ->
                val e = r.existing?.let { repo.customerDao.get(it.id) }
                if (e != null) {
                    val newPoints = r.points ?: e.points
                    repo.customerDao.update(
                        e.copy(
                            name = r.name.ifEmpty { e.name }, address = r.address ?: e.address, points = newPoints,
                            birthday = r.birthday ?: e.birthday, gender = r.gender ?: e.gender
                        )
                    )
                    if (newPoints != e.points) {
                        repo.loyaltyDao.insertTx(
                            PointTransaction(
                                customerId = e.id, customerName = r.name.ifEmpty { e.name }, type = PointTxType.ADJUST,
                                points = newPoints - e.points, balanceAfter = newPoints, note = "Nhập từ Excel: ${plan.fileName}"
                            )
                        )
                    }
                    updated++
                } else {
                    val pts = r.points ?: 0
                    val id = repo.customerDao.insert(
                        Customer(name = r.name, phone = r.phone, address = r.address ?: "", points = pts, birthday = r.birthday ?: "", gender = r.gender ?: "")
                    )
                    if (pts > 0) {
                        repo.loyaltyDao.insertTx(
                            PointTransaction(
                                customerId = id, customerName = r.name, type = PointTxType.OPENING,
                                points = pts, balanceAfter = pts, note = "Nhập từ Excel: ${plan.fileName}"
                            )
                        )
                    }
                    created++
                }
                if (i % 100 == 0) onProgress(i, rows.size)
            }
        }
        return intArrayOf(created, updated, 0)
    }

    private suspend fun applyOrders(
        plan: ImportPlan, o: ImportOptions, user: User, issues: MutableList<ImportIssue>, onProgress: (Int, Int) -> Unit
    ): IntArray {
        // Ghi theo thứ tự thời gian để tồn kho xuất đúng thứ tự lô
        val groups = plan.payload.filterIsInstance<OrderGroup>().sortedBy { it.date }
        // Tạo khách hàng mới trước
        val customers = repo.customerDao.getAll().associateBy { it.phone }.toMutableMap()
        if (o.createCustomers) {
            db.withTransaction {
                for (g in groups) {
                    if (g.phone.isEmpty() || customers.containsKey(g.phone)) continue
                    val c = Customer(name = g.customerName.ifEmpty { tr("Khách %s", g.phone) }, phone = g.phone, createdAt = g.date)
                    customers[g.phone] = c.copy(id = repo.customerDao.insert(c))
                }
            }
        }
        var created = 0; var failed = 0

        suspend fun one(g: OrderGroup) {
            val customer = if (g.phone.isEmpty()) null else customers[g.phone]?.let { repo.customerDao.get(it.id) }
            repo.importOrder(
                code = g.code, createdAt = g.date,
                lines = g.lines.map { OrderLineInput(it.product, it.qty, it.price) },
                customer = customer, discount = g.discount, paymentMethod = g.method,
                note = g.note.ifEmpty { tr("Nhập từ Excel") }, user = user, deductStock = o.orderDeductStock
            )
        }

        // Ghi theo nhóm 100 hóa đơn / transaction cho nhanh; nhóm nào lỗi thì ghi lại từng đơn để tìm đơn lỗi
        var done = 0
        for (chunk in groups.chunked(100)) {
            val ok = try {
                db.withTransaction { chunk.forEach { one(it) } }
                true
            } catch (e: Exception) {
                false
            }
            if (ok) {
                created += chunk.size
            } else {
                for (g in chunk) {
                    try {
                        one(g); created++
                    } catch (e: Exception) {
                        failed++
                        if (issues.size < MAX_ISSUES) issues += ImportIssue(g.firstRow, tr("Hóa đơn %s: %s", g.code, e.message ?: ""))
                    }
                }
            }
            done += chunk.size
            onProgress(done, groups.size)
        }
        return intArrayOf(created, 0, failed)
    }
}
