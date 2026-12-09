import Foundation

// Cấu trúc dữ liệu khớp với các bảng xem / hàm trên máy chủ (tên cột snake_case tự đổi sang camelCase).
// Đa số trường để optional: máy chủ thêm / bớt cột cũng không làm app lỗi.

/// Sản phẩm trong danh mục công khai (bảng xem v_catalog - không có giá vốn, nhà cung cấp, số lô)
struct CatalogItem: Decodable, Identifiable, Hashable {
    let id: Int
    let sku: String?
    let name: String?
    let brand: String?
    let origin: String?
    let categoryId: Int?
    let categoryName: String?
    /// Nhóm lớn chứa danh mục của sản phẩm (cây danh mục)
    let categoryParentId: Int?
    let categoryGroup: String?
    let variant: String?
    let unit: String?
    let salePrice: Int?
    let description: String?
    let imageUrl: String?
    let inStock: Bool?
    let stockHint: Int?
    let nearestExpiry: Int?
    let createdAt: Int?
    let dealPrice: Int?
    let dealKind: String?
    let dealTitle: String?
    let dealEndAt: Int?
    let dealId: Int?
    /// Số suất ưu đãi còn lại (nil = không giới hạn)
    let dealRemaining: Int?

    var title: String { (name ?? "") + ((variant ?? "").isEmpty ? "" : " (\(variant!))") }
    var sale: Int { salePrice ?? 0 }
    var onDeal: Bool { if let d = dealPrice { return d > 0 && d < sale } else { return false } }
    /// Giá khách trả: giá ưu đãi nếu đang có, không thì giá bán
    var price: Int { onDeal ? (dealPrice ?? sale) : sale }
    var percentOff: Int { onDeal && sale > 0 ? Int((Double(sale - price) * 100 / Double(sale)).rounded()) : 0 }
    var available: Bool { inStock ?? false }
    var hint: Int { stockHint ?? 0 }
    var stockText: String { !available ? "Hết hàng" : (hint <= 3 ? "Còn \(hint)" : "Còn hàng") }
}

func dealKindLabel(_ kind: String?) -> String {
    switch kind {
    case "SALE": return "Khuyến mại"
    case "DISCOUNT": return "Giảm giá"
    case "CLEARANCE": return "Thanh lý"
    default: return "Ưu đãi"
    }
}

/// Hàng khuyến mại / giảm giá / thanh lý đang chạy (bảng xem v_deals)
struct DealItem: Decodable, Identifiable, Hashable {
    let id: Int
    let productId: Int
    let kind: String?
    let dealPrice: Int?
    let title: String?
    let note: String?
    let startAt: Int?
    let endAt: Int?
    let name: String?
    let brand: String?
    let variant: String?
    let unit: String?
    let categoryName: String?
    let salePrice: Int?
    let inStock: Bool?
    let stockHint: Int?
    let percentOff: Int?
    let quantityLimit: Int?
    /// Số suất còn lại (nil = không giới hạn)
    let remaining: Int?
    let imageUrl: String?

    var productTitle: String { (name ?? "") + ((variant ?? "").isEmpty ? "" : " (\(variant!))") }
}

struct CategoryItem: Decodable, Identifiable, Hashable { let id: Int; let name: String?; let parentId: Int?; let sortOrder: Int?; let icon: String? }

/// Cây danh mục: nhóm lớn -> danh mục con; sản phẩm chưa có danh mục thuộc nhóm "Sản phẩm khác"
struct CategoryTree {
    let groups: [CategoryItem]
    let children: [Int: [CategoryItem]]
    init(_ all: [CategoryItem]) {
        let sorter: (CategoryItem, CategoryItem) -> Bool = { ($0.sortOrder ?? 0, $0.name ?? "") < ($1.sortOrder ?? 0, $1.name ?? "") }
        groups = all.filter { $0.parentId == nil }.sorted(by: sorter)
        children = Dictionary(grouping: all.filter { $0.parentId != nil }, by: { $0.parentId! }).mapValues { $0.sorted(by: sorter) }
    }
    /// Mã danh mục cần lọc khi chọn nhóm / danh mục con
    func ids(group: Int, child: Int?) -> [Int] { child.map { [$0] } ?? ([group] + (children[group] ?? []).map(\.id)) }
    func isOther(_ group: Int?) -> Bool { group != nil && groups.first { $0.id == group }?.name == "Sản phẩm khác" }
}

struct PromotionItem: Decodable, Identifiable {
    let id: Int
    let name: String?
    let multiplier: Double?
    let bonusPoints: Int?
    let minOrder: Int?
    let startAt: Int?
    let endAt: Int?
    let note: String?
}

struct GiftItem: Decodable, Identifiable {
    let id: Int
    let name: String?
    let description: String?
    let pointsCost: Int?
    let unlimited: Bool?
    let stock: Int?
    var cost: Int { pointsCost ?? 0 }
    var available: Bool { (unlimited ?? false) || (stock ?? 0) > 0 }
}

