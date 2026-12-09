package com.beautystore.app.cloud

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.JsonWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Sao lưu / khôi phục TOÀN BỘ dữ liệu trên máy chủ (chế độ máy chủ).
 * Cùng định dạng file (.json.gz) với bản web và app iOS: file tạo ở nơi nào cũng khôi phục được ở nơi khác.
 * Đọc / ghi theo luồng (không nạp cả file vào bộ nhớ) nên dùng được với dữ liệu lớn.
 */
object ServerBackup {
    /** Các bảng được nạp lại khi khôi phục (trùng public.backup_restore_tables() trên máy chủ) */
    val RESTORE_TABLES = listOf(
        "store_settings", "categories", "suppliers", "customers", "products", "batches",
        "purchase_receipts", "purchase_items", "orders", "order_items", "point_transactions",
        "loyalty_tiers", "gifts", "gift_redemptions", "promotions", "posts", "product_deals",
        "reservations", "reservation_items"
    )
    /** Chỉ lưu để tham khảo, KHÔNG nạp lại (gắn với tài khoản đăng nhập) */
    val REFERENCE_TABLES = listOf("users", "customer_accounts")
    const val CONFIRM = "KHOI PHUC"
    private const val PAGE = 1000
    private const val CHUNK = 1000

    val LABELS = mapOf(
        "store_settings" to "Cài đặt cửa hàng", "categories" to "Danh mục", "suppliers" to "Nhà cung cấp",
        "customers" to "Khách hàng", "products" to "Sản phẩm", "batches" to "Lô hàng",
        "purchase_receipts" to "Phiếu nhập", "purchase_items" to "Dòng phiếu nhập", "orders" to "Hóa đơn",
        "order_items" to "Dòng hóa đơn", "point_transactions" to "Nhật ký điểm", "loyalty_tiers" to "Hạng thành viên",
        "gifts" to "Quà tặng", "gift_redemptions" to "Phiếu đổi quà", "promotions" to "Khuyến mại tích điểm",
        "posts" to "Bài đăng", "product_deals" to "Hàng khuyến mại", "reservations" to "Đơn giữ hàng",
        "reservation_items" to "Dòng đơn giữ hàng", "users" to "Nhân viên (tham khảo)",
        "customer_accounts" to "Tài khoản app khách (tham khảo)"
    )
    fun label(t: String) = LABELS[t] ?: t

    fun fileName(prefix: String = "beautystore-saoluu", at: Long = System.currentTimeMillis()): String =
        "$prefix-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(at)) + ".json.gz"

    /** Thư mục lưu bản sao lưu tự động trước khi khôi phục (trong bộ nhớ riêng của app) */
    fun localDir(filesDir: File): File = File(filesDir, "SaoLuuMayChu").apply { mkdirs() }

    fun localFiles(filesDir: File): List<File> =
        localDir(filesDir).listFiles { f -> f.name.endsWith(".json.gz") }?.sortedByDescending { it.lastModified() } ?: emptyList()

    // ---------------- Sao lưu ----------------

    /** Đọc toàn bộ bảng từ máy chủ, ghi thẳng ra luồng gzip. Trả về số dòng từng bảng. */
    suspend fun export(
        api: SupabaseApi, out: OutputStream, username: String,
        progress: (String, Float) -> Unit
    ): Map<String, Int> = withContext(Dispatchers.IO) {
        val counts = LinkedHashMap<String, Int>()
        val all = RESTORE_TABLES + REFERENCE_TABLES
        GZIPOutputStream(out, 64 * 1024).use { gz ->
            val w = JsonWriter(OutputStreamWriter(gz, Charsets.UTF_8))
            w.beginObject()
            w.name("format").value("beautystore-backup")
            w.name("version").value(1)
            w.name("created_at").value(System.currentTimeMillis())
            w.name("created_by").value(username)
            w.name("source").value("android")
            w.name("tables").beginObject()
            all.forEachIndexed { i, t ->
                val order = when (t) { "store_settings" -> "key"; "customer_accounts" -> "auth_id"; else -> "id" }
                w.name(t).beginArray()
                var from = 0
                var n = 0
                while (true) {
                    val page = JsonParser.parseString(api.get("/rest/v1/$t?select=*&order=$order.asc&offset=$from&limit=$PAGE")).asJsonArray
                    // Giữ nguyên số như máy chủ trả về (Gson không đổi 1794370356000 thành 1.79E12)
                    for (row in page) w.jsonValue(row.toString())
                    n += page.size()
                    progress("Đang đọc ${label(t)}: $n dòng", i.toFloat() / all.size)
                    if (page.size() < PAGE) break
                    from += PAGE
                }
                w.endArray()
                counts[t] = n
            }
            w.endObject()
            w.name("counts").beginObject()
            counts.forEach { (k, v) -> w.name(k).value(v) }
            w.endObject()
            w.endObject()
            w.flush()
        }
        progress("Đã lưu file", 1f)
        counts
    }

    // ---------------- Đọc file ----------------

    data class Preview(
        val createdAt: Long?, val createdBy: String, val source: String,
        val counts: Map<String, Int>
    )

