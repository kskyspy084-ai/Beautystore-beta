import Foundation

/// Máy chủ Supabase - CÙNG máy chủ với app quản lý Android, web và app khách.
enum Config {
    static let baseURL = "https://ystqiqkcyiwonkajkgfm.supabase.co"
    static let anonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InlzdHFpcWtjeWl3b25rYWprZ2ZtIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTE5MzY2MDIsImV4cCI6MjEwNzUxMjYwMn0.JEO_XQbOqxUxiGhosplnyfddHYdPchgRecEJX1yrXc4"

    /// Tên đăng nhập nhân viên -> email nội bộ (giống Android / web): "lan" -> "lan@beautystore.app"
    static func email(of login: String) -> String {
        let s = login.trimmingCharacters(in: .whitespaces).lowercased()
        return s.contains("@") ? s : s + "@beautystore.app"
    }

    static func normalizePhone(_ raw: String) -> String {
        var d = raw.filter(\.isNumber)
        if d.hasPrefix("84") && d.count == 11 { d = "0" + d.dropFirst(2) }
        if d.count == 9 && !d.hasPrefix("0") { d = "0" + d }
        return d
    }
}
