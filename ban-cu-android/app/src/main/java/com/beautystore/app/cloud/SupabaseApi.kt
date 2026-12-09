package com.beautystore.app.cloud

import com.beautystore.app.SettingsStore
import com.beautystore.app.i18n.tr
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

class CloudException(message: String, val status: Int = 0) : Exception(message)

/**
 * Gọi máy chủ Supabase bằng HttpURLConnection có sẵn (không cần thư viện ngoài):
 * đăng nhập / đăng ký (GoTrue), đọc ghi bảng (PostgREST), gọi hàm nghiệp vụ (RPC).
 * Tên trường JSON dạng snake_case <-> thuộc tính Kotlin camelCase do Gson tự chuyển.
 */
class SupabaseApi(private val settings: SettingsStore) {
    val gson: Gson = GsonBuilder()
        .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
        .serializeNulls()
        .create()

    private val refreshLock = Mutex()
    private val base: String get() = com.beautystore.app.CloudDefaults.normalizeUrl(settings.cloudUrl)

    companion object {
        /** Đăng nhập bằng tên đăng nhập: chuyển thành email nội bộ. Nhập email thật thì dùng nguyên. */
        fun emailOf(login: String): String {
            val s = login.trim().lowercase()
            return if (s.contains('@')) s else "$s@beautystore.app"
        }
    }

    // ---------------- HTTP ----------------

