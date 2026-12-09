package com.beautystore.app.data

import android.content.Context
import com.beautystore.app.cloud.CloudSync
import com.beautystore.app.i18n.tr
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Một dòng hàng trong đơn tạm (giá lưu lại để đối chiếu, khi tiếp tục sẽ tính theo giá hiện tại) */
data class DraftLine(val productId: Long, val name: String, val qty: Int, val price: Long, val dealId: Long?, val batchId: Long?)

/** Đơn tạm: đơn bán hàng chưa hoàn thành, lưu lại để chính nhân viên đó hoặc quản trị viên tiếp tục */
data class PosDraft(
    val id: Long,
    val code: String,
    val userName: String,
    val mine: Boolean,
    val customerId: Long?,
    val customerName: String,
    val customerPhone: String,
    val total: Long,
    val itemCount: Int,
    val updatedAt: Long,
    val lines: List<DraftLine>,
    val discount: Long,
    val points: Int,
    val method: String,
    val paid: Long,
    val note: String
)

/** Thông tin thanh toán đi kèm đơn tạm (giảm giá, điểm, phương thức, tiền khách đưa, ghi chú) */
data class DraftExtras(val discount: Long = 0, val points: Int = 0, val method: String = "", val paid: Long = 0, val note: String = "")

/**
 * Lưu / đọc / xóa đơn tạm.
 * Chế độ máy chủ: lưu trên máy chủ (mọi máy cùng thấy) - nhân viên thấy đơn của mình, quản trị viên thấy tất cả.
 * Chế độ dùng riêng trong máy: lưu trong máy.
 */
class PosDrafts(context: Context, private val cloud: CloudSync?) {
    private val prefs = context.getSharedPreferences("pos_drafts", Context.MODE_PRIVATE)

    suspend fun list(user: User): List<PosDraft> = withContext(Dispatchers.IO) {
        if (cloud != null) {
            val arr = JsonParser.parseString(cloud.api.rpc("pos_draft_list", JsonObject())).asJsonArray
            arr.map { parse(it.asJsonObject, null) }
        } else {
            local().map { parse(it.asJsonObject, user) }
                .filter { it.mine || user.role == Role.ADMIN }
                .sortedByDescending { it.updatedAt }
        }
    }

    /** Lưu giỏ thành đơn tạm ([id] = đơn đang tiếp tục thì cập nhật). Trả về mã đơn tạm */
    suspend fun save(id: Long?, lines: List<CartLine>, customer: Customer?, extras: DraftExtras, total: Long, user: User): String =
        withContext(Dispatchers.IO) {
            if (lines.isEmpty()) throw IllegalStateException(tr("Đơn trống, không có gì để lưu"))
            val data = JsonObject().apply {
                add("lines", JsonArray().apply {
                    lines.forEach { l ->
                        add(JsonObject().apply {
                            addProperty("product_id", l.product.id)
                            addProperty("name", l.product.displayName)
                            addProperty("qty", l.quantity)
                            addProperty("price", l.product.salePrice)
                            l.dealId?.let { addProperty("deal_id", it) }
                            l.batchId?.let { addProperty("batch_id", it) }
                        })
                    }
                })
                addProperty("discount", extras.discount)
                addProperty("points", extras.points)
                addProperty("method", extras.method)
                addProperty("given", extras.paid)
                addProperty("note", extras.note)
            }
            val count = lines.sumOf { it.quantity }
            if (cloud != null) {
                val p = JsonObject().apply {
                    id?.let { addProperty("id", it) }
                    customer?.let { addProperty("customer_id", it.id) }
                    addProperty("total", total)
                    addProperty("item_count", count)
                    add("data", data)
                }
                val newId = cloud.api.rpc("pos_draft_save", JsonObject().apply { add("p", p) }).trim().toLong()
                list(user).firstOrNull { it.id == newId }?.code ?: ""
            } else synchronized(prefs) {
                val all = local()
                val old = id?.let { i -> all.firstOrNull { it.asJsonObject["id"].asLong == i }?.asJsonObject }
                val newId = old?.get("id")?.asLong ?: (prefs.getLong("seq", 0) + 1).also { prefs.edit().putLong("seq", it).apply() }
                val code = "DT" + newId.toString().padStart(5, '0')
                val o = JsonObject().apply {
                    addProperty("id", newId)
                    addProperty("code", code)
                    addProperty("user_id", old?.get("user_id")?.asLong ?: user.id)
                    addProperty("user_name", old?.get("user_name")?.asString ?: user.fullName.ifBlank { user.username })
                    customer?.let {
                        addProperty("customer_id", it.id); addProperty("customer_name", it.name); addProperty("customer_phone", it.phone)
                    }
                    addProperty("total", total)
                    addProperty("item_count", count)
                    addProperty("updated_at", System.currentTimeMillis())
                    add("data", data)
                }
                val next = JsonArray()
                all.forEach { if (it.asJsonObject["id"].asLong != newId) next.add(it) }
                next.add(o)
                prefs.edit().putString("list", next.toString()).apply()
                code
            }
        }

    suspend fun delete(id: Long) = withContext(Dispatchers.IO) {
        if (cloud != null) {
            cloud.api.rpc("pos_draft_delete", JsonObject().apply { addProperty("p_id", id) })
        } else synchronized(prefs) {
            val next = JsonArray()
            local().forEach { if (it.asJsonObject["id"].asLong != id) next.add(it) }
            prefs.edit().putString("list", next.toString()).apply()
        }
        Unit
    }

    private fun local(): JsonArray =
        try { JsonParser.parseString(prefs.getString("list", "[]")).asJsonArray } catch (e: Exception) { JsonArray() }

    private fun parse(o: JsonObject, localUser: User?): PosDraft {
        fun s(k: String, src: JsonObject = o) = src[k]?.takeIf { !it.isJsonNull }?.asString ?: ""
        fun l(k: String, src: JsonObject = o) = src[k]?.takeIf { !it.isJsonNull }?.asLong
        val d = o["data"]?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
        val lines = d["lines"]?.takeIf { it.isJsonArray }?.asJsonArray?.map { e ->
            val x = e.asJsonObject
            DraftLine(l("product_id", x) ?: 0, s("name", x), (l("qty", x) ?: 0).toInt(), l("price", x) ?: 0, l("deal_id", x), l("batch_id", x))
        } ?: emptyList()
        return PosDraft(
            id = l("id") ?: 0,
            code = s("code"),
            userName = s("user_name"),
            mine = if (localUser != null) l("user_id") == localUser.id else o["mine"]?.asBoolean == true,
            customerId = l("customer_id"),
            customerName = s("customer_name"),
            customerPhone = s("customer_phone"),
            total = l("total") ?: 0,
            itemCount = (l("item_count") ?: 0).toInt(),
            updatedAt = l("updated_at") ?: l("created_at") ?: 0,
            lines = lines,
            discount = l("discount", d) ?: 0,
            points = (l("points", d) ?: 0).toInt(),
            method = s("method", d),
            paid = l("given", d) ?: 0,
            note = s("note", d)
        )
    }
}
