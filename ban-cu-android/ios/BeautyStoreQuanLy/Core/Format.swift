import Foundation

enum Fmt {
    private static let money: NumberFormatter = {
        let f = NumberFormatter(); f.numberStyle = .decimal; f.groupingSeparator = "."; f.decimalSeparator = ","; f.maximumFractionDigits = 0; return f
    }()
    private static let day: DateFormatter = { let f = DateFormatter(); f.dateFormat = "dd/MM/yyyy"; return f }()
    private static let dayTime: DateFormatter = { let f = DateFormatter(); f.dateFormat = "dd/MM/yyyy HH:mm"; return f }()

    static func vnd(_ v: Int?) -> String { num(v) + " đ" }
    static func num(_ v: Int?) -> String { money.string(from: NSNumber(value: v ?? 0)) ?? "\(v ?? 0)" }
    static func date(_ ms: Int?) -> String { guard let ms else { return "" }; return day.string(from: Date(timeIntervalSince1970: Double(ms) / 1000)) }
    static func dateTime(_ ms: Int?) -> String { guard let ms else { return "" }; return dayTime.string(from: Date(timeIntervalSince1970: Double(ms) / 1000)) }
    static var nowMs: Int { Int(Date().timeIntervalSince1970 * 1000) }
    static let dayMs = 86_400_000
    /// Đầu ngày (giờ máy) dạng mili-giây
    static func dayStart(_ d: Date = Date()) -> Int { Int(Calendar.current.startOfDay(for: d).timeIntervalSince1970 * 1000) }
    static func monthStart(_ d: Date = Date()) -> Int {
        let c = Calendar.current.dateComponents([.year, .month], from: d)
        return Int((Calendar.current.date(from: c) ?? d).timeIntervalSince1970 * 1000)
    }
    /// Số ngày còn lại tới HSD (âm = đã hết hạn)
    static func daysLeft(_ expiry: Int?) -> Int? { expiry.map { Int(floor(Double($0 - dayStart()) / Double(dayMs))) } }
    /// "1.250.000" -> 1250000
    static func parseMoney(_ s: String) -> Int { Int(s.filter(\.isNumber).prefix(12)) ?? 0 }
}

extension String {
    var initials: String { split(separator: " ").prefix(2).compactMap { $0.first.map { String($0).uppercased() } }.joined() }
}