struct PostItem: Decodable, Identifiable {
    let id: Int
    let kind: String?
    let title: String?
    let body: String?
    let imageUrl: String?
    let link: String?
    let createdAt: Int?
    /// Bài shop gửi riêng cho khách này
    let personal: Bool?
}

struct TierItem: Decodable { let name: String?; let minSpend: Int?; let multiplier: Double?; let color: String? }

/// Hồ sơ khách (hàm my_account)
struct Account: Decodable {
    let phone: String?
    let fullName: String?
    let linked: Bool?
    let customer: AccountCustomer?
    let spend: Int?
    let tier: AccountTier?
    let nextTier: AccountTier?
    let toNext: Int?
    let loyaltyEnabled: Bool?
    let pointValue: Int?
    let earnStep: Int?
    /// "" | "1995-03-14" | "0000-03-14" (không rõ năm)
    let birthday: String?
    /// "" | FEMALE | MALE | OTHER
    let gender: String?

    var isLinked: Bool { linked ?? false }
    var points: Int { customer?.points ?? 0 }
    var displayName: String { customer?.name ?? fullName ?? "" }
    var memberPhone: String { customer?.phone ?? phone ?? "" }
}

struct AccountCustomer: Decodable { let id: Int?; let name: String?; let phone: String?; let points: Int?; let since: Int? }
struct AccountTier: Decodable { let name: String?; let multiplier: Double?; let color: String?; let minSpend: Int? }

/// Mã xác minh tại shop (hàm my_link_code)
struct LinkCode: Decodable { let code: String?; let qr: String?; let expiresAt: Int? }

struct PointTx: Decodable, Identifiable {
    let id: Int
    let type: String?
    let points: Int?
    let balanceAfter: Int?
    let note: String?
    let createdAt: Int?

    var label: String {
        switch type {
        case "EARN": return "Tích điểm"
        case "REDEEM_ORDER": return "Dùng điểm khi mua"
        case "REDEEM_GIFT": return "Đổi quà"
        case "REVERSE": return "Điều chỉnh do hủy đơn"
        case "GIFT_REFUND": return "Hoàn điểm đổi quà"
        case "ADJUST": return "Điều chỉnh"
        case "OPENING": return "Số dư đầu kỳ"
        default: return type ?? ""
        }
    }
}

struct OrderSummary: Decodable, Identifiable {
    let id: Int
    let code: String?
    let createdAt: Int?
    let total: Int?
    let pointsUsed: Int?
    let pointsEarned: Int?
    let status: String?
    let paymentMethod: String?
}

struct OrderLine: Decodable, Hashable { let productName: String?; let quantity: Int?; let unitPrice: Int? }

/// Phiếu đổi quà. status: PENDING (chờ nhận) | DONE (đã nhận) | CANCELLED | EXPIRED
struct Redemption: Decodable, Identifiable {
    let id: Int
    let giftName: String?
    let quantity: Int?
    let points: Int?
    let status: String?
    let code: String?
    let createdAt: Int?
    let expiresAt: Int?
    let receivedAt: Int?

    var statusLabel: String {
        switch status {
        case "PENDING": return "Chờ nhận tại shop"
        case "DONE": return "Đã nhận"
        case "CANCELLED": return "Đã hủy"
        case "EXPIRED": return "Quá hạn"
        default: return status ?? ""
        }
    }
}

/// Thông tin cửa hàng (bảng xem v_store)
struct StoreInfo { var name = ""; var address = ""; var phone = ""; var footer = "" }

/// Một dòng trong giỏ giữ hàng (chỉ trong máy, chưa gửi)
struct HoldItem: Identifiable, Equatable {
    var id: String { "\(productId)-\(dealId ?? 0)" }
    let productId: Int
    let name: String
    let price: Int
    let originalPrice: Int
    let dealId: Int?
    var quantity: Int
    /// Tối đa có thể giữ (tồn kho / số suất ưu đãi)
    let max: Int
    let imageUrl: String?
}

/// Đơn giữ hàng / đặt hàng của khách (hàm my_reservations)
struct MyReservation: Decodable, Identifiable {
    let id: Int
    let code: String?
    let type: String?
    let address: String?
    let note: String?
    let status: String?
    let total: Int?
    let holdUntil: Int?
    let cancelReason: String?
    let createdAt: Int?
    let confirmedAt: Int?
    let completedAt: Int?
    let items: [MyReservationItem]?

    var isOpen: Bool { status == "PENDING" || status == "CONFIRMED" }
    var typeLabel: String { type == "DELIVERY" ? "Giao hàng" : "Giữ hàng tại shop" }
    var statusLabel: String {
        switch status {
        case "PENDING": return "Chờ shop xác nhận"
        case "CONFIRMED": return type == "DELIVERY" ? "Shop đã nhận, chuẩn bị giao" : "Shop đã giữ hàng, mời bạn đến lấy"
        case "COMPLETED": return "Đã thanh toán"
        case "CANCELLED": return "Đã hủy"
        case "EXPIRED": return "Quá hạn giữ hàng"
        default: return status ?? ""
        }
    }
}

struct MyReservationItem: Decodable, Hashable { let productName: String?; let quantity: Int?; let unitPrice: Int?; let dealId: Int? }