    /** Mở luồng đọc: tự nhận ra file nén gzip hay JSON thường */
    private fun reader(input: InputStream): JsonReader {
        val bis = BufferedInputStream(input, 64 * 1024)
        bis.mark(4)
        val b0 = bis.read(); val b1 = bis.read()
        bis.reset()
        val stream: InputStream = if (b0 == 0x1f && b1 == 0x8b) GZIPInputStream(bis, 64 * 1024) else bis
        return JsonReader(InputStreamReader(stream, Charsets.UTF_8))
    }

    /** Lượt đọc thứ nhất: kiểm tra file, đếm số dòng từng bảng (không giữ dữ liệu trong bộ nhớ) */
    suspend fun preview(open: () -> InputStream): Preview = withContext(Dispatchers.IO) {
        var format = ""; var version = 1; var createdAt: Long? = null; var by = ""; var source = ""
        val counts = LinkedHashMap<String, Int>()
        try {
            open().use { input ->
                val r = reader(input)
                r.beginObject()
                while (r.hasNext()) {
                    when (r.nextName()) {
                        "format" -> format = r.nextString()
                        "version" -> version = r.nextInt()
                        "created_at" -> createdAt = if (r.peek() == JsonToken.NULL) { r.nextNull(); null } else r.nextLong()
                        "created_by" -> by = if (r.peek() == JsonToken.NULL) { r.nextNull(); "" } else r.nextString()
                        "source" -> source = if (r.peek() == JsonToken.NULL) { r.nextNull(); "" } else r.nextString()
                        "tables" -> {
                            r.beginObject()
                            while (r.hasNext()) {
                                val t = r.nextName()
                                var n = 0
                                r.beginArray(); while (r.hasNext()) { r.skipValue(); n++ }; r.endArray()
                                counts[t] = n
                            }
                            r.endObject()
                        }
                        else -> r.skipValue()
                    }
                }
            }
        } catch (e: Exception) {
            throw CloudException("File không đúng định dạng sao lưu BeautyStore")
        }
        if (format != "beautystore-backup") throw CloudException("File không phải bản sao lưu BeautyStore")
        if (version > 1) throw CloudException("File được tạo từ phiên bản mới hơn. Hãy cập nhật ứng dụng.")
        if (!counts.containsKey("products") || !counts.containsKey("orders")) throw CloudException("File sao lưu bị thiếu dữ liệu")
        Preview(createdAt, by, source, counts)
    }

    /** Số dòng hiện có trên máy chủ (để so sánh trước khi khôi phục) */
    suspend fun currentCounts(api: SupabaseApi): Map<String, Int> = withContext(Dispatchers.IO) {
        RESTORE_TABLES.associateWith { t ->
            val key = if (t == "store_settings") "key" else "id"
            var n = 0; var from = 0
            while (true) {
                val page = try { JsonParser.parseString(api.get("/rest/v1/$t?select=$key&order=$key.asc&offset=$from&limit=$PAGE")).asJsonArray } catch (e: Exception) { break }
                n += page.size()
                if (page.size() < PAGE) break
                from += PAGE
            }
            n
        }
    }

    // ---------------- Khôi phục ----------------

    /**
     * Thay toàn bộ dữ liệu trên máy chủ bằng dữ liệu trong file (đọc lần 2, theo luồng, gửi từng phần 1.000 dòng).
     * Trả về số dòng từng bảng sau khi nạp (máy chủ đếm).
     */
    suspend fun restore(
        api: SupabaseApi, open: () -> InputStream, preview: Preview, fileName: String,
        progress: (String, Float) -> Unit
    ): Map<String, Int> = withContext(Dispatchers.IO) {
        api.rpc("restore_begin", JsonObject().apply { addProperty("p_confirm", CONFIRM) })
        val total = RESTORE_TABLES.sumOf { preview.counts[it] ?: 0 }.coerceAtLeast(1)
        var done = 0
        suspend fun send(t: String, rows: JsonArray) {
            if (rows.size() == 0) return
            api.rpc("restore_rows", JsonObject().apply { addProperty("p_table", t); add("p_rows", rows) })
            done += rows.size()
            progress("Đang nạp ${label(t)}: $done / $total dòng", done.toFloat() / total)
        }
        open().use { input ->
            val r = reader(input)
            r.beginObject()
            while (r.hasNext()) {
                if (r.nextName() != "tables") { r.skipValue(); continue }
                r.beginObject()
                while (r.hasNext()) {
                    val t = r.nextName()
                    if (t !in RESTORE_TABLES) { r.skipValue(); continue }
                    // Danh mục nạp một lần để gắn đúng nhóm cha
                    val size = if (t == "categories") Int.MAX_VALUE else CHUNK
                    var buf = JsonArray()
                    r.beginArray()
                    while (r.hasNext()) {
                        buf.add(JsonParser.parseReader(r))
                        if (buf.size() >= size) { send(t, buf); buf = JsonArray() }
                    }
                    r.endArray()
                    send(t, buf)
                }
                r.endObject()
            }
        }
        val info = JsonObject().apply {
            addProperty("file", fileName); addProperty("created_by", preview.createdBy); addProperty("source", preview.source)
            preview.createdAt?.let { addProperty("created_at", it) }
        }
        val res = JsonParser.parseString(api.rpc("restore_finish", JsonObject().apply { add("p_info", info) }))
        val out = LinkedHashMap<String, Int>()
        if (res.isJsonObject) res.asJsonObject.entrySet().forEach { (k, v) -> out[k] = v.asInt }
        out
    }
}
