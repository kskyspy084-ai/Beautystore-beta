import Foundation
import SwiftUI

// Cấu trúc dữ liệu các bảng / hàm còn lại (cùng tên cột với máy chủ)

struct Supplier: Decodable, Identifiable, Hashable { let id: Int; let name: String?; let phone: String?; let address: String?; let note: String? }

struct Receipt: Decodable, Identifiable, Hashable {
    let id: Int; let code: String?; let supplierId: Int?; let supplierName: String?; let userName: String?
    let total: Int?; let note: String?; let createdAt: Int?
}
struct ReceiptItem: Decodable, Identifiable, Hashable {
    let id: Int; let receiptId: Int?; let productId: Int?; let productName: String?; let quantity: Int; let unitCost: Int?
    let lotNumber: String?; let expiryDate: Int?; let manufactureDate: Int?
}
/// Lô hàng đầy đủ (chi tiết sản phẩm)
struct BatchFull: Decodable, Identifiable, Hashable {
    let id: Int; let productId: Int; let lotNumber: String?; let expiryDate: Int?; let manufactureDate: Int?
    let quantity: Int; let initialQuantity: Int?; let costPrice: Int?; let receiptCode: String?; let supplierName: String?; let createdAt: Int?
}

struct PointTx: Decodable, Identifiable, Hashable {
    let id: Int; let customerId: Int?; let customerName: String?; let type: String?; let points: Int?; let balanceAfter: Int?
    let orderId: Int?; let note: String?; let userName: String?; let createdAt: Int?
    var label: String {
        switch type {
        case "EARN": return "Tích điểm"; case "REDEEM_ORDER": return "Dùng điểm khi mua"; case "REDEEM_GIFT": return "Đổi quà"
        case "REVERSE": return "Hoàn do hủy đơn"; case "GIFT_REFUND": return "Hoàn do hủy đổi quà"; case "ADJUST": return "Điều chỉnh"
        case "OPENING": return "Số dư đầu kỳ"; default: return type ?? ""
        }
    }
}
let TX_TYPES: [(String, String)] = [("EARN", "Tích điểm"), ("REDEEM_ORDER", "Dùng điểm khi mua"), ("REDEEM_GIFT", "Đổi quà"),
                                   ("REVERSE", "Hoàn do hủy đơn"), ("GIFT_REFUND", "Hoàn do hủy đổi quà"), ("ADJUST", "Điều chỉnh"), ("OPENING", "Số dư đầu kỳ")]

struct Gift: Decodable, Identifiable, Hashable {
    let id: Int; let name: String?; let description: String?; let pointsCost: Int?; let stock: Int?; let unlimited: Bool?; let active: Bool?
    var cost: Int { pointsCost ?? 0 }
}
struct Redemption: Decodable, Identifiable, Hashable {
    let id: Int; let giftName: String?; let customerName: String?; let customerPhone: String?; let quantity: Int?; let points: Int?
    let status: String?; let code: String?; let createdAt: Int?; let expiresAt: Int?; let receivedAt: Int?
    var statusLabel: String { ["PENDING": "Chờ nhận", "DONE": "Đã nhận", "CANCELLED": "Đã hủy", "EXPIRED": "Quá hạn"][status ?? ""] ?? (status ?? "") }
}
struct Promotion: Decodable, Identifiable, Hashable {
    let id: Int; let name: String?; let multiplier: Double?; let bonusPoints: Int?; let minOrder: Int?; let startAt: Int?; let endAt: Int?
    let active: Bool?; let note: String?
}
struct Tier: Decodable, Identifiable, Hashable { let id: Int; let name: String?; let minSpend: Int?; let multiplier: Double?; let color: String? }

struct Post: Decodable, Identifiable, Hashable {
    let id: Int; let kind: String?; let title: String?; let body: String?; let published: Bool?; let startAt: Int?; let endAt: Int?
    let createdAt: Int?; let customerIds: [Int]?
}

struct Reservation: Decodable, Identifiable, Hashable {
    let id: Int; let code: String?; let customerId: Int?; let customerName: String?; let customerPhone: String?; let type: String?
    let address: String?; let note: String?; let status: String?; let total: Int?; let orderId: Int?; let holdUntil: Int?
    let cancelReason: String?; let createdAt: Int?
    var isOpen: Bool { status == "PENDING" || status == "CONFIRMED" }
    var statusLabel: String {
        ["PENDING": "Chờ nhận đơn", "CONFIRMED": "Đã nhận, chờ thanh toán", "COMPLETED": "Đã thanh toán", "CANCELLED": "Đã hủy", "EXPIRED": "Quá hạn"][status ?? ""] ?? (status ?? "")
    }
    var typeLabel: String { type == "DELIVERY" ? "Giao hàng" : "Giữ hàng tại shop" }
}
struct ReservationItem: Decodable, Identifiable, Hashable { let id: Int; let productName: String?; let quantity: Int; let unitPrice: Int; let dealId: Int? }

