package com.beautystore.app.cloud

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.room.withTransaction
import com.beautystore.app.SettingsStore
import com.beautystore.app.data.*
import com.beautystore.app.i18n.tr
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Chế độ máy chủ:
 * - [pull]: lấy các thay đổi từ máy chủ về bản sao trong máy (Room) - màn hình, báo cáo đọc từ bản sao nên vẫn nhanh
 * - Các thao tác ghi ([RemoteGateway]) chạy trên máy chủ, xong đồng bộ ngay về máy
 * - [uploadLocalData]: đẩy dữ liệu đang có trong máy lên máy chủ (lần đầu)
 */
class CloudSync(
    private val context: Context,
    private val db: AppDatabase,
    private val settings: SettingsStore
) : RemoteGateway {
    val api = SupabaseApi(settings)
    private val gson get() = api.gson
    private val syncDao get() = db.syncDao()
    private val pullLock = Mutex()

    var syncing by mutableStateOf(false)
        private set
    var lastError by mutableStateOf<String?>(null)
        private set
    var progress by mutableStateOf("")
        private set

    // ---------------- Tài khoản ----------------

    /** Hồ sơ người dùng hiện tại trên máy chủ (null nếu chưa có) */
    suspend fun fetchProfile(): User? {
        val uid = settings.cloudUserId
        if (uid.isBlank()) return null
        val arr = JsonParser.parseString(api.get("/rest/v1/users?auth_id=eq.$uid&select=*")).asJsonArray
        return arr.firstOrNull()?.let { gson.fromJson(it, User::class.java) }
    }

    // ---------------- Đồng bộ về máy ----------------

    /**
     * @param settle true: đồng bộ định kỳ (bỏ qua dòng ghi trong 2 giây gần nhất, lưu con trỏ);
     *               false: đồng bộ ngay sau thao tác của chính máy này (lấy cả dòng vừa ghi, không lưu con trỏ)
     */
    /**
     * Xóa TOÀN BỘ bản sao dữ liệu trong máy (database chế độ máy chủ) rồi tải lại sạch từ máy chủ.
     * Dùng khi dữ liệu trên máy chủ bị xóa / làm sạch (máy chủ không gửi lệnh xóa cho sản phẩm, hóa đơn...).
     */
    suspend fun resetLocalAndPull() {
        clearLocal()
        pull(settle = false)
    }

    /** Xóa bản sao trong máy (chỉ database chế độ máy chủ) + đặt lại con trỏ đồng bộ */
    private suspend fun clearLocal() {
        pullLock.withLock {
            withContext(Dispatchers.IO) { db.clearAllTables() }
            settings.syncCursors = "{}"
            settings.syncFormat = 6        // định dạng con trỏ mới nhất: tải lại từ đầu là đủ
            progress = ""
            lastError = null
        }
    }

    /**
     * Máy chủ vừa bị làm sạch? Script làm sạch ghi store_settings.data_epoch mới.
     * Khác mã đã nhận (hoặc máy chưa từng nhận) -> true: phải xóa bản sao trong máy và tải lại.
     */
    private suspend fun serverWasReset(): Boolean {
        val arr = JsonParser.parseString(api.get("/rest/v1/store_settings?select=value&key=eq.data_epoch")).asJsonArray
        if (arr.size() == 0) return false
        val epoch = arr[0].asJsonObject.get("value")?.asString.orEmpty()
        if (epoch.isBlank() || epoch == settings.dataEpoch) return false
        settings.dataEpoch = epoch
        return true
    }

    /** Đồng bộ: nếu máy chủ vừa được làm sạch thì tự xóa bản sao cũ trước, rồi lấy dữ liệu mới */
    suspend fun pull(settle: Boolean = true) {
        val reset = try { serverWasReset() } catch (e: Exception) { false }   // lỗi mạng: đồng bộ bình thường
        if (reset) {
            clearLocal()
            pullChanges(settle = false)
        } else {
            pullChanges(settle)
        }
    }

    private suspend fun pullChanges(settle: Boolean = true) = pullLock.withLock {
        syncing = true
        try {
            var cursors = try {
                JsonParser.parseString(settings.syncCursors.ifBlank { "{}" }).asJsonObject
            } catch (e: Exception) {
                JsonObject()
            }
            // Bản cũ chưa nhận các bảng tích điểm / ưu đãi nhưng đã lưu con trỏ của chúng -> lấy lại từ đầu (một lần)
            if (settings.syncFormat < 3) {
                listOf("point_transactions", "loyalty_tiers", "gifts", "gift_redemptions", "promotions", "product_deals",
                    "reservations", "reservation_items").forEach { cursors.remove(it) }
                settings.syncCursors = cursors.toString()
                settings.syncFormat = 3
            }
            // Bản 1.14: khách hàng có thêm ngày sinh / giới tính -> tải lại hồ sơ khách (một lần)
            if (settings.syncFormat < 4) {
                cursors.remove("customers")
                settings.syncCursors = cursors.toString()
                settings.syncFormat = 4
            }
            // Bản 1.15: sản phẩm có thêm đường dẫn ảnh -> tải lại danh sách sản phẩm (một lần)
            if (settings.syncFormat < 5) {
                cursors.remove("products")
                settings.syncCursors = cursors.toString()
                settings.syncFormat = 5
            }
            // Bản 1.20: danh mục có cây (nhóm lớn -> danh mục con) -> tải lại danh mục + sản phẩm (một lần)
            if (settings.syncFormat < 6) {
                cursors.remove("categories"); cursors.remove("products")
                settings.syncCursors = cursors.toString()
                settings.syncFormat = 6
            }
            var pages = 0
            do {
                val params = JsonObject().apply {
                    add("p_cursors", cursors)
                    addProperty("p_limit", 1000)
                    addProperty("p_settle_ms", if (settle) 2000 else 0)
                }
                val resp = JsonParser.parseString(api.rpc("sync_pull", params)).asJsonObject
                val count = applyTables(resp.getAsJsonObject("tables"))
                cursors = resp.getAsJsonObject("cursors")
                if (settle) settings.syncCursors = cursors.toString()
                pages++
                if (count > 0) progress = tr("Đã nhận %s trang dữ liệu...", pages)
                val more = resp.get("more")?.asBoolean ?: false
            } while (more)
            if (settle) settings.markSynced(System.currentTimeMillis())
            lastError = null
            progress = ""
        } catch (e: Exception) {
            lastError = e.message
            throw e
        } finally {
            syncing = false
        }
    }

    /** Đồng bộ ngay sau khi ghi (lỗi mạng lúc này không làm hỏng thao tác đã thành công trên máy chủ) */
    private suspend fun pullNow() {
        try { pullChanges(settle = false) } catch (e: Exception) { e.printStackTrace() }   // sau mỗi thao tác ghi: không cần kiểm tra làm sạch
    }

    private fun <T> list(arr: JsonArray?, cls: Class<T>): List<T> = arr?.map { gson.fromJson(it, cls) } ?: emptyList()

    private suspend fun applyTables(t: JsonObject?): Int {
        if (t == null || t.size() == 0) return 0
        var n = 0
        val settingRows = ArrayList<JsonElement>()
        withContext(Dispatchers.IO) {
            db.withTransaction {
                list(t.getAsJsonArray("users"), User::class.java).let { if (it.isNotEmpty()) { syncDao.upsertUsers(it); n += it.size } }
                list(t.getAsJsonArray("categories"), Category::class.java).let { if (it.isNotEmpty()) { syncDao.upsertCategories(it); n += it.size } }
                list(t.getAsJsonArray("suppliers"), Supplier::class.java).let { if (it.isNotEmpty()) { syncDao.upsertSuppliers(it); n += it.size } }
                list(t.getAsJsonArray("customers"), Customer::class.java).let { if (it.isNotEmpty()) { syncDao.upsertCustomers(it); n += it.size } }
                val products = list(t.getAsJsonArray("products"), Product::class.java)
                if (products.isNotEmpty()) {
                    // Ảnh sản phẩm lưu riêng trong máy này: giữ nguyên đường dẫn ảnh đang có
                    val images = HashMap<Long, String>()
                    products.map { it.id }.chunked(500).forEach { ids -> syncDao.localImages(ids).forEach { images[it.id] = it.imagePath } }
                    syncDao.upsertProducts(products.map { it.copy(imagePath = images[it.id] ?: "") })
                    n += products.size
                }
                list(t.getAsJsonArray("batches"), Batch::class.java).let { if (it.isNotEmpty()) { syncDao.upsertBatches(it); n += it.size } }
                list(t.getAsJsonArray("purchase_receipts"), PurchaseReceipt::class.java).let { if (it.isNotEmpty()) { syncDao.upsertReceipts(it); n += it.size } }
                list(t.getAsJsonArray("purchase_items"), PurchaseItem::class.java).let { if (it.isNotEmpty()) { syncDao.upsertReceiptItems(it); n += it.size } }
                list(t.getAsJsonArray("orders"), SaleOrder::class.java).let { if (it.isNotEmpty()) { syncDao.upsertOrders(it); n += it.size } }
                list(t.getAsJsonArray("order_items"), OrderItem::class.java).let { if (it.isNotEmpty()) { syncDao.upsertOrderItems(it); n += it.size } }
                list(t.getAsJsonArray("product_deals"), ProductDeal::class.java).let { if (it.isNotEmpty()) { syncDao.upsertDeals(it); n += it.size } }
                list(t.getAsJsonArray("loyalty_tiers"), LoyaltyTier::class.java).let { if (it.isNotEmpty()) { syncDao.upsertTiers(it); n += it.size } }
                list(t.getAsJsonArray("gifts"), Gift::class.java).let { if (it.isNotEmpty()) { syncDao.upsertGifts(it); n += it.size } }
                list(t.getAsJsonArray("promotions"), Promotion::class.java).let { if (it.isNotEmpty()) { syncDao.upsertPromotions(it); n += it.size } }
                list(t.getAsJsonArray("gift_redemptions"), GiftRedemption::class.java).let { if (it.isNotEmpty()) { syncDao.upsertRedemptions(it); n += it.size } }
                list(t.getAsJsonArray("point_transactions"), PointTransaction::class.java).let { if (it.isNotEmpty()) { syncDao.upsertPointTx(it); n += it.size } }
                list(t.getAsJsonArray("reservations"), Reservation::class.java).let { if (it.isNotEmpty()) { syncDao.upsertReservations(it); n += it.size } }
                list(t.getAsJsonArray("reservation_items"), ReservationItem::class.java).let { if (it.isNotEmpty()) { syncDao.upsertReservationItems(it); n += it.size } }

                t.getAsJsonArray("deletions")?.forEach { e ->
                    val o = e.asJsonObject
                    val id = o.get("row_id").asLong
                    when (o.get("tbl").asString) {
                        "categories" -> { syncDao.clearCategoryRefs(listOf(id)); syncDao.deleteCategories(listOf(id)) }
                        "suppliers" -> syncDao.deleteSuppliers(listOf(id))
                        "product_deals" -> syncDao.deleteDeals(listOf(id))
                        "loyalty_tiers" -> syncDao.deleteTiers(listOf(id))
                        "gifts" -> syncDao.deleteGifts(listOf(id))
                        "promotions" -> syncDao.deletePromotions(listOf(id))
                    }
                    n++
                }
                t.getAsJsonArray("store_settings")?.forEach { settingRows += it }
            }
        }
        // Cài đặt dùng chung của cửa hàng (không đẩy ngược lên máy chủ)
        settingRows.forEach { e ->
            val o = e.asJsonObject
            settings.applyRemoteSetting(o.get("key").asString, o.get("value").asString)
        }
        return n + settingRows.size
    }

    // ---------------- Cài đặt dùng chung ----------------

    suspend fun pushSetting(key: String, value: String) {
        api.upsert("store_settings", JsonObject().apply { addProperty("key", key); addProperty("value", value) }, "key")
    }

    // ---------------- Thao tác ghi trên máy chủ ----------------

    override suspend fun checkout(
        lines: List<OrderLineInput>, customerId: Long?, discount: Long, pointsUsed: Int, paymentMethod: String,
        amountPaid: Long, note: String, code: String?, createdAt: Long?, deductStock: Boolean, awardPoints: Boolean
    ): Long {
        val arr = JsonArray()
        lines.forEach { l ->
            arr.add(JsonObject().apply {
                addProperty("product_id", l.product.id)
                addProperty("quantity", l.quantity)
                l.unitPrice?.let { addProperty("unit_price", it) }
                l.dealId?.let { addProperty("deal_id", it) }
                l.batchId?.let { addProperty("batch_id", it) }
            })
        }
        val p = JsonObject().apply {
            add("lines", arr)
            customerId?.let { addProperty("customer_id", it) }
            addProperty("discount", discount)
            addProperty("points_used", pointsUsed)
            addProperty("payment_method", paymentMethod)
            addProperty("amount_paid", amountPaid)
            addProperty("note", note)
            code?.let { addProperty("code", it) }
            createdAt?.let { addProperty("created_at", it) }
            addProperty("deduct_stock", deductStock)
            addProperty("award_points", awardPoints)
        }
        val id = api.rpc("checkout", JsonObject().apply { add("p", p) }).trim().toLong()
        pullNow()
        return id
    }

    override suspend fun cancelOrder(orderId: Long, reason: String) {
        api.rpc("cancel_order", JsonObject().apply { addProperty("p_order_id", orderId); addProperty("p_reason", reason) })
        pullNow()
    }

    override suspend fun receiveGoods(supplierId: Long?, lines: List<ReceiptLine>, note: String): Long {
        val arr = JsonArray()
        lines.forEach { l ->
            arr.add(JsonObject().apply {
                addProperty("product_id", l.product.id)
                addProperty("quantity", l.quantity)
                addProperty("unit_cost", l.unitCost)
                addProperty("lot_number", l.lotNumber.trim().uppercase())
                l.expiryDate?.let { addProperty("expiry_date", it) }
                l.manufactureDate?.let { addProperty("manufacture_date", it) }
            })
        }
        val p = JsonObject().apply {
            supplierId?.let { addProperty("supplier_id", it) }
            addProperty("note", note)
            add("lines", arr)
        }
        val id = api.rpc("receive_goods", JsonObject().apply { add("p", p) }).trim().toLong()
        pullNow()
        return id
    }

    override suspend fun adjustBatch(batchId: Long, actual: Int) {
        api.rpc("adjust_batch", JsonObject().apply { addProperty("p_batch_id", batchId); addProperty("p_actual", actual) })
        pullNow()
    }

    override suspend fun adjustStock(productId: Long, actual: Int) {
        api.rpc("adjust_stock", JsonObject().apply { addProperty("p_product_id", productId); addProperty("p_actual", actual) })
        pullNow()
    }

    /** Đối tượng -> JSON snake_case, bỏ các cột không được ghi trực tiếp */
    private fun row(obj: Any, vararg drop: String): JsonObject {
        val o = gson.toJsonTree(obj).asJsonObject
        drop.forEach { o.remove(it) }
        return o
    }

    override suspend fun saveProduct(p: Product): Long {
        // Tồn kho chỉ đổi qua nhập kho / kiểm kê; ảnh lưu riêng trong máy
        val id = if (p.id == 0L) {
            api.insert("products", row(p, "id", "stock", "image_path")).get("id").asLong
        } else {
            api.upsert("products", row(p, "stock", "image_path"))
            p.id
        }
        pullNow()
        return id
    }

    override suspend fun saveCustomer(c: Customer): Long {
        val id = if (c.id == 0L) {
            api.insert("customers", row(c, "id")).get("id").asLong
        } else {
            // Điểm chỉ thay đổi qua bán hàng / hủy đơn
            api.upsert("customers", row(c, "points"))
            c.id
        }
        pullNow()
        return id
    }

    override suspend fun saveSupplier(s: Supplier): Long {
        val id = if (s.id == 0L) api.insert("suppliers", row(s, "id")).get("id").asLong else { api.upsert("suppliers", row(s)); s.id }
        pullNow()
        return id
    }

    override suspend fun deleteSupplier(id: Long) {
        api.delete("suppliers", id)
        pullNow()
    }

    override suspend fun saveCategory(c: Category): Long {
        val id = if (c.id == 0L) api.insert("categories", row(c, "id")).get("id").asLong else { api.upsert("categories", row(c)); c.id }
        pullNow()
        return id
    }

    override suspend fun deleteCategory(id: Long) {
        api.delete("categories", id)
        pullNow()
    }

    override suspend fun saveDeal(d: ProductDeal): Long {
        // Số suất đã bán / đang giữ do máy chủ quản lý: không gửi lên
        val drop = arrayOf("sold_qty", "reserved_qty", "sold_out_at")
        val id = if (d.id == 0L) api.insert("product_deals", row(d, "id", *drop)).get("id").asLong else { api.upsert("product_deals", row(d, *drop)); d.id }
        pullNow()
        return id
    }

    override suspend fun deleteDeal(id: Long) {
        api.delete("product_deals", id)
        pullNow()
    }

    // ---------------- Tích điểm trên máy chủ ----------------

    override suspend fun redeemGift(customerId: Long, giftId: Long, quantity: Int, note: String): Long {
        val id = api.rpc("redeem_gift_staff", JsonObject().apply {
            addProperty("p_customer_id", customerId); addProperty("p_gift_id", giftId)
            addProperty("p_qty", quantity); addProperty("p_note", note)
        }).trim().toLong()
        pullNow()
        return id
    }

    override suspend fun cancelRedemption(id: Long) {
        api.rpc("cancel_redemption", JsonObject().apply { addProperty("p_id", id) })
        pullNow()
    }

    override suspend fun adjustPoints(customerId: Long, delta: Int, reason: String) {
        api.rpc("adjust_points", JsonObject().apply {
            addProperty("p_customer_id", customerId); addProperty("p_delta", delta); addProperty("p_reason", reason)
        })
        pullNow()
    }

    private suspend fun saveRow(table: String, obj: Any, id: Long): Long {
        val saved = if (id == 0L) api.insert(table, row(obj, "id")).get("id").asLong else { api.upsert(table, row(obj)); id }
        pullNow()
        return saved
    }

    override suspend fun saveTier(t: LoyaltyTier): Long = saveRow("loyalty_tiers", t, t.id)
    override suspend fun saveGift(g: Gift): Long = saveRow("gifts", g, g.id)
    override suspend fun savePromotion(p: Promotion): Long = saveRow("promotions", p, p.id)

    override suspend fun deleteTier(id: Long) { api.delete("loyalty_tiers", id); pullNow() }
    override suspend fun deletePromotion(id: Long) { api.delete("promotions", id); pullNow() }

    // ---------------- Đơn giữ hàng (app khách) ----------------

    override suspend fun acceptReservation(id: Long) {
        api.rpc("accept_reservation", JsonObject().apply { addProperty("p_id", id) })
        pullNow()
    }

    override suspend fun completeReservation(id: Long, paymentMethod: String): Long {
        val orderId = api.rpc("complete_reservation", JsonObject().apply {
            addProperty("p_id", id); addProperty("p_payment_method", paymentMethod)
        }).trim().toLong()
        pullNow()
        return orderId
    }

    override suspend fun cancelReservation(id: Long, reason: String) {
        api.rpc("cancel_reservation", JsonObject().apply { addProperty("p_id", id); addProperty("p_reason", reason) })
        pullNow()
    }

    override suspend fun expireReservations() {
        api.rpc("staff_expire_reservations", JsonObject())
        pullNow()
    }

    // ---------------- Ảnh sản phẩm ----------------

    /**
     * Đưa ảnh sản phẩm (file đã thu nhỏ, nén JPEG khi lưu vào máy) lên kho ảnh "product-images".
     * Trả về đường dẫn công khai để gán vào Product.imageUrl -> web, app khách, máy khác đều thấy.
     */
    suspend fun uploadProductImage(localPath: String, sku: String): String {
        val file = java.io.File(localPath)
        if (!file.exists()) throw CloudException(tr("Không tìm thấy file ảnh trong máy"))
        val bytes = withContext(Dispatchers.IO) { file.readBytes() }
        if (bytes.size > 5_000_000) throw CloudException(tr("Ảnh quá lớn (tối đa 5 MB)"))
        // Máy chủ ảnh riêng: Cloudflare Worker + R2 (nếu quản trị viên đã cấu hình), không thì kho ảnh Supabase
        val server = settings.imageServerUrl
        if (server.isNotBlank()) {
            return api.postToImageServer("$server/upload?name=" + java.net.URLEncoder.encode(sku, "UTF-8"), bytes, "image/jpeg")
        }
        val safe = sku.lowercase().replace(Regex("[^a-z0-9-]"), "-").take(40).ifBlank { "sp" }
        return api.uploadObject("product-images", "$safe-${System.currentTimeMillis()}.jpg", bytes, "image/jpeg")
    }

    // ---------------- Bài đăng / banner (app khách) ----------------

    suspend fun posts(): List<CloudPost> {
        val arr = JsonParser.parseString(api.get("/rest/v1/posts?select=*&order=created_at.desc&limit=200")).asJsonArray
        return arr.map { gson.fromJson(it, CloudPost::class.java) }
    }

    suspend fun savePost(p: CloudPost): Long =
        if (p.id == 0L) api.insert("posts", row(p, "id", "created_at")).get("id").asLong
        else { api.upsert("posts", row(p, "created_at")); p.id }

    suspend fun deletePost(id: Long) = api.delete("posts", id)

    // ---------------- App khách hàng ----------------

    /** Xác minh tài khoản app khách bằng mã QR (BSK:XXXXXX). Trả về thông tin khách đã gắn */
    suspend fun linkCustomerAccount(code: String): JsonObject {
        val o = JsonParser.parseString(api.rpc("link_customer_account", JsonObject().apply { addProperty("p_code", code) })).asJsonObject
        pullNow()
        return o
    }

    /** Giao quà: xác nhận phiếu quà khách đổi trên app (mã QT-xxxx-xx) */
    suspend fun confirmRedemption(code: String): JsonObject {
        val o = JsonParser.parseString(api.rpc("confirm_redemption", JsonObject().apply { addProperty("p_code", code) })).asJsonObject
        pullNow()
        return o
    }

    override suspend fun changePassword(newPassword: String) {
        api.updatePassword(newPassword)
    }

    // ---------------- Đẩy dữ liệu trong máy lên máy chủ (lần đầu) ----------------

    suspend fun serverIsEmpty(): Boolean {
        val o = JsonParser.parseString(api.rpc("server_counts", JsonObject())).asJsonObject
        return o.get("products").asLong == 0L && o.get("orders").asLong == 0L
    }

    /**
     * Đọc database trong máy (chế độ chỉ trong máy) và đẩy lên máy chủ, giữ nguyên id.
     * Chỉ chạy khi máy chủ còn trống. Xong thì đồng bộ lại toàn bộ về máy.
     */
    suspend fun uploadLocalData(onProgress: (String) -> Unit) {
        check(serverIsEmpty()) { tr("Máy chủ đã có dữ liệu. Chỉ đẩy dữ liệu lên khi máy chủ còn trống.") }
        val local = AppDatabase.create(context, AppDatabase.MAIN_DB)
        try {
            val dao = local.backupDao()
            val pages = local.syncDao()
            suspend fun sendChunk(table: String, chunk: List<Any>) {
                val arr = JsonArray()
                chunk.forEach { arr.add(gson.toJsonTree(it)) }
                api.rpc("import_rows", JsonObject().apply { addProperty("p_table", table); add("p_rows", arr) })
            }
            /** Bảng nhỏ: đọc một lần */
            suspend fun send(table: String, rows: List<Any>, label: String) {
                rows.chunked(500).forEachIndexed { i, chunk ->
                    onProgress(tr("Đang đẩy %s: %s / %s", label, minOf((i + 1) * 500, rows.size), rows.size))
                    sendChunk(table, chunk)
                }
            }
            /** Bảng lớn: đọc và gửi từng trang 500 dòng */
            suspend fun <T : Any> sendPaged(table: String, label: String, total: Int, idOf: (T) -> Long, page: suspend (Long) -> List<T>) {
                var after = 0L
                var sent = 0
                while (true) {
                    val chunk = page(after)
                    if (chunk.isEmpty()) break
                    sendChunk(table, chunk)
                    sent += chunk.size
                    after = idOf(chunk.last())
                    onProgress(tr("Đang đẩy %s: %s / %s", label, sent, total))
                }
            }
            withContext(Dispatchers.IO) {
                send("users", dao.users(), tr("tài khoản"))
                send("categories", dao.categories(), tr("danh mục"))
                send("suppliers", dao.suppliers(), tr("nhà cung cấp"))
                send("customers", dao.customers(), tr("khách hàng"))
                send("products", dao.products().map { it.copy(imagePath = "") }, tr("sản phẩm"))
                sendPaged<Batch>("batches", tr("lô hàng"), pages.countBatches(), { it.id }) { pages.pageBatches(it, 500) }
                send("purchase_receipts", dao.purchaseReceipts(), tr("phiếu nhập"))
                sendPaged<PurchaseItem>("purchase_items", tr("dòng phiếu nhập"), pages.countPurchaseItems(), { it.id }) { pages.pagePurchaseItems(it, 500) }
                sendPaged<SaleOrder>("orders", tr("hóa đơn"), pages.countOrders(), { it.id }) { pages.pageOrders(it, 500) }
                sendPaged<OrderItem>("order_items", tr("dòng hóa đơn"), pages.countOrderItems(), { it.id }) { pages.pageOrderItems(it, 500) }
                send("product_deals", local.dealDao().getAll(), tr("hàng ưu đãi"))
                // Tích điểm: hạng trong máy thay cho 4 hạng mặc định của máy chủ
                val localTiers = local.loyaltyDao().getTiers()
                if (localTiers.isNotEmpty()) {
                    api.call("DELETE", "/rest/v1/loyalty_tiers?id=gt.0")
                    send("loyalty_tiers", localTiers, tr("hạng thành viên"))
                }
                send("gifts", local.loyaltyDao().getGifts(), tr("quà tặng"))
                send("promotions", local.loyaltyDao().getPromotions(), tr("khuyến mại"))
                send("gift_redemptions", local.loyaltyDao().getRedemptions(), tr("phiếu đổi quà"))
                send("point_transactions", local.loyaltyDao().getAllTx(), tr("nhật ký điểm"))
            }
            api.rpc("reset_sequences", JsonObject())
            settings.sharedSettings().forEach { (k, v) -> try { pushSetting(k, v) } catch (e: Exception) { e.printStackTrace() } }
        } finally {
            local.close()
        }
        onProgress(tr("Đang đồng bộ lại về máy..."))
        settings.syncCursors = ""
        pull()
        onProgress("")
    }
}

/** Bài đăng / banner hiển thị trên app khách (bảng posts trên máy chủ) */
data class CloudPost(
    val id: Long = 0,
    /** BANNER (banner trang chủ) | NEWS (tin từ shop) */
    val kind: String = "NEWS",
    val title: String = "",
    val body: String = "",
    val imageUrl: String = "",
    val link: String = "",
    val published: Boolean = true,
    val startAt: Long? = null,
    val endAt: Long? = null,
    val createdAt: Long = 0,
    /** Khách nhận bài (id khách); rỗng = tất cả khách */
    val customerIds: List<Long> = emptyList()
)
