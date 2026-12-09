package com.beautystore.customer.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken

/** Lấy dữ liệu cho các màn hình app khách */
class Repo(val api: Api) {
    private val gson get() = api.gson

    private inline fun <reified T> list(json: String): List<T> =
        gson.fromJson(json, object : TypeToken<List<T>>() {}.type) ?: emptyList()

    companion object {
        /** Chữ tìm kiếm không dấu, chữ thường ("Son Dưỡng" -> "son duong"), khớp cột search_text trên máy chủ */
        fun norm(s: String): String = java.text.Normalizer.normalize(s.lowercase().replace('đ', 'd'), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")

        /** Sắp xếp danh sách sản phẩm: (nhãn, thứ tự trên máy chủ) */
        val SORTS = listOf(
            "Phù hợp" to "in_stock.desc,name.asc",
            "Giá thấp → cao" to "in_stock.desc,sale_price.asc,name.asc",
            "Giá cao → thấp" to "in_stock.desc,sale_price.desc,name.asc",
            "Mới nhất" to "in_stock.desc,created_at.desc"
        )
    }

    /** Bộ lọc tìm kiếm: không dấu (máy chủ mới) hoặc kiểu cũ có dấu (máy chủ chưa chạy schema.sql mới) */
    private fun searchFilter(term: String, accentless: Boolean): String =
        if (accentless) "&search_text=ilike." + Api.enc("*" + norm(term) + "*")
        else Api.enc("*$term*").let { t -> "&or=(name.ilike.$t,brand.ilike.$t,sku.ilike.$t)" }

    /** Thương hiệu đang có hàng (nhiều sản phẩm trước) */
    suspend fun brands(): List<BrandItem> =
        try { list(api.get("/rest/v1/v_brands?select=*&order=product_count.desc,brand.asc&limit=300")) } catch (e: Exception) { emptyList() }

    /** Sản phẩm cùng danh mục, còn hàng (trang chi tiết) */
    suspend fun similar(p: CatalogItem, limit: Int = 10): List<CatalogItem> {
        val c = p.categoryId ?: return emptyList()
        return try { list(api.get("/rest/v1/v_catalog?select=*&category_id=eq.$c&in_stock=is.true&id=neq.${p.id}&order=name.asc&limit=$limit")) }
        catch (e: Exception) { emptyList() }
    }

    // ---------- Công khai ----------

    /** Một trang danh mục sản phẩm + tổng số (cuộn tới đâu tải tới đó) */
    suspend fun catalogPage(categoryIds: List<Long>?, query: String, withUncategorized: Boolean, offset: Int, limit: Int = 40,
                            inStockOnly: Boolean = false, brand: String? = null, order: String = "in_stock.desc,name.asc"): Pair<List<CatalogItem>, Int?> {
        val q = StringBuilder("/rest/v1/v_catalog?select=*")
        val term = query.trim().replace(",", " ").replace("(", " ").replace(")", " ")
        if (term.isEmpty() && categoryIds != null) {
            val ids = categoryIds.joinToString(",")
            if (withUncategorized) q.append("&or=(category_id.is.null,category_id.in.(").append(ids).append("))")
            else q.append("&category_id=in.(").append(ids).append(")")
        }
        if (inStockOnly) q.append("&in_stock=is.true")
        if (!brand.isNullOrBlank()) q.append("&brand=eq.").append(Api.enc(brand))
        val tail = "&order=$order&limit=$limit&offset=$offset"
        if (term.isEmpty()) {
            val (text, total) = api.getPage(q.toString() + tail)
            return list<CatalogItem>(text) to total
        }
        val (text, total) = try { api.getPage(q.toString() + searchFilter(term, true) + tail) }
                            catch (e: Exception) { api.getPage(q.toString() + searchFilter(term, false) + tail) }
        return list<CatalogItem>(text) to total
    }

    /** Sản phẩm bán chạy 60 ngày gần nhất (bảng xem v_best_sellers) */
    suspend fun bestSellers(limit: Int = 12): List<CatalogItem> =
        try { list(api.get("/rest/v1/v_best_sellers?select=*&order=sales_rank.asc&limit=$limit")) } catch (e: Exception) { emptyList() }

    /** [categoryIds]: lọc theo nhóm / danh mục con; [withUncategorized]: kèm sản phẩm chưa có danh mục (nhóm "Sản phẩm khác").
     *  Có chữ tìm kiếm thì tìm trên toàn bộ sản phẩm. */
    suspend fun catalog(categoryIds: List<Long>? = null, query: String = "", newest: Boolean = false, limit: Int = 200,
                        withUncategorized: Boolean = false): List<CatalogItem> {
        val q = StringBuilder("/rest/v1/v_catalog?select=*")
        val term = query.trim().replace(",", " ").replace("(", " ").replace(")", " ")
        if (term.isEmpty() && categoryIds != null) {
            val ids = categoryIds.joinToString(",")
            if (withUncategorized) q.append("&or=(category_id.is.null,category_id.in.(").append(ids).append("))")
            else q.append("&category_id=in.(").append(ids).append(")")
        }
        val tail = (if (newest) "&order=created_at.desc" else "&order=name.asc") + "&limit=$limit"
        if (term.isEmpty()) return list(api.get(q.toString() + tail))
        return try { list(api.get(q.toString() + searchFilter(term, true) + tail)) }
               catch (e: Exception) { list(api.get(q.toString() + searchFilter(term, false) + tail)) }
    }

    suspend fun product(id: Long): CatalogItem? = list<CatalogItem>(api.get("/rest/v1/v_catalog?select=*&id=eq.$id")).firstOrNull()

    /** Hàng ưu đãi đang chạy; [kind]: SALE | DISCOUNT | CLEARANCE, null = tất cả */
    suspend fun deals(kind: String? = null): List<DealItem> =
        list(api.get("/rest/v1/v_deals?select=*" + (kind?.let { "&kind=eq.$it" } ?: "") + "&order=percent_off.desc&limit=200"))

    /** Danh mục; máy chủ chưa cập nhật (chưa có cột sort_order) thì đọc kiểu cũ để không mất hàng danh mục */
    suspend fun categories(): List<CategoryItem> =
        try { list(api.get("/rest/v1/v_categories?select=*&order=sort_order.asc,name.asc")) }
        catch (e: Exception) { list(api.get("/rest/v1/v_categories?select=*&order=name.asc")) }

    suspend fun promotions(): List<PromotionItem> = list(api.get("/rest/v1/v_promotions?select=*&order=start_at.asc"))

    suspend fun gifts(): List<GiftItem> = list(api.get("/rest/v1/v_gifts?select=*&order=points_cost.asc"))

    /** Bài chung + bài shop gửi riêng cho mình (bài riêng lên trước) */
    suspend fun posts(): List<PostItem> = list<PostItem>(api.rpc("my_posts")).sortedByDescending { it.personal }

    suspend fun tiers(): List<TierItem> = list(api.get("/rest/v1/v_tiers?select=*&order=min_spend.asc"))

    suspend fun storeInfo(): StoreInfo {
        val rows = JsonParser.parseString(api.get("/rest/v1/v_store?select=*")).asJsonArray
        var name = ""; var address = ""; var phone = ""; var footer = ""
        rows.forEach { r ->
            val o = r.asJsonObject
            val value = try { JsonParser.parseString(o.get("value").asString).asJsonObject } catch (e: Exception) { null } ?: return@forEach
            when (o.get("key").asString) {
                "store_info" -> { name = value.get("name")?.asString ?: ""; address = value.get("address")?.asString ?: "" }
                "bill" -> { phone = value.get("phone")?.asString ?: ""; footer = value.get("footer")?.asString ?: "" }
            }
        }
        return StoreInfo(name, address, phone, footer)
    }

    // ---------- Của khách ----------

    suspend fun account(): Account = gson.fromJson(api.rpc("my_account"), Account::class.java)

    suspend fun linkCode(): LinkCode = gson.fromJson(api.rpc("my_link_code"), LinkCode::class.java)

    suspend fun pointsHistory(limit: Int = 50): List<PointTx> =
        list(api.rpc("my_points_history", JsonObject().apply { addProperty("p_limit", limit) }))

    suspend fun orders(limit: Int = 30): List<OrderSummary> =
        list(api.rpc("my_orders", JsonObject().apply { addProperty("p_limit", limit) }))

    suspend fun orderLines(orderId: Long): List<OrderLine> =
        list(api.rpc("my_order_items", JsonObject().apply { addProperty("p_order_id", orderId) }))

    suspend fun redemptions(): List<Redemption> = list(api.rpc("my_redemptions"))

    /** Đổi quà -> trả về id phiếu (chờ nhận) */
    suspend fun redeem(giftId: Long, quantity: Int): Long {
        val o = JsonParser.parseString(api.rpc("redeem_gift", JsonObject().apply {
            addProperty("p_gift_id", giftId)
            addProperty("p_qty", quantity)
        })).asJsonObject
        return o.get("id").asLong
    }

    // ---------- Giữ hàng / đặt hàng ----------

    /** Gửi đơn giữ hàng. [type]: PICKUP | DELIVERY. Trả về id đơn */
    suspend fun createReservation(type: String, address: String, note: String, items: List<HoldItem>): Long {
        val arr = com.google.gson.JsonArray()
        items.forEach { h ->
            arr.add(JsonObject().apply {
                addProperty("product_id", h.productId)
                addProperty("quantity", h.quantity)
                h.dealId?.let { addProperty("deal_id", it) }
            })
        }
        val p = JsonObject().apply {
            addProperty("type", type); addProperty("address", address); addProperty("note", note); add("items", arr)
        }
        val o = JsonParser.parseString(api.rpc("create_reservation", JsonObject().apply { add("p", p) })).asJsonObject
        return o.get("id").asLong
    }

    suspend fun myReservations(): List<MyReservation> = list(api.rpc("my_reservations"))

    suspend fun cancelReservation(id: Long) {
        api.rpc("cancel_my_reservation", JsonObject().apply { addProperty("p_id", id) })
    }

    /** Khách tự cập nhật ngày sinh / giới tính */
    suspend fun updateProfile(birthday: String, gender: String) {
        api.rpc("update_my_profile", JsonObject().apply { addProperty("p_birthday", birthday); addProperty("p_gender", gender) })
    }

    suspend fun cancelRedemption(id: Long) {
        api.rpc("cancel_my_redemption", JsonObject().apply { addProperty("p_id", id) })
    }
}

/** Thương hiệu (bảng xem v_brands) */
data class BrandItem(val brand: String = "", val productCount: Int = 0)