/// Tài khoản app khách (hàm staff_customer_accounts)
struct AppAccount: Decodable, Identifiable, Hashable {
    var id: String { authId }
    let authId: String; let phone: String?; let fullName: String?; let birthday: String?; let gender: String?; let createdAt: Int?
    let verifiedAt: Int?; let customerId: Int?; let customerName: String?; let customerPhone: String?; let points: Int?
    let lastSignIn: Int?; let locked: Bool?
}

struct OrderListSummary: Decodable { let totalCount: FlexInt?; let completedCount: FlexInt?; let completedTotal: FlexInt? }
struct ProductSales: Decodable { let qty: FlexInt?; let revenue: FlexInt?; let discount: FlexInt?; let cost: FlexInt? }
struct DailyRow: Decodable, Hashable { let day: String; let revenue: FlexInt?; let profit: FlexInt? }
struct PaymentRow: Decodable, Hashable { let method: String?; let cnt: FlexInt?; let amount: FlexInt? }
struct ProductProfit: Decodable, Hashable { let productId: Int?; let productName: String?; let brand: String?; let qty: FlexInt?; let revenue: FlexInt?; let discount: FlexInt?; let cost: FlexInt? }
struct SupplierProfit: Decodable, Hashable { let supplierId: Int?; let supplierName: String?; let productCount: FlexInt?; let qty: FlexInt?; let revenue: FlexInt?; let discount: FlexInt?; let cost: FlexInt? }
struct TaxDay: Decodable { let day: String; let revenue: FlexInt? }

/// Hạng của khách (hàm customer_standing)
struct Standing: Decodable { let spend: Int?; let tier: Tier?; let next: Tier?; let toNext: Int? }

struct TierStat: Decodable, Hashable { let id: Int; let name: String?; let minSpend: Int?; let multiplier: Double?; let color: String?; let count: Int?; let spend: Int? }
struct LoyaltyOverview: Decodable {
    let circulating: Int?; let earned30: Int?; let used30: Int?; let runningPromotions: Int?; let withPoints: Int?; let pointsUnused: Int?
    let nearNext: Int?; let tiers: [TierStat]?
}

let GENDERS: [(code: String, label: String)] = [("FEMALE", "Nữ"), ("MALE", "Nam"), ("OTHER", "Khác")]
func genderLabel(_ g: String?) -> String { GENDERS.first { $0.code == g }?.label ?? "" }

/// Ngày sinh: "1995-03-14" / "0000-03-14" (không rõ năm) <-> "14/03/1995" / "14/03"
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
        guard (2...3).contains(p.count), p.allSatisfy({ $0.allSatisfy(\.isNumber) }), let d = Int(p[0]), let m = Int(p[1]) else { return nil }
        let now = Calendar.current.component(.year, from: Date())
        var y = p.count == 3 ? (Int(p[2]) ?? -1) : 0
        if p.count == 3 && p[2].count <= 2 { y += y > now % 100 ? 1900 : 2000 }
        guard (1...12).contains(m), (1...31).contains(d), y == 0 || (1900...now).contains(y) else { return nil }
        var c = DateComponents(); c.year = y == 0 ? 2000 : y; c.month = m; c.day = d
        guard let dt = Calendar.current.date(from: c), Calendar.current.component(.day, from: dt) == d else { return nil }
        return String(format: "%04d-%02d-%02d", y, m, d)
    }
    static func format(_ b: String?) -> String {
        let p = (b ?? "").split(separator: "-").map(String.init)
        guard p.count == 3, p[0].count == 4 else { return "" }
        return p[0] == "0000" ? "\(p[2])/\(p[1])" : "\(p[2])/\(p[1])/\(p[0])"
    }
    static func month(_ b: String?) -> Int? { let p = (b ?? "").split(separator: "-"); return p.count == 3 ? Int(p[1]) : nil }
    static func isToday(_ b: String?) -> Bool {
        let p = (b ?? "").split(separator: "-").compactMap { Int($0) }
        guard p.count == 3 else { return false }
        let c = Calendar.current.dateComponents([.month, .day], from: Date())
        return p[1] == c.month && p[2] == c.day
    }
}

/// Khoảng thời gian dùng chung cho danh sách / báo cáo
enum DateRange: String, CaseIterable, Identifiable {
    case today = "Hôm nay", week = "7 ngày", month = "Tháng này", lastMonth = "Tháng trước", year = "Năm nay"
    var id: String { rawValue }
    var bounds: (Int, Int) {
        let cal = Calendar.current, now = Date()
        let d0 = cal.startOfDay(for: now)
        func ms(_ d: Date) -> Int { Int(d.timeIntervalSince1970 * 1000) }
        switch self {
        case .today: return (ms(d0), ms(d0) + Fmt.dayMs - 1)
        case .week: return (ms(d0) - 6 * Fmt.dayMs, ms(d0) + Fmt.dayMs - 1)
        case .month: return (Fmt.monthStart(), ms(now))
        case .lastMonth:
            let m0 = cal.date(from: cal.dateComponents([.year, .month], from: now))!
            let prev = cal.date(byAdding: .month, value: -1, to: m0)!
            return (ms(prev), ms(m0) - 1)
        case .year:
            let y0 = cal.date(from: cal.dateComponents([.year], from: now))!
            return (ms(y0), ms(now))
        }
    }
}