    private fun http(method: String, path: String, body: String?, token: String?, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        if (base.isBlank()) throw CloudException(tr("Chưa cấu hình máy chủ"))
        val conn = try {
            URL(base + path).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw CloudException(tr("Địa chỉ máy chủ không hợp lệ"))
        }
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 90_000
            conn.setRequestProperty("apikey", settings.cloudKey)
            // Có phiên đăng nhập: gửi token người dùng.
            // Chưa đăng nhập: khóa anon cũ (eyJ...) gửi kèm Authorization; khóa publishable mới (sb_publishable_...) chỉ gửi ở header apikey
            if (token != null) {
                conn.setRequestProperty("Authorization", "Bearer $token")
            } else if (settings.cloudKey.startsWith("eyJ")) {
                conn.setRequestProperty("Authorization", "Bearer " + settings.cloudKey)
            }
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return code to text
        } catch (e: IOException) {
            throw CloudException(tr("Không kết nối được máy chủ. Hãy kiểm tra mạng."))
        } finally {
            conn.disconnect()
        }
    }

    /** Lấy thông báo lỗi dễ hiểu từ phản hồi của máy chủ */
    private fun errorOf(code: Int, text: String): CloudException {
        val msg = try {
            val o = JsonParser.parseString(text).asJsonObject
            listOf("message", "error_description", "msg", "error").firstNotNullOfOrNull { k ->
                o.get(k)?.takeIf { it.isJsonPrimitive }?.asString
            } ?: text
        } catch (e: Exception) {
            text.ifBlank { "HTTP $code" }
        }
        val friendly = when {
            msg.contains("Invalid login credentials", true) -> tr("Sai tên đăng nhập hoặc mật khẩu")
            msg.contains("already registered", true) -> tr("Tên đăng nhập đã được dùng")
            msg.contains("duplicate key", true) && msg.contains("phone", true) -> tr("Số điện thoại đã tồn tại")
            msg.contains("duplicate key", true) && msg.contains("sku", true) -> tr("Mã SKU đã tồn tại")
            msg.contains("duplicate key", true) -> tr("Dữ liệu bị trùng với dữ liệu đã có")
            msg.contains("row-level security", true) || code == 403 -> tr("Tài khoản không có quyền thực hiện thao tác này")
            msg.contains("JWT expired", true) -> tr("Phiên đăng nhập đã hết hạn, hãy đăng nhập lại")
            msg.contains("Password should be", true) -> tr("Mật khẩu tối thiểu 6 ký tự")
            else -> msg
        }
        return CloudException(friendly, code)
    }

    // ---------------- Đăng nhập ----------------

    private fun saveSession(o: JsonObject) {
        val access = o.get("access_token")?.asString ?: throw CloudException(tr("Máy chủ không trả về phiên đăng nhập"))
        val refresh = o.get("refresh_token")?.asString ?: ""
        val expiresIn = o.get("expires_in")?.asLong ?: 3600L
        val uid = o.getAsJsonObject("user")?.get("id")?.asString ?: settings.cloudUserId
        settings.saveCloudSession(access, refresh, System.currentTimeMillis() + expiresIn * 1000, uid)
    }

    suspend fun signIn(login: String, password: String) = withContext(Dispatchers.IO) {
        val body = JsonObject().apply { addProperty("email", emailOf(login)); addProperty("password", password) }
        val (code, text) = http("POST", "/auth/v1/token?grant_type=password", body.toString(), null)
        if (code !in 200..299) throw errorOf(code, text)
        saveSession(JsonParser.parseString(text).asJsonObject)
    }

    /** Đăng ký. Trả về true nếu máy chủ cho đăng nhập ngay (đã tắt xác nhận email) */
    suspend fun signUp(username: String, fullName: String, password: String): Boolean = withContext(Dispatchers.IO) {
        val body = JsonObject().apply {
            addProperty("email", emailOf(username))
            addProperty("password", password)
            add("data", JsonObject().apply {
                addProperty("username", username.trim().lowercase().substringBefore('@'))
                addProperty("full_name", fullName.trim())
            })
        }
        val (code, text) = http("POST", "/auth/v1/signup", body.toString(), null)
        if (code !in 200..299) throw errorOf(code, text)
        val o = JsonParser.parseString(text).asJsonObject
        if (o.has("access_token")) { saveSession(o); true } else false
    }

    suspend fun signOut() = withContext(Dispatchers.IO) {
        // scope=local: chỉ đăng xuất máy này (mặc định của Supabase là đăng xuất tài khoản ở MỌI máy, kể cả web quản lý)
        try { http("POST", "/auth/v1/logout?scope=local", "{}", settings.cloudAccessToken) } catch (e: Exception) { /* bỏ qua */ }
        settings.clearCloudSession()
    }

    private suspend fun refresh() {
        val rt = settings.cloudRefreshToken
        if (rt.isBlank()) throw CloudException(tr("Phiên đăng nhập đã hết hạn, hãy đăng nhập lại"), 401)
        val body = JsonObject().apply { addProperty("refresh_token", rt) }
        val (code, text) = withContext(Dispatchers.IO) { http("POST", "/auth/v1/token?grant_type=refresh_token", body.toString(), null) }
        if (code !in 200..299) throw CloudException(tr("Phiên đăng nhập đã hết hạn, hãy đăng nhập lại"), 401)
        saveSession(JsonParser.parseString(text).asJsonObject)
    }

    /** Mã đăng nhập gửi cho trang mini game (còn hạn ít nhất 20 phút) */
    suspend fun gameToken(): String = refreshLock.withLock {
        if (settings.cloudAccessToken.isBlank()) throw CloudException(tr("Chưa đăng nhập máy chủ"), 401)
        if (System.currentTimeMillis() > settings.cloudExpiresAt - 20 * 60_000) refresh()
        settings.cloudAccessToken
    }

    /** Token còn hạn (tự gia hạn trước khi hết hạn 1 phút) */
    private suspend fun token(): String = refreshLock.withLock {
        if (settings.cloudAccessToken.isBlank()) throw CloudException(tr("Chưa đăng nhập máy chủ"), 401)
        if (System.currentTimeMillis() > settings.cloudExpiresAt - 60_000) refresh()
        settings.cloudAccessToken
    }

    val hasSession: Boolean get() = settings.cloudAccessToken.isNotBlank() && settings.cloudRefreshToken.isNotBlank()

    // ---------------- Gọi API (tự đăng nhập lại 1 lần nếu token hết hạn) ----------------

    suspend fun call(method: String, path: String, body: String? = null, headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            var (code, text) = http(method, path, body, token(), headers)
            if (code == 401) {
                refreshLock.withLock { refresh() }
                val retry = http(method, path, body, settings.cloudAccessToken, headers)
                code = retry.first; text = retry.second
            }
            if (code !in 200..299) throw errorOf(code, text)
            text
        }

    suspend fun rpc(name: String, params: JsonObject): String = call("POST", "/rest/v1/rpc/$name", params.toString())

    // ---------------- Kho file (Supabase Storage) ----------------

    private fun httpBinary(path: String, bytes: ByteArray, contentType: String, token: String): Pair<Int, String> =
        httpBinaryUrl(base + path, bytes, contentType, token)

    private fun httpBinaryUrl(fullUrl: String, bytes: ByteArray, contentType: String, token: String): Pair<Int, String> {
        val conn = URL(fullUrl).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 90_000
            conn.setRequestProperty("apikey", settings.cloudKey)
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", contentType)
            conn.setRequestProperty("x-upsert", "true")
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            return code to (stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "")
        } catch (e: IOException) {
            throw CloudException(tr("Không kết nối được máy chủ. Hãy kiểm tra mạng."))
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Gửi ảnh lên máy chủ ảnh riêng của cửa hàng ([uploadUrl] = <máy chủ>/upload?name=...).
     * Máy chủ xác minh nhân viên bằng chính token đăng nhập Supabase. Trả về đường dẫn ảnh.
     */
    suspend fun postToImageServer(uploadUrl: String, bytes: ByteArray, contentType: String): String =
        withContext(Dispatchers.IO) {
            var (code, text) = try {
                httpBinaryUrl(uploadUrl, bytes, contentType, token())
            } catch (e: CloudException) {
                throw CloudException(tr("Không kết nối được máy chủ ảnh (kiểm tra mạng)"))
            }
            if (code == 401) {
                refreshLock.withLock { refresh() }
                val retry = httpBinaryUrl(uploadUrl, bytes, contentType, settings.cloudAccessToken)
                code = retry.first; text = retry.second
            }
            val o = try { com.google.gson.JsonParser.parseString(text).asJsonObject } catch (e: Exception) { null }
            if (code !in 200..299) {
                throw CloudException(o?.get("error")?.asString ?: tr("Máy chủ ảnh báo lỗi (mã %s)", code), code)
            }
            o?.get("url")?.asString ?: throw CloudException(tr("Máy chủ ảnh trả về dữ liệu không hợp lệ"))
        }

    /** Tải file lên kho [bucket] tại [objectPath] -> đường dẫn công khai của file */
    suspend fun uploadObject(bucket: String, objectPath: String, bytes: ByteArray, contentType: String): String =
        withContext(Dispatchers.IO) {
            if (base.isBlank()) throw CloudException(tr("Chưa cấu hình máy chủ"))
            val path = "/storage/v1/object/$bucket/$objectPath"
            var (code, text) = httpBinary(path, bytes, contentType, token())
            if (code == 401) {
                refreshLock.withLock { refresh() }
                val retry = httpBinary(path, bytes, contentType, settings.cloudAccessToken)
                code = retry.first; text = retry.second
            }
            if (code !in 200..299) {
                if (text.contains("row-level security", true) || code == 403) {
                    throw CloudException(tr("Tài khoản không có quyền tải ảnh lên (hãy chạy lại schema.sql mới nhất)"), code)
                }
                if (text.contains("Bucket not found", true)) throw CloudException(tr("Máy chủ chưa có kho ảnh (hãy chạy lại schema.sql mới nhất)"), code)
                throw errorOf(code, text)
            }
            "$base/storage/v1/object/public/$bucket/$objectPath"
        }

    suspend fun get(path: String): String = call("GET", path)

    /** Thêm dòng, trả về dòng vừa tạo */
    suspend fun insert(table: String, row: JsonObject): JsonObject {
        val text = call("POST", "/rest/v1/$table", row.toString(), mapOf("Prefer" to "return=representation"))
        return JsonParser.parseString(text).asJsonArray[0].asJsonObject
    }

    /** Thêm hoặc cập nhật theo khóa (chỉ các cột có trong row được cập nhật) */
    suspend fun upsert(table: String, row: JsonObject, onConflict: String = "id"): JsonObject? {
        val text = call(
            "POST", "/rest/v1/$table?on_conflict=$onConflict", row.toString(),
            mapOf("Prefer" to "resolution=merge-duplicates,return=representation")
        )
        return JsonParser.parseString(text).asJsonArray.firstOrNull()?.asJsonObject
    }

    suspend fun delete(table: String, id: Long) {
        call("DELETE", "/rest/v1/$table?id=eq.$id")
    }

    suspend fun updatePassword(newPassword: String) {
        call("PUT", "/auth/v1/user", JsonObject().apply { addProperty("password", newPassword) }.toString())
    }

    /** Kiểm tra địa chỉ + khóa (không cần đăng nhập) */
    suspend fun ping(url: String, key: String) = withContext(Dispatchers.IO) {
        val conn = URL(com.beautystore.app.CloudDefaults.normalizeUrl(url) + "/auth/v1/settings").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("apikey", key.trim())
            val code = conn.responseCode
            if (code !in 200..299) throw CloudException(tr("Máy chủ từ chối kết nối (mã %s). Kiểm tra lại khóa anon.", code), code)
        } catch (e: IOException) {
            throw CloudException(tr("Không kết nối được máy chủ. Kiểm tra địa chỉ và mạng."))
        } finally {
            conn.disconnect()
        }
    }
}
