import Foundation

struct ApiError: LocalizedError {
    let message: String
    var status: Int = 0
    var errorDescription: String? { message }
}

/// Phiên đăng nhập Supabase (lưu trong Keychain)
struct Session: Codable {
    var access: String
    var refresh: String
    var expiresAt: Double   // giây kể từ 1970
}

/// Kết nối máy chủ Supabase: đăng nhập / đăng ký bằng số điện thoại, tự gia hạn phiên, gọi bảng & hàm.
/// Dùng actor để các yêu cầu đồng thời không gia hạn phiên chồng chéo nhau.
actor Api {
    static let shared = Api()

    private var session: Session? = Api.loadSession()
    private var refreshTask: Task<Void, Error>?

    static func loadSession() -> Session? {
        guard let d = Keychain.get("session") else { return nil }
        return try? JSONDecoder().decode(Session.self, from: d)
    }
    static var hasStoredSession: Bool { !(loadSession()?.refresh.isEmpty ?? true) }

    var hasSession: Bool { !(session?.refresh.isEmpty ?? true) }

    // MARK: HTTP

    private func send(_ method: String, _ path: String, body: Data?, token: String?) async throws -> (Int, Data) {
        guard let url = URL(string: Config.baseURL + path) else { throw ApiError(message: "Đường dẫn không hợp lệ") }
        var req = URLRequest(url: url)
        req.httpMethod = method
        req.timeoutInterval = 30
        req.setValue(Config.anonKey, forHTTPHeaderField: "apikey")
        req.setValue("Bearer " + (token ?? Config.anonKey), forHTTPHeaderField: "Authorization")
        req.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        req.httpBody = body
        do {
            let (data, resp) = try await URLSession.shared.data(for: req)
            return ((resp as? HTTPURLResponse)?.statusCode ?? 0, data)
        } catch {
            throw ApiError(message: "Không kết nối được máy chủ. Hãy kiểm tra mạng.")
        }
    }

    /// Lỗi máy chủ -> câu tiếng Việt dễ hiểu (giống bản Android)
    private func errorOf(_ code: Int, _ data: Data) -> ApiError {
        var msg = String(data: data, encoding: .utf8) ?? ""
        if let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            for k in ["message", "error_description", "msg", "error"] {
                if let s = o[k] as? String, !s.isEmpty { msg = s; break }
            }
        }
        if msg.isEmpty { msg = "Lỗi máy chủ (\(code))" }
        let lower = msg.lowercased()
        if lower.contains("invalid login credentials") { msg = "Sai số điện thoại hoặc mật khẩu" }
        else if lower.contains("already registered") { msg = "Số điện thoại này đã đăng ký. Hãy đăng nhập." }
        else if lower.contains("password should be") { msg = "Mật khẩu cần tối thiểu 6 ký tự" }
        else if lower.contains("jwt expired") { msg = "Phiên đăng nhập đã hết hạn, hãy đăng nhập lại" }
        else if lower.contains("user is banned") { msg = "Tài khoản đang bị khóa. Hãy liên hệ shop." }
        return ApiError(message: msg, status: code)
    }

    private func json(_ obj: Any) -> Data? { try? JSONSerialization.data(withJSONObject: obj) }

    // MARK: Đăng nhập

    private func saveSession(_ data: Data) throws {
        guard let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let access = o["access_token"] as? String
        else { throw ApiError(message: "Máy chủ không trả về phiên đăng nhập") }
        let expiresIn = (o["expires_in"] as? NSNumber)?.doubleValue ?? 3600
        let s = Session(access: access, refresh: (o["refresh_token"] as? String) ?? "", expiresAt: Date().timeIntervalSince1970 + expiresIn)
        session = s
        if let d = try? JSONEncoder().encode(s) { Keychain.set(d, for: "session") }
    }

    func clearSession() {
        session = nil
        Keychain.delete("session")
    }

    func signIn(phone: String, password: String) async throws {
        let (code, data) = try await send("POST", "/auth/v1/token?grant_type=password",
                                          body: json(["email": Config.email(of: phone), "password": password]), token: nil)
        guard (200..<300).contains(code) else { throw errorOf(code, data) }
        try saveSession(data)
    }

    /// Đăng ký tài khoản khách. Máy chủ tạo tài khoản khách (chưa xác minh) nhờ thông tin kind = customer
    func signUp(phone: String, fullName: String, password: String, birthday: String, gender: String) async throws {
        let meta: [String: Any] = ["kind": "customer", "phone": Config.normalizePhone(phone),
                                   "full_name": fullName.trimmingCharacters(in: .whitespaces), "birthday": birthday, "gender": gender]
        let body: [String: Any] = ["email": Config.email(of: phone), "password": password, "data": meta]
        let (code, data) = try await send("POST", "/auth/v1/signup", body: json(body), token: nil)
        guard (200..<300).contains(code) else { throw errorOf(code, data) }
        let o = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
        guard o["access_token"] != nil else {
            throw ApiError(message: "Đã đăng ký nhưng máy chủ đang bật xác nhận email. Hãy báo shop tắt \"Confirm email\".")
        }
        try saveSession(data)
    }

    func signOut() async {
        if let s = session { _ = try? await send("POST", "/auth/v1/logout", body: json([String: Any]()), token: s.access) }
        clearSession()
    }

    private func doRefresh() async throws {
        guard let r = session?.refresh, !r.isEmpty else {
            throw ApiError(message: "Phiên đăng nhập đã hết hạn, hãy đăng nhập lại", status: 401)
        }
        let (code, data) = try await send("POST", "/auth/v1/token?grant_type=refresh_token", body: json(["refresh_token": r]), token: nil)
        guard (200..<300).contains(code) else {
            clearSession()
            throw ApiError(message: "Phiên đăng nhập đã hết hạn, hãy đăng nhập lại", status: 401)
        }
        try saveSession(data)
    }

    /// Gia hạn phiên; nhiều yêu cầu cùng lúc chỉ gia hạn một lần
    private func refresh() async throws {
        if let t = refreshTask { return try await t.value }
        let t = Task { try await self.doRefresh() }
        refreshTask = t
        defer { refreshTask = nil }
        try await t.value
    }

    /// Mã đăng nhập gửi cho trang mini game Tiến lên (còn hạn ít nhất 20 phút); nil nếu chưa đăng nhập
    func gameToken() async throws -> String? {
        guard hasSession, let s = session else { return nil }
        if Date().timeIntervalSince1970 > s.expiresAt - 1200 { try await refresh() }
        return session?.access
    }

    /// Token người dùng (tự gia hạn trước khi hết hạn 1 phút); nil nếu chưa đăng nhập
    private func token() async throws -> String? {
        guard hasSession, let s = session else { return nil }
        if Date().timeIntervalSince1970 > s.expiresAt - 60 { try await refresh() }
        return session?.access
    }

    // MARK: Gọi máy chủ

    func call(_ method: String, _ path: String, body: Any? = nil) async throws -> Data {
        let b = body.flatMap { json($0) }
        let t = try await token()
        var (code, data) = try await send(method, path, body: b, token: t)
        if code == 401 && hasSession {
            try await refresh()
            (code, data) = try await send(method, path, body: b, token: session?.access)
        }
        guard (200..<300).contains(code) else { throw errorOf(code, data) }
        return data
    }

    func get(_ path: String) async throws -> Data { try await call("GET", path) }

    /// Đọc một trang kèm TỔNG số dòng khớp điều kiện (header Content-Range: 0-39/3437)
    func getPage(_ path: String) async throws -> (Data, Int?) {
        guard let url = URL(string: Config.baseURL + path) else { throw ApiError(message: "Đường dẫn không hợp lệ") }
        func attempt(_ t: String?) async throws -> (Int, Data, Int?) {
            var req = URLRequest(url: url)
            req.timeoutInterval = 30
            req.setValue(Config.anonKey, forHTTPHeaderField: "apikey")
            req.setValue("Bearer " + (t ?? Config.anonKey), forHTTPHeaderField: "Authorization")
            req.setValue("application/json", forHTTPHeaderField: "Accept")
            req.setValue("count=exact", forHTTPHeaderField: "Prefer")
            do {
                let (data, resp) = try await URLSession.shared.data(for: req)
                let http = resp as? HTTPURLResponse
                let total = (http?.value(forHTTPHeaderField: "Content-Range")?.split(separator: "/").last).flatMap { Int($0) }
                return (http?.statusCode ?? 0, data, total)
            } catch { throw ApiError(message: "Không kết nối được máy chủ. Hãy kiểm tra mạng.") }
        }
        var (code, data, total) = try await attempt(try await token())
        if code == 401 && hasSession { try await refresh(); (code, data, total) = try await attempt(session?.access) }
        guard (200..<300).contains(code) else { throw errorOf(code, data) }
        return (data, total)
    }

    func rpc(_ name: String, _ params: [String: Any] = [:]) async throws -> Data {
        try await call("POST", "/rest/v1/rpc/\(name)", body: params)
    }

    func changePassword(_ newPassword: String) async throws {
        _ = try await call("PUT", "/auth/v1/user", body: ["password": newPassword])
    }
}
