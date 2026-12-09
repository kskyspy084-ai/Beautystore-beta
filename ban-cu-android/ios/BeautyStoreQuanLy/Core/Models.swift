import Foundation

/// Số đọc linh hoạt: máy chủ có thể trả số nguyên, số thực hoặc chuỗi số
struct FlexInt: Decodable, Hashable {
    let value: Int
    init(_ v: Int) { value = v }
    init(from decoder: Decoder) throws {
        let c = try decoder.singleValueContainer()
        if let i = try? c.decode(Int.self) { value = i }
        else if let d = try? c.decode(Double.self) { value = Int(d.rounded()) }
        else if let s = try? c.decode(String.self), let d = Double(s) { value = Int(d.rounded()) }
        else { value = 0 }
    }
}

/// Nhân viên đang đăng nhập (bảng users)
struct StaffUser: Decodable, Identifiable, Hashable {
    let id: Int
    let authId: String?
    let username: String?
    let fullName: String?
    let role: String?
    let active: Bool?
    let permissions: [String]?
    var isAdmin: Bool { role == "ADMIN" }
    var name: String { (fullName ?? "").isEmpty ? (username ?? "") : fullName! }
}

struct Category: Decodable, Identifiable, Hashable {
    let id: Int
    let name: String?
    /// Nhóm lớn chứa danh mục này (nil = chính nó là nhóm lớn)
    let parentId: Int?
    let sortOrder: Int?
    /// Biểu tượng nhóm lớn (emoji)
    let icon: String?
}

/// Cây danh mục: nhóm lớn -> danh mục con. Sản phẩm chưa có danh mục thuộc nhóm "Sản phẩm khác".
struct CatTree {
    static let otherName = "Sản phẩm khác"
    static let virtualOther = -1
    let groups: [Category]
    let children: [Int: [Category]]
    let byId: [Int: Category]
    let otherId: Int
    init(_ all: [Category]) {
        let sorter: (Category, Category) -> Bool = { ($0.sortOrder ?? 0, $0.name ?? "") < ($1.sortOrder ?? 0, $1.name ?? "") }
        groups = all.filter { $0.parentId == nil }.sorted(by: sorter)
        children = Dictionary(grouping: all.filter { $0.parentId != nil }, by: { $0.parentId! }).mapValues { $0.sorted(by: sorter) }
        byId = Dictionary(all.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        otherId = all.first { $0.parentId == nil && $0.name == CatTree.otherName }?.id ?? CatTree.virtualOther
    }
    func groupOf(_ categoryId: Int?) -> Int {
        guard let id = categoryId, let c = byId[id] else { return otherId }
        return c.parentId ?? c.id
    }
    /// "Trang điểm › Môi"
    func path(_ categoryId: Int?) -> String {
        guard let id = categoryId, let c = byId[id] else { return CatTree.otherName }
        if let pid = c.parentId, let g = byId[pid] { return "\(g.name ?? "") › \(c.name ?? "")" }
        return c.name ?? ""
    }
    func matches(group: Int?, child: Int?, _ categoryId: Int?) -> Bool {
        guard let group else { return true }
        return groupOf(categoryId) == group && (child == nil || child == categoryId)
    }
    /// Danh mục gán được cho sản phẩm: danh mục con, hoặc chính nhóm nếu nhóm không có danh mục con
    func selectable() -> [Category] { groups.flatMap { g in (children[g.id] ?? []).isEmpty ? [g] : children[g.id]! } }
}

/// Sản phẩm (bảng products)
struct Product: Decodable, Identifiable, Hashable {
    let id: Int
    let sku: String?
    let barcode: String?
    let name: String?
    let brand: String?
    let origin: String?
    let categoryId: Int?
    let variant: String?
    let unit: String?
    let costPrice: Int?
    let salePrice: Int?
    let stock: Int?
    let minStock: Int?
    let trackExpiry: Bool?
    let description: String?
    let active: Bool?
    let imageUrl: String?
    let createdAt: Int?

    var displayName: String { (name ?? "") + ((variant ?? "").isEmpty ? "" : " (\(variant!))") }
    var price: Int { salePrice ?? 0 }
    var tracksExpiry: Bool { trackExpiry ?? true }
}

/// Hàng khuyến mại / giảm giá / thanh lý (bảng product_deals)
struct Deal: Decodable, Identifiable, Hashable {
    let id: Int
    let productId: Int
    let kind: String?
    let dealPrice: Int?
    let title: String?
    let note: String?
    let startAt: Int?
    let endAt: Int?
    let active: Bool?
    let quantityLimit: Int?
    let soldQty: Int?
    let reservedQty: Int?
    let soldOutAt: Int?

