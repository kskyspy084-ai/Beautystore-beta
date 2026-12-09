import Foundation
import SwiftUI

/// Định dạng tiền, ngày, ngày sinh (giống bản Android)
enum Fmt {
    private static let money: NumberFormatter = {
        let f = NumberFormatter()
        f.numberStyle = .decimal
        f.groupingSeparator = "."
        f.decimalSeparator = ","
        f.maximumFractionDigits = 0
        return f
    }()
    private static let day: DateFormatter = { let f = DateFormatter(); f.dateFormat = "dd/MM/yyyy"; return f }()
    private static let dayTime: DateFormatter = { let f = DateFormatter(); f.dateFormat = "dd/MM/yyyy HH:mm"; return f }()

    /// 496000 -> "496.000 đ"
    static func vnd(_ v: Int?) -> String { (money.string(from: NSNumber(value: v ?? 0)) ?? "\(v ?? 0)") + " đ" }
    static func num(_ v: Int?) -> String { money.string(from: NSNumber(value: v ?? 0)) ?? "\(v ?? 0)" }
    /// Mili-giây (máy chủ) -> ngày
    static func date(_ ms: Int?) -> String { guard let ms else { return "" }; return day.string(from: Date(timeIntervalSince1970: Double(ms) / 1000)) }
    static func dateTime(_ ms: Int?) -> String { guard let ms else { return "" }; return dayTime.string(from: Date(timeIntervalSince1970: Double(ms) / 1000)) }
    static func mult(_ m: Double?) -> String {
        let v = m ?? 1
        return v == v.rounded() ? String(Int(v)) : String(format: "%.1f", v).replacingOccurrences(of: ".", with: ",")
    }
    /// 1.200.000 -> "1,2tr"; 350.000 -> "350k"
    static func short(_ v: Int?) -> String {
        let n = Double(v ?? 0)
        if n >= 1_000_000 { return mult(n / 1_000_000) + "tr" }
        if n >= 1_000 { return String(Int(n / 1_000)) + "k" }
        return String(Int(n))
    }
    static var nowMs: Int { Int(Date().timeIntervalSince1970 * 1000) }
}

/// Ngày sinh: lưu "1995-03-14" / "0000-03-14" (không rõ năm); nhập / hiện "14/03/1995" hoặc "14/03"
enum Birthday {
    /// Ô nhập ngày sinh: chỉ cần gõ số, tự chèn "/" ("02" → "02/", "0213" → "02/13/", "02131984" → "02/13/1984").
    /// Xóa lùi không bị chèn lại "/"; gõ "2/" tự thành "02/".
    static func mask(_ value: String, prev: String = "") -> String {
        var parts = value.components(separatedBy: "/")
        if parts.count > 1 { for i in 0..<min(2, parts.count - 1) { let d = parts[i].filter { $0.isASCII && $0.isNumber }; if d.count == 1 { parts[i] = "0" + d } } }
        let d = String(parts.joined().filter { $0.isASCII && $0.isNumber }.prefix(8))
        let adding = value.count > prev.count
        var s = String(d.prefix(2))
        if d.count > 2 || (adding && d.count == 2) { s += "/" + String(d.dropFirst(2).prefix(2)) }
        if d.count > 4 || (adding && d.count == 4) { s += "/" + String(d.dropFirst(4)) }
        return s
    }
    /// Binding cho TextField: tự định dạng khi gõ
    static func binding(_ b: Binding<String>) -> Binding<String> {
        Binding(get: { b.wrappedValue }, set: { b.wrappedValue = mask($0, prev: b.wrappedValue) })
    }
    static func parse(_ input: String) -> String? {
        let s = input.trimmingCharacters(in: .whitespaces)
        if s.isEmpty { return "" }
        let p = s.split(whereSeparator: { "/-. ".contains($0) }).map(String.init)
        guard (2...3).contains(p.count), p.allSatisfy({ $0.allSatisfy(\.isNumber) }),
              let d = Int(p[0]), let m = Int(p[1]) else { return nil }
        let now = Calendar.current.component(.year, from: Date())
        var y = p.count == 3 ? (Int(p[2]) ?? -1) : 0
        if p.count == 3 && p[2].count <= 2 { y += y > now % 100 ? 1900 : 2000 }
        guard (1...12).contains(m), (1...31).contains(d), y == 0 || (1900...now).contains(y) else { return nil }
        var comps = DateComponents(); comps.year = y == 0 ? 2000 : y; comps.month = m; comps.day = d
        guard let date = Calendar.current.date(from: comps), Calendar.current.component(.day, from: date) == d else { return nil }
        return String(format: "%04d-%02d-%02d", y, m, d)
    }

    static func format(_ b: String?) -> String {
        let parts = (b ?? "").split(separator: "-").map(String.init)
        guard parts.count == 3, parts[0].count == 4 else { return "" }
        return parts[0] == "0000" ? "\(parts[2])/\(parts[1])" : "\(parts[2])/\(parts[1])/\(parts[0])"
    }

    static func isToday(_ b: String?) -> Bool {
        let parts = (b ?? "").split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return false }
        let c = Calendar.current.dateComponents([.month, .day], from: Date())
        return parts[1] == c.month && parts[2] == c.day
    }
}

let GENDERS: [(code: String, label: String)] = [("FEMALE", "Nữ"), ("MALE", "Nam"), ("OTHER", "Khác")]
func genderLabel(_ g: String?) -> String { GENDERS.first { $0.code == g }?.label ?? "" }
