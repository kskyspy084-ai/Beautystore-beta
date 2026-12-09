package com.beautystore.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.beautystore.app.data.LoyaltyConfig
import com.beautystore.app.data.PaymentMethod
import com.beautystore.app.data.StoreInfo
import com.beautystore.app.i18n.I18n
import com.beautystore.app.i18n.Lang
import com.beautystore.app.ui.theme.AccentColor
import com.beautystore.app.ui.theme.ThemeMode
import java.util.Locale

/** Cài đặt giao diện & ngôn ngữ, lưu trong SharedPreferences, áp dụng ngay khi thay đổi */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    companion object {
        val FONT_SCALES = listOf(0.9f, 1.0f, 1.15f, 1.3f)
        val FONT_SCALE_LABELS = listOf("Nhỏ", "Vừa", "Lớn", "Rất lớn")
        val EXPIRY_WARNING_OPTIONS = listOf(30, 60, 90, 120, 180)
        const val DEFAULT_EXPIRY_WARNING_DAYS = 90
    }

    private fun defaultLang(): Lang =
        if (Locale.getDefault().language == "vi") Lang.VI else Lang.EN

    var language by mutableStateOf(
        prefs.getString("lang", null)?.let { code -> Lang.entries.firstOrNull { it.code == code } } ?: defaultLang()
    )
        private set

    var themeMode by mutableStateOf(
        prefs.getString("theme_mode", null)?.let { n -> ThemeMode.entries.firstOrNull { it.name == n } } ?: ThemeMode.SYSTEM
    )
        private set

    var accent by mutableStateOf(
        prefs.getString("accent", null)?.let { n -> AccentColor.entries.firstOrNull { it.name == n } } ?: AccentColor.ROSE
    )
        private set

    var fontScale by mutableStateOf(prefs.getFloat("font_scale", 1.0f))
        private set

    /** Sản phẩm còn hạn sử dụng dưới số ngày này sẽ được cảnh báo ở trang đầu */
    var expiryWarningDays by mutableStateOf(prefs.getInt("expiry_warning_days", DEFAULT_EXPIRY_WARNING_DAYS))
        private set

    // ---------- Tích điểm ----------
    var loyaltyConfig by mutableStateOf(readLoyaltyConfig())
        private set

    private fun readLoyaltyConfig(): LoyaltyConfig {
        val raw = prefs.getString("loyalty_config", null) ?: return LoyaltyConfig()
        return try {
            com.google.gson.Gson().fromJson(raw, LoyaltyConfig::class.java) ?: LoyaltyConfig()
        } catch (e: Exception) {
            LoyaltyConfig()
        }
    }

    fun updateLoyaltyConfig(cfg: LoyaltyConfig) {
        loyaltyConfig = cfg
        val raw = com.google.gson.Gson().toJson(cfg)
        prefs.edit().putString("loyalty_config", raw).apply()
        onSharedSettingChanged?.invoke("loyalty", raw)
    }

    // ---------- Đăng nhập ----------
    /** Tự động đăng nhập: tên tài khoản được ghi nhớ ("" = không tự đăng nhập) */
    var autoLoginUser: String
        get() = prefs.getString("auto_login_user", "") ?: ""
        set(v) { prefs.edit().putString("auto_login_user", v).apply() }

    /** Trạng thái ô "Tự động đăng nhập" lần trước */
    var autoLoginChecked: Boolean
        get() = prefs.getBoolean("auto_login_checked", false)
        set(v) { prefs.edit().putBoolean("auto_login_checked", v).apply() }

    /** Tài khoản máy chủ đã đăng nhập trên máy này (tên đăng nhập, họ tên) - để chọn nhanh */
    fun recentLogins(): List<Pair<String, String>> =
        (prefs.getString("recent_logins", "") ?: "").split("\n")
            .filter { it.contains('\t') }
            .map { it.substringBefore('\t') to it.substringAfter('\t') }

    fun addRecentLogin(username: String, fullName: String) {
        val list = listOf(username to fullName) + recentLogins().filter { it.first != username }
        prefs.edit().putString("recent_logins", list.take(8).joinToString("\n") { "${it.first}\t${it.second}" }).apply()
    }

    // ---------- Máy chủ (Supabase) ----------
    var cloudUrl by mutableStateOf(
        CloudDefaults.normalizeUrl(prefs.getString("cloud_url", null)?.takeIf { it.isNotBlank() } ?: CloudDefaults.URL)
    )
        private set
    var cloudKey by mutableStateOf(prefs.getString("cloud_key", null)?.takeIf { it.isNotBlank() } ?: CloudDefaults.KEY)
        private set

    /** Đang ở chế độ máy chủ (đọc một lần khi khởi động; đổi chế độ cần khởi động lại) */
    val cloudEnabled: Boolean = prefs.getBoolean("cloud_enabled", false)

    fun saveCloudConfig(url: String, key: String) {
        cloudUrl = CloudDefaults.normalizeUrl(url)
        cloudKey = key.trim()
        prefs.edit().putString("cloud_url", cloudUrl).putString("cloud_key", cloudKey).apply()
    }

    fun setCloudEnabled(value: Boolean) {
        prefs.edit().putBoolean("cloud_enabled", value).commit()
    }

    // Phiên đăng nhập máy chủ
    val cloudAccessToken: String get() = prefs.getString("cloud_access", "") ?: ""
    val cloudRefreshToken: String get() = prefs.getString("cloud_refresh", "") ?: ""
    val cloudExpiresAt: Long get() = prefs.getLong("cloud_expires", 0L)
    val cloudUserId: String get() = prefs.getString("cloud_uid", "") ?: ""

    fun saveCloudSession(access: String, refresh: String, expiresAt: Long, uid: String) {
        prefs.edit().putString("cloud_access", access).putString("cloud_refresh", refresh)
            .putLong("cloud_expires", expiresAt).putString("cloud_uid", uid).commit()
    }

    fun clearCloudSession() {
        prefs.edit().remove("cloud_access").remove("cloud_refresh").remove("cloud_expires").remove("cloud_uid").commit()
    }

    /** Con trỏ đồng bộ (JSON) + thời điểm đồng bộ gần nhất */
    var syncCursors: String
        get() = prefs.getString("sync_cursors", "") ?: ""
        set(v) { prefs.edit().putString("sync_cursors", v).apply() }
    /** Định dạng con trỏ đồng bộ (tăng khi thêm bảng mới cần đồng bộ lại từ đầu) */
    /** Mã phiên dữ liệu của máy chủ đã nhận (đổi khi máy chủ bị làm sạch -> app tự tải lại toàn bộ) */
    var dataEpoch: String
        get() = prefs.getString("data_epoch", "") ?: ""
        set(v) { prefs.edit().putString("data_epoch", v).apply() }

    var syncFormat: Int
        get() = prefs.getInt("sync_format", 1)
        set(v) { prefs.edit().putInt("sync_format", v).apply() }
    var lastSyncAt by mutableStateOf(prefs.getLong("last_sync_at", 0L))
        private set

    fun markSynced(time: Long) {
        lastSyncAt = time
        prefs.edit().putLong("last_sync_at", time).apply()
    }

    /** Gọi khi cài đặt dùng chung của cửa hàng thay đổi trên máy này (để đẩy lên máy chủ) */
    var onSharedSettingChanged: ((key: String, value: String) -> Unit)? = null
    private val json = com.google.gson.Gson()

    /** Áp dụng cài đặt dùng chung nhận từ máy chủ (không đẩy ngược lại) */
    /** Máy chủ ảnh riêng: Cloudflare Worker + R2 (rỗng = kho ảnh Supabase); quản trị viên cấu hình trên web */
    var imageServerUrl by mutableStateOf(prefs.getString("image_server", "") ?: "")
        private set

    fun applyRemoteSetting(key: String, value: String) {
        try {
            when (key) {
                "image_server" -> {
                    imageServerUrl = value.trim().trim('"').trimEnd('/')
                    prefs.edit().putString("image_server", imageServerUrl).apply()
                }
                "store_info" -> {
                    val o = json.fromJson(value, StoreInfo::class.java) ?: return
                    @Suppress("SENSELESS_COMPARISON")
                    storeInfo = StoreInfo(o.name ?: "", o.address ?: "", o.taxCode ?: "", o.location ?: "", o.representative ?: "")
                    prefs.edit().putString("store_name", storeInfo.name).putString("store_address", storeInfo.address)
                        .putString("store_tax_code", storeInfo.taxCode).putString("store_location", storeInfo.location)
                        .putString("store_representative", storeInfo.representative).apply()
                }
                "bill" -> {
                    val o = json.fromJson(value, com.google.gson.JsonObject::class.java)
                    storePhone = o.get("phone")?.asString ?: ""
                    billFooter = o.get("footer")?.asString ?: ""
                    prefs.edit().putString("store_phone", storePhone).putString("bill_footer", billFooter).apply()
                }
                "tax" -> {
                    val o = json.fromJson(value, com.google.gson.JsonObject::class.java)
                    vatPercent = o.get("vat")?.asDouble ?: vatPercent
                    pitPercent = o.get("pit")?.asDouble ?: pitPercent
                    pitThreshold = o.get("threshold")?.asLong ?: pitThreshold
                    o.getAsJsonArray("methods")?.let { arr -> taxMethods = arr.map { it.asString }.toSet() }
                    prefs.edit().putFloat("tax_vat_percent", vatPercent.toFloat()).putFloat("tax_pit_percent", pitPercent.toFloat())
                        .putLong("tax_pit_threshold", pitThreshold).putString("tax_methods", taxMethods.joinToString("|")).apply()
                }
                "loyalty" -> {
                    val cfg = json.fromJson(value, LoyaltyConfig::class.java) ?: return
                    loyaltyConfig = cfg
                    prefs.edit().putString("loyalty_config", value).apply()
                }
                "expiry_warning_days" -> value.trim().toIntOrNull()?.let {
                    expiryWarningDays = it
                    prefs.edit().putInt("expiry_warning_days", it).apply()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun taxJson(): String = com.google.gson.JsonObject().apply {
        addProperty("vat", vatPercent); addProperty("pit", pitPercent); addProperty("threshold", pitThreshold)
        add("methods", com.google.gson.JsonArray().also { a -> taxMethods.forEach { a.add(it) } })
    }.toString()

    private fun billJson(): String = com.google.gson.JsonObject().apply {
        addProperty("phone", storePhone); addProperty("footer", billFooter)
    }.toString()

    /** Toàn bộ cài đặt dùng chung (để đẩy lên máy chủ lần đầu) */
    fun sharedSettings(): Map<String, String> = mapOf(
        "store_info" to json.toJson(storeInfo),
        "bill" to billJson(),
        "tax" to taxJson(),
        "expiry_warning_days" to expiryWarningDays.toString(),
        "loyalty" to json.toJson(loyaltyConfig)
    )

    /** Đang dùng database demo (đọc một lần khi khởi động ứng dụng) */
    val demoMode: Boolean = prefs.getBoolean("demo_mode", false)

    /** Đổi chế độ demo. Dùng commit() vì ngay sau đó ứng dụng khởi động lại */
    fun setDemoMode(value: Boolean) {
        prefs.edit().putBoolean("demo_mode", value).commit()
    }

    // ---------- Thông tin hộ kinh doanh & cấu hình sổ doanh thu thuế (S2a-HKD) ----------
    var storeInfo by mutableStateOf(
        StoreInfo(
            name = prefs.getString("store_name", "") ?: "",
            address = prefs.getString("store_address", "") ?: "",
            taxCode = prefs.getString("store_tax_code", "") ?: "",
            location = prefs.getString("store_location", "") ?: "",
            representative = prefs.getString("store_representative", "") ?: ""
        )
    )
        private set

    /** Tỷ lệ thuế (%) tính trên tổng số tiền của sổ */
    var vatPercent by mutableStateOf(prefs.getFloat("tax_vat_percent", 1.5f).toDouble())
        private set
    var pitPercent by mutableStateOf(prefs.getFloat("tax_pit_percent", 0.5f).toDouble())
        private set

    /** Ngưỡng doanh thu cả năm không phải nộp thuế TNCN (mặc định 1 tỷ đồng) */
    var pitThreshold by mutableStateOf(prefs.getLong("tax_pit_threshold", 1_000_000_000L))
        private set

    /** Hình thức thanh toán được tính vào sổ (mặc định: chuyển khoản + quẹt thẻ) */
    var taxMethods by mutableStateOf(
        prefs.getString("tax_methods", null)?.split("|")?.filter { it.isNotBlank() }?.toSet()
            ?: setOf(PaymentMethod.TRANSFER, PaymentMethod.CARD)
    )
        private set

    /** Số điện thoại cửa hàng và lời cảm ơn in cuối bill */
    var storePhone by mutableStateOf(prefs.getString("store_phone", "") ?: "")
        private set
    var billFooter by mutableStateOf(prefs.getString("bill_footer", "") ?: "")
        private set

    fun updateBillInfo(phone: String, footer: String) {
        storePhone = phone
        billFooter = footer
        prefs.edit().putString("store_phone", phone).putString("bill_footer", footer).apply()
        onSharedSettingChanged?.invoke("bill", billJson())
    }

    fun updateStoreInfo(info: StoreInfo) {
        storeInfo = info
        prefs.edit()
            .putString("store_name", info.name).putString("store_address", info.address)
            .putString("store_tax_code", info.taxCode).putString("store_location", info.location)
            .putString("store_representative", info.representative)
            .apply()
        onSharedSettingChanged?.invoke("store_info", json.toJson(info))
    }

    fun updateTaxConfig(vat: Double, pit: Double, threshold: Long, methods: Set<String>) {
        vatPercent = vat
        pitPercent = pit
        pitThreshold = threshold
        taxMethods = methods
        prefs.edit()
            .putFloat("tax_vat_percent", vat.toFloat()).putFloat("tax_pit_percent", pit.toFloat())
            .putLong("tax_pit_threshold", threshold)
            .putString("tax_methods", methods.joinToString("|"))
            .apply()
        onSharedSettingChanged?.invoke("tax", taxJson())
    }

    /** Yêu cầu xóa database demo ở lần khởi động tới (không xóa được khi đang mở) */
    fun requestDeleteDemo() {
        prefs.edit().putBoolean("delete_demo", true).commit()
    }

    fun consumeDeleteDemo(): Boolean {
        val v = prefs.getBoolean("delete_demo", false)
        if (v) prefs.edit().putBoolean("delete_demo", false).commit()
        return v
    }

    fun updateExpiryWarningDays(value: Int) {
        expiryWarningDays = value
        prefs.edit().putInt("expiry_warning_days", value).apply()
        onSharedSettingChanged?.invoke("expiry_warning_days", value.toString())
    }

    init {
        I18n.lang = language
    }

    fun updateLanguage(value: Lang) {
        language = value
        I18n.lang = value
        prefs.edit().putString("lang", value.code).apply()
    }

    fun updateThemeMode(value: ThemeMode) {
        themeMode = value
        prefs.edit().putString("theme_mode", value.name).apply()
    }

    fun updateAccent(value: AccentColor) {
        accent = value
        prefs.edit().putString("accent", value.name).apply()
    }

    fun updateFontScale(value: Float) {
        fontScale = value
        prefs.edit().putFloat("font_scale", value).apply()
    }

    fun resetAppearance() {
        updateThemeMode(ThemeMode.SYSTEM)
        updateAccent(AccentColor.ROSE)
        updateFontScale(1.0f)
    }
}

/** Máy chủ mặc định của cửa hàng (sửa được trong Thêm › Kết nối máy chủ) */
object CloudDefaults {
    const val URL = "https://ystqiqkcyiwonkajkgfm.supabase.co"
    /** Khóa anon là khóa công khai (được phép nằm trong ứng dụng); dữ liệu được bảo vệ bằng phân quyền trên máy chủ */
    const val KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InlzdHFpcWtjeWl3b25rYWprZ2ZtIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTE5MzY2MDIsImV4cCI6MjEwNzUxMjYwMn0.JEO_XQbOqxUxiGhosplnyfddHYdPchgRecEJX1yrXc4"

    /** Bỏ phần đuôi /rest/v1, /auth/v1 và dấu / thừa: ứng dụng tự nối các đường dẫn này */
    fun normalizeUrl(raw: String): String {
        var s = raw.trim().trimEnd('/')
        listOf("/rest/v1", "/auth/v1").forEach { s = s.removeSuffix(it).trimEnd('/') }
        return s
    }
}