    /// Số suất còn lại (nil = không giới hạn)
    var remaining: Int? { quantityLimit.map { max(0, $0 - (soldQty ?? 0) - (reservedQty ?? 0)) } }
    /// Đang chạy và còn suất
    func applicable(at now: Int = Fmt.nowMs) -> Bool {
        (active ?? false) && now >= (startAt ?? 0) && now <= (endAt ?? 0) && (remaining == nil || remaining! > 0)
    }
}

func dealKindLabel(_ k: String?) -> String {
    switch k { case "SALE": return "Khuyến mại"; case "DISCOUNT": return "Giảm giá"; case "CLEARANCE": return "Thanh lý"; default: return "Ưu đãi" }
}

/// Tồn kho bán được (hàm sellable_stock: không tính lô hết hạn)
struct SellableStock: Decodable { let productId: Int; let qty: FlexInt?; let nearestExpiry: Int? }

/// Lô hàng (bảng batches)
struct Batch: Decodable, Identifiable, Hashable {
    let id: Int
    let productId: Int
    let lotNumber: String?
    let expiryDate: Int?
    let quantity: Int
    let costPrice: Int?
    let supplierName: String?
    let createdAt: Int?
}

/// Khách hàng (bảng customers)
struct Customer: Decodable, Identifiable, Hashable {
    let id: Int
    let name: String?
    let phone: String?
    let address: String?
    let points: Int?
    let birthday: String?
    let gender: String?
}

/// Hóa đơn (bảng orders)
struct Order: Decodable, Identifiable, Hashable {
    let id: Int
    let code: String?
    let customerId: Int?
    let customerName: String?
    let customerPhone: String?
    let userName: String?
    let subtotal: Int?
    let discount: Int?
    let pointsUsed: Int?
    let pointDiscount: Int?
    let pointsEarned: Int?
    let total: Int?
    let totalCost: Int?
    let paymentMethod: String?
    let amountPaid: Int?
    let status: String?
    let note: String?
    let createdAt: Int?

    var cancelled: Bool { status == "CANCELLED" }
    /// Tiền đã trừ bằng điểm (hóa đơn cũ chưa ghi: 1 điểm = 1.000đ)
    var pointMoney: Int { (pointDiscount ?? 0) > 0 ? pointDiscount! : (pointsUsed ?? 0) * 1000 }
}

struct OrderItem: Decodable, Identifiable, Hashable {
    let id: Int
    let orderId: Int?
    let productId: Int?
    let productName: String?
    let quantity: Int
    let unitPrice: Int
    let unitCost: Int?
    let batchId: Int?
    let lotNumber: String?
    let expiryDate: Int?
    let supplierName: String?
}

struct ReportSummary: Decodable { let orderCount: FlexInt?; let revenue: FlexInt?; let cost: FlexInt? }

struct ExpiringBatch: Decodable, Identifiable {
    var id: Int { batchId }
    let batchId: Int
    let productId: Int?
    let productName: String?
    let variant: String?
    let lotNumber: String?
    let quantity: Int?
    let expiryDate: Int?
}

/// Cấu hình tích điểm (cùng định dạng Android / web)
struct LoyaltyConfig: Codable {
    var enabled = true
    var earnStep = 100_000
    var pointValue = 1_000
    var minRedeemPoints = 0
    var maxRedeemPercent = 100
    var tierMonths = 0
}

/// Cài đặt dùng chung của cửa hàng (bảng store_settings)
struct StoreSettings {
    var storeName = ""
    var address = ""
    var taxCode = ""
    var location = ""
    var representative = ""
    var vat = 1.5
    var pit = 0.5
    var threshold = 1_000_000_000
    var taxMethods = ["Chuyển khoản", "Quẹt thẻ"]
    var billPhone = ""
    var billFooter = ""
    var expiryWarningDays = 90
    var loyalty = LoyaltyConfig()
    var imageServer = ""
}

let PAYMENT_METHODS = ["Tiền mặt", "Chuyển khoản", "Quẹt thẻ", "Ví điện tử"]
let UNITS = ["Chai", "Tuýp", "Hộp", "Lọ", "Hũ", "Thỏi", "Cây", "Gói", "Miếng", "Bộ", "Cái"]

/// Quyền chi tiết (giống web): mã, tên, mô tả
let PERMISSIONS: [(key: String, label: String, desc: String)] = [
    ("products", "Sản phẩm & danh mục", "Thêm, sửa sản phẩm, giá bán, danh mục"),
    ("cost", "Xem giá vốn & lãi", "Giá vốn, giá nhập, lãi trên hóa đơn và sản phẩm"),
    ("receipts", "Nhập kho", "Tạo phiếu nhập hàng"),
    ("stock", "Kiểm kê & điều chỉnh tồn", "Kiểm kê, điều chỉnh lô, xuất hủy hàng hết hạn"),
    ("orders_cancel", "Hủy hóa đơn", "Hủy hóa đơn đã bán (hoàn kho, thu hồi điểm)"),
    ("discount", "Giảm giá khi bán", "Nhập giảm giá cho hóa đơn tại quầy"),
    ("reservations", "Đơn giữ hàng", "Nhận, thanh toán, hủy đơn giữ hàng từ app khách"),
    ("loyalty", "Tích điểm & quà tặng", "Hạng, quà, khuyến mại tích điểm, điều chỉnh điểm, hủy phiếu quà"),
    ("deals", "Khuyến mại & thanh lý", "Giá khuyến mại, thanh lý, số suất"),
    ("posts", "Bài đăng & banner", "Tin và banner trên app khách"),
    ("customers_app", "Tài khoản app khách", "Liên kết, khóa, đặt lại mật khẩu tài khoản app của khách"),
    ("reports", "Báo cáo & sổ thuế", "Báo cáo kinh doanh, sổ S2a"),
    ("import", "Nhập Excel", "Nhập hàng loạt hàng hóa, khách hàng, nhà cung cấp, đơn hàng"),
    ("settings", "Cài đặt cửa hàng", "Thông tin cửa hàng, thuế, máy chủ ảnh")
]
