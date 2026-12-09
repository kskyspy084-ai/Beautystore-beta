package com.beautystore.customer.data

import android.content.Context
import com.google.gson.FieldNamingPolicy
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class ApiException(message: String, val status: Int = 0) : Exception(message)

/**
 * Kết nối máy chủ Supabase (cùng máy chủ với ứng dụng quản lý).
 * Khóa anon là khóa công khai; dữ liệu được bảo vệ bằng phân quyền trên máy chủ.
 */
class Api(context: Context) {
    companion object {
        const val BASE_URL = "https://ystqiqkcyiwonkajkgfm.supabase.co"
        const val ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InlzdHFpcWtjeWl3b25rYWprZ2ZtIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTE5MzY2MDIsImV4cCI6MjEwNzUxMjYwMn0.JEO_XQbOqxUxiGhosplnyfddHYdPchgRecEJX1yrXc4"

        /** 0901 234 567 / +84901234567 -> 0901234567 */
        fun normalizePhone(raw: String): String {
            var d = raw.filter { it.isDigit() }
            if (d.startsWith("84") && d.length == 11) d = "0" + d.substring(2)
            if (d.length == 9 && !d.startsWith("0")) d = "0$d"
            return d
        }

        /** Email nội bộ của tài khoản khách (khác miền với tài khoản nhân viên) */
        fun emailOf(phone: String) = normalizePhone(phone) + "@khach.beautystore.app"

        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    }

