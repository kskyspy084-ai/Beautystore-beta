import Foundation

/// Máy chủ Supabase - CÙNG máy chủ với app quản lý, web và app khách Android.
/// Khóa anon là khóa công khai; dữ liệu được bảo vệ bằng phân quyền trên máy chủ.
enum Config {
    static let baseURL = "https://ystqiqkcyiwonkajkgfm.supabase.co"
    static let anonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InlzdHFpcWtjeWl3b25rYWprZ2ZtIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTE5MzY2MDIsImV4cCI6MjEwNzUxMjYwMn0.JEO_XQbOqxUxiGhosplnyfddHYdPchgRecEJX1yrXc4"

    /// Email nội bộ của tài khoản khách (giống bản Android: {sđt}@khach.beautystore.app)
    static func email(of phone: String) -> String { normalizePhone(phone) + "@khach.beautystore.app" }

    /// "0901 234 567" / "+84901234567" -> "0901234567"
    static func normalizePhone(_ raw: String) -> String {
        var d = raw.filter(\.isNumber)
        if d.hasPrefix("84") && d.count == 11 { d = "0" + d.dropFirst(2) }
        if d.count == 9 && !d.hasPrefix("0") { d = "0" + d }
        return d
    }
}