    val gson: Gson = GsonBuilder().setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES).create()
    private val prefs = context.getSharedPreferences("customer_session", Context.MODE_PRIVATE)
    private val lock = Mutex()

    private val accessToken: String get() = prefs.getString("access", "") ?: ""
    private val refreshToken: String get() = prefs.getString("refresh", "") ?: ""
    private val expiresAt: Long get() = prefs.getLong("expires", 0L)
    val hasSession: Boolean get() = refreshToken.isNotBlank()

    // ---------------- HTTP ----------------

    /** Tổng số dòng của lần đọc có yêu cầu đếm (header Content-Range: 0-39/3437), theo từng luồng gọi */
    private val lastTotal = ThreadLocal<Int?>()

    private fun http(method: String, path: String, body: String?, token: String?, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val conn = URL(BASE_URL + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("apikey", ANON_KEY)
            conn.setRequestProperty("Authorization", "Bearer " + (token ?: ANON_KEY))
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            if (headers.containsKey("Prefer")) lastTotal.set(conn.getHeaderField("Content-Range")?.substringAfter('/')?.toIntOrNull())
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return code to (stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "")
        } catch (e: IOException) {
            throw ApiException("Không kết nối được máy chủ. Hãy kiểm tra mạng.")
        } catch (e: SecurityException) {
            throw ApiException("Ứng dụng chưa được cấp quyền truy cập mạng.")
        } finally {
            conn.disconnect()
        }
    }

    private fun errorOf(code: Int, text: String): ApiException {
        val msg = try {
            val o = JsonParser.parseString(text).asJsonObject
            listOf("message", "error_description", "msg", "error").firstNotNullOfOrNull { k ->
                o.get(k)?.takeIf { it.isJsonPrimitive }?.asString
            } ?: text
        } catch (e: Exception) {
            text.ifBlank { "Lỗi máy chủ ($code)" }
        }
        val friendly = when {
            msg.contains("Invalid login credentials", true) -> "Sai số điện thoại hoặc mật khẩu"
            msg.contains("already registered", true) -> "Số điện thoại này đã đăng ký. Hãy đăng nhập."
            msg.contains("Password should be", true) -> "Mật khẩu cần tối thiểu 6 ký tự"
            msg.contains("JWT expired", true) -> "Phiên đăng nhập đã hết hạn, hãy đăng nhập lại"
            else -> msg
        }
        return ApiException(friendly, code)
    }

    // ---------------- Đăng nhập ----------------

    private fun saveSession(o: JsonObject) {
        val access = o.get("access_token")?.asString ?: throw ApiException("Máy chủ không trả về phiên đăng nhập")
        prefs.edit()
            .putString("access", access)
            .putString("refresh", o.get("refresh_token")?.asString ?: "")
            .putLong("expires", System.currentTimeMillis() + (o.get("expires_in")?.asLong ?: 3600L) * 1000)
            .apply()
    }

    fun clearSession() {
        prefs.edit().clear().apply()
    }

    suspend fun signIn(phone: String, password: String) = withContext(Dispatchers.IO) {
        val body = JsonObject().apply { addProperty("email", emailOf(phone)); addProperty("password", password) }
        val (code, text) = http("POST", "/auth/v1/token?grant_type=password", body.toString(), null)
        if (code !in 200..299) throw errorOf(code, text)
        saveSession(JsonParser.parseString(text).asJsonObject)
    }

    /** Đăng ký tài khoản khách. Máy chủ tạo tài khoản khách (chưa xác minh) nhờ thông tin kind = customer */
    suspend fun signUp(phone: String, fullName: String, password: String, birthday: String = "", gender: String = "") = withContext(Dispatchers.IO) {
        val body = JsonObject().apply {
            addProperty("email", emailOf(phone))
            addProperty("password", password)
            add("data", JsonObject().apply {
                addProperty("kind", "customer")
                addProperty("phone", normalizePhone(phone))
                addProperty("full_name", fullName.trim())
                addProperty("birthday", birthday)
                addProperty("gender", gender)
            })
        }
        val (code, text) = http("POST", "/auth/v1/signup", body.toString(), null)
        if (code !in 200..299) throw errorOf(code, text)
        val o = JsonParser.parseString(text).asJsonObject
        if (!o.has("access_token")) throw ApiException("Đã đăng ký nhưng máy chủ đang bật xác nhận email. Hãy báo shop tắt \"Confirm email\".")
        saveSession(o)
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        try { http("POST", "/auth/v1/logout", "{}", accessToken) } catch (e: Exception) { /* bỏ qua */ }
        clearSession()
    }

    private suspend fun refresh() {
        if (refreshToken.isBlank()) throw ApiException("Phiên đăng nhập đã hết hạn, hãy đăng nhập lại", 401)
        val body = JsonObject().apply { addProperty("refresh_token", refreshToken) }
        val (code, text) = withContext(Dispatchers.IO) { http("POST", "/auth/v1/token?grant_type=refresh_token", body.toString(), null) }
        if (code !in 200..299) {
            clearSession()
            throw ApiException("Phiên đăng nhập đã hết hạn, hãy đăng nhập lại", 401)
        }
        saveSession(JsonParser.parseString(text).asJsonObject)
    }

    /** Mã đăng nhập gửi cho trang mini game (còn hạn ít nhất 20 phút); null nếu chưa đăng nhập */
    suspend fun gameToken(): String? = lock.withLock {
        if (!hasSession) return@withLock null
        if (System.currentTimeMillis() > expiresAt - 20 * 60_000) refresh()
        accessToken
    }

    /** Token người dùng (tự gia hạn); null nếu chưa đăng nhập (xem danh mục công khai) */
    private suspend fun token(): String? = lock.withLock {
        if (!hasSession) return@withLock null
        if (System.currentTimeMillis() > expiresAt - 60_000) refresh()
        accessToken
    }

    suspend fun call(method: String, path: String, body: String? = null): String = withContext(Dispatchers.IO) {
        var (code, text) = http(method, path, body, token())
        if (code == 401 && hasSession) {
            lock.withLock { refresh() }
            val retry = http(method, path, body, accessToken)
            code = retry.first; text = retry.second
        }
        if (code !in 200..299) throw errorOf(code, text)
        text
    }

    suspend fun get(path: String): String = call("GET", path)

    /** Đọc một trang kèm TỔNG số dòng khớp điều kiện (để hiện "3.437 sản phẩm" và tải tiếp khi cuộn) */
    suspend fun getPage(path: String): Pair<String, Int?> = withContext(Dispatchers.IO) {
        val h = mapOf("Prefer" to "count=exact")
        var (code, text) = http("GET", path, null, token(), h)
        if (code == 401 && hasSession) {
            lock.withLock { refresh() }
            val retry = http("GET", path, null, accessToken, h)
            code = retry.first; text = retry.second
        }
        if (code !in 200..299) throw errorOf(code, text)
        text to lastTotal.get()
    }

    suspend fun rpc(name: String, params: JsonObject = JsonObject()): String = call("POST", "/rest/v1/rpc/$name", params.toString())

    suspend fun changePassword(newPassword: String) {
        call("PUT", "/auth/v1/user", JsonObject().apply { addProperty("password", newPassword) }.toString())
    }
}
