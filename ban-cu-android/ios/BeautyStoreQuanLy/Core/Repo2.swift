import Foundation
import UIKit

/// Các hàm máy chủ cho sản phẩm, kho, đơn hàng, khách hàng, báo cáo, tiếp thị, quản trị (cùng hàm với web)
extension Repo {
    // MARK: Thêm / sửa / xóa dùng chung
    @discardableResult
    static func insert<T: Decodable>(_ table: String, _ row: [String: Any]) async throws -> T {
        let rows: [T] = try list(try await Api.shared.callReturning("POST", "/rest/v1/\(table)?select=*", body: row))
        guard let r = rows.first else { throw ApiError(message: "Không lưu được") }
        return r
    }
    static func update(_ table: String, id: Int, _ row: [String: Any]) async throws {
        _ = try await Api.shared.call("PATCH", "/rest/v1/\(table)?id=eq.\(id)", body: row)
    }
    static func delete(_ table: String, id: Int) async throws { _ = try await Api.shared.call("DELETE", "/rest/v1/\(table)?id=eq.\(id)") }
    static func rpcVoid(_ name: String, _ p: [String: Any]) async throws { _ = try await Api.shared.rpc(name, p) }
    static func saveSetting(_ key: String, _ value: Any) async throws {
        let v: String
        if let s = value as? String { v = s } else { v = String(data: try JSONSerialization.data(withJSONObject: value), encoding: .utf8) ?? "{}" }
        _ = try await Api.shared.callReturning("POST", "/rest/v1/store_settings?on_conflict=key", body: ["key": key, "value": v],
                                              prefer: "resolution=merge-duplicates,return=minimal")
    }

    // MARK: Sản phẩm
    static func allProducts() async throws -> [Product] { try await allPages("/rest/v1/products?select=*&order=name.asc,id.asc") }
    static func product(_ id: Int) async throws -> Product? { let r: [Product] = try list(try await Api.shared.get("/rest/v1/products?select=*&id=eq.\(id)")); return r.first }
    static func batches(productId: Int) async throws -> [BatchFull] { try list(try await Api.shared.get("/rest/v1/batches?select=*&product_id=eq.\(productId)&order=created_at.desc&limit=200")) }
    static func purchaseHistory(productId: Int) async throws -> [ReceiptItem] { try list(try await Api.shared.get("/rest/v1/purchase_items?select=*&product_id=eq.\(productId)&order=id.desc&limit=50")) }
    static func productSales(_ id: Int) async throws -> ProductSales? { let r: [ProductSales] = try list(try await Api.shared.rpc("product_sales", ["p_product_id": id])); return r.first }
    static func productDeals(_ id: Int) async throws -> [Deal] { try list(try await Api.shared.get("/rest/v1/product_deals?select=*&product_id=eq.\(id)&order=end_at.desc")) }
    static func adjustStock(productId: Int, actual: Int) async throws { try await rpcVoid("adjust_stock", ["p_product_id": productId, "p_actual": actual]) }
    static func adjustBatch(batchId: Int, actual: Int) async throws { try await rpcVoid("adjust_batch", ["p_batch_id": batchId, "p_actual": actual]) }

    /// Thu nhỏ ảnh (cạnh dài <= 1000px, JPEG 85%) rồi tải lên máy chủ ảnh riêng (nếu có) hoặc kho Supabase -> đường dẫn công khai
    static func uploadProductImage(_ image: UIImage, name: String, imageServer: String) async throws -> String {
        let scale = min(1, 1000 / max(image.size.width, image.size.height))
        let size = CGSize(width: (image.size.width * scale).rounded(), height: (image.size.height * scale).rounded())
        let fmt = UIGraphicsImageRendererFormat(); fmt.scale = 1
        let small = UIGraphicsImageRenderer(size: size, format: fmt).image { _ in
            UIColor.white.setFill(); UIRectFill(CGRect(origin: .zero, size: size)); image.draw(in: CGRect(origin: .zero, size: size))
        }
        guard let jpg = small.jpegData(compressionQuality: 0.85) else { throw ApiError(message: "Không đọc được ảnh") }
        let safe = name.lowercased().folding(options: .diacriticInsensitive, locale: .current)
            .replacingOccurrences(of: "[^a-z0-9-]+", with: "-", options: .regularExpression).prefix(40)
        if !imageServer.isEmpty {
            let data = try await Api.shared.upload(to: imageServer + "/upload?name=" + enc(String(safe)), data: jpg, contentType: "image/jpeg")
            let o = try JSONSerialization.jsonObject(with: data) as? [String: Any]
            guard let url = o?["url"] as? String else { throw ApiError(message: "Máy chủ ảnh trả về dữ liệu không hợp lệ") }
            return url
        }
        let path = "\(safe.isEmpty ? "sp" : String(safe))-\(Fmt.nowMs).jpg"
        _ = try await Api.shared.upload(to: Config.baseURL + "/storage/v1/object/product-images/" + path, data: jpg, contentType: "image/jpeg")
        return Config.baseURL + "/storage/v1/object/public/product-images/" + path
    }

    // MARK: Kho
    static func suppliers() async throws -> [Supplier] { try list(try await Api.shared.get("/rest/v1/suppliers?select=*&order=name.asc&limit=1000")) }
    static func receipts(from: Int, to: Int) async throws -> [Receipt] {
        try list(try await Api.shared.get("/rest/v1/purchase_receipts?select=*&created_at=gte.\(from)&created_at=lte.\(to)&order=created_at.desc&limit=300"))
    }
    static func receipts(supplierId: Int) async throws -> [Receipt] {
        try list(try await Api.shared.get("/rest/v1/purchase_receipts?select=*&supplier_id=eq.\(supplierId)&order=created_at.desc&limit=100"))
    }
    static func receipt(_ id: Int) async throws -> (Receipt, [ReceiptItem]) {
        async let r: [Receipt] = try list(try await Api.shared.get("/rest/v1/purchase_receipts?select=*&id=eq.\(id)"))
        async let i: [ReceiptItem] = try list(try await Api.shared.get("/rest/v1/purchase_items?select=*&receipt_id=eq.\(id)&order=id.asc"))
        guard let rec = try await r.first else { throw ApiError(message: "Không tìm thấy phiếu nhập") }
        return (rec, try await i)
    }
    /// Nhập kho: lines [{product_id, quantity, unit_cost, lot_number, expiry_date, manufacture_date}] -> id phiếu
    static func receiveGoods(supplierId: Int?, note: String, lines: [[String: Any]]) async throws -> Int {
        var p: [String: Any] = ["note": note, "lines": lines]
        p["supplier_id"] = supplierId.map { $0 as Any } ?? NSNull()
        let data = try await Api.shared.rpc("receive_goods", ["p": p])
        let v = try JSONSerialization.jsonObject(with: data, options: .fragmentsAllowed)
        return (v as? NSNumber)?.intValue ?? ((v as? [String: Any])?["id"] as? NSNumber)?.intValue ?? 0
    }

    // MARK: Đơn hàng
    static func orders(from: Int, to: Int, search: String) async throws -> [Order] {
        var q = "/rest/v1/orders?select=*&created_at=gte.\(from)&created_at=lte.\(to)&order=created_at.desc&limit=500"
        let t = search.trimmingCharacters(in: .whitespaces)
        if !t.isEmpty { let e = enc(t); q += "&or=(code.ilike.*\(e)*,customer_name.ilike.*\(e)*,customer_phone.ilike.*\(e)*)" }
        return try list(try await Api.shared.get(q))
    }
    static func orderSummary(from: Int, to: Int, search: String) async throws -> OrderListSummary? {
        let r: [OrderListSummary] = try list(try await Api.shared.rpc("order_list_summary", ["p_from": from, "p_to": to, "p_q": search])); return r.first
    }
    static func cancelOrder(_ id: Int, reason: String) async throws { try await rpcVoid("cancel_order", ["p_order_id": id, "p_reason": reason]) }

    // MARK: Khách hàng
    static func customers(search: String, birthdayMonth: Int?) async throws -> [Customer] {
        var q = "/rest/v1/customers?select=*&order=name.asc&limit=\(birthdayMonth == nil ? 300 : 2000)"
        let t = search.trimmingCharacters(in: .whitespaces)
        if !t.isEmpty { let e = enc(t); q += "&or=(name.ilike.*\(e)*,phone.ilike.*\(e)*)" }
        if let m = birthdayMonth { q += "&birthday=like.*-\(String(format: "%02d", m))-*" }
        return try list(try await Api.shared.get(q))
    }
    static func customerById(_ id: Int) async throws -> Customer? { let r: [Customer] = try list(try await Api.shared.get("/rest/v1/customers?select=*&id=eq.\(id)")); return r.first }
    static func customerOrders(_ id: Int) async throws -> [Order] { try list(try await Api.shared.get("/rest/v1/orders?select=*&customer_id=eq.\(id)&order=created_at.desc&limit=100")) }
    static func customerPoints(_ id: Int) async throws -> [PointTx] { try list(try await Api.shared.get("/rest/v1/point_transactions?select=*&customer_id=eq.\(id)&order=created_at.desc&limit=50")) }
    static func standing(_ id: Int) async throws -> Standing? { try? one(try await Api.shared.rpc("customer_standing", ["p_customer_id": id])) }
    static func adjustPoints(customerId: Int, delta: Int, reason: String) async throws {
        try await rpcVoid("adjust_points", ["p_customer_id": customerId, "p_delta": delta, "p_reason": reason])
    }
    static func redeemAtCounter(customerId: Int, giftId: Int, qty: Int, note: String) async throws {
        try await rpcVoid("redeem_gift_staff", ["p_customer_id": customerId, "p_gift_id": giftId, "p_qty": qty, "p_note": note])
    }
    static func appAccounts(status: String, search: String) async throws -> [AppAccount] {
        try list(try await Api.shared.rpc("staff_customer_accounts", ["p_status": status, "p_search": search]))
    }

    // MARK: Báo cáo
    static func reportDaily(from: Int, to: Int) async throws -> [DailyRow] { try list(try await Api.shared.rpc("report_daily", ["p_from": from, "p_to": to])) }
    static func reportPayment(from: Int, to: Int) async throws -> [PaymentRow] { try list(try await Api.shared.rpc("report_payment", ["p_from": from, "p_to": to])) }
    static func reportProducts(from: Int, to: Int) async throws -> [ProductProfit] { try list(try await Api.shared.rpc("report_product_profit", ["p_from": from, "p_to": to, "p_limit": 1000])) }
    static func reportSuppliers(from: Int, to: Int) async throws -> [SupplierProfit] { try list(try await Api.shared.rpc("report_supplier_profit", ["p_from": from, "p_to": to])) }
    static func inventoryValue() async throws -> Int {
        let v = try JSONSerialization.jsonObject(with: try await Api.shared.rpc("inventory_value"), options: .fragmentsAllowed)
        return (v as? NSNumber)?.intValue ?? Int((v as? String) ?? "") ?? 0
    }
    static func taxDays(from: Int, to: Int, methods: [String]) async throws -> [TaxDay] {
        try list(try await Api.shared.rpc("tax_book_daily", ["p_from": from, "p_to": to, "p_methods": methods]))
    }

    // MARK: Tiếp thị
    static func allDeals() async throws -> [Deal] { try list(try await Api.shared.get("/rest/v1/product_deals?select=*&order=end_at.desc&limit=1000")) }
    static func tiers() async throws -> [Tier] { try list(try await Api.shared.get("/rest/v1/loyalty_tiers?select=*&order=min_spend.asc")) }
    static func promotions() async throws -> [Promotion] { try list(try await Api.shared.get("/rest/v1/promotions?select=*&order=end_at.desc")) }
    static func gifts(activeOnly: Bool = false) async throws -> [Gift] {
        try list(try await Api.shared.get("/rest/v1/gifts?select=*" + (activeOnly ? "&active=eq.true" : "") + "&order=points_cost.asc"))
    }
    static func redemptions() async throws -> [Redemption] { try list(try await Api.shared.get("/rest/v1/gift_redemptions?select=*&order=created_at.desc&limit=100")) }
    static func pointHistory(type: String, search: String) async throws -> [PointTx] {
        var q = "/rest/v1/point_transactions?select=*&order=created_at.desc&limit=300"
        if !type.isEmpty { q += "&type=eq.\(type)" }
        let t = search.trimmingCharacters(in: .whitespaces)
        if !t.isEmpty { let e = enc(t); q += "&or=(customer_name.ilike.*\(e)*,note.ilike.*\(e)*)" }
        return try list(try await Api.shared.get(q))
    }
    static func loyaltyOverview() async throws -> LoyaltyOverview { try one(try await Api.shared.rpc("loyalty_overview")) }
    static func posts() async throws -> [Post] { try list(try await Api.shared.get("/rest/v1/posts?select=*&order=created_at.desc&limit=200")) }
    static func reservations(statuses: [String]) async throws -> [Reservation] {
        _ = try? await Api.shared.rpc("staff_expire_reservations")
        return try list(try await Api.shared.get("/rest/v1/reservations?select=*&status=in.(\(statuses.joined(separator: ",")))&order=created_at.desc&limit=200"))
    }
    static func reservation(_ id: Int) async throws -> (Reservation, [ReservationItem]) {
        async let r: [Reservation] = try list(try await Api.shared.get("/rest/v1/reservations?select=*&id=eq.\(id)"))
        async let i: [ReservationItem] = try list(try await Api.shared.get("/rest/v1/reservation_items?select=*&reservation_id=eq.\(id)&order=id.asc"))
        guard let res = try await r.first else { throw ApiError(message: "Không tìm thấy đơn giữ hàng") }
        return (res, try await i)
    }
    static func reservationId(code: String) async throws -> Int? {
        let r: [IdOnly] = try list(try await Api.shared.get("/rest/v1/reservations?select=id&code=eq.\(enc(code.uppercased()))&limit=1")); return r.first?.id
    }
    static func completeReservation(_ id: Int, method: String) async throws -> Int {
        let v = try JSONSerialization.jsonObject(with: try await Api.shared.rpc("complete_reservation", ["p_id": id, "p_payment_method": method]), options: .fragmentsAllowed)
        return (v as? NSNumber)?.intValue ?? 0
    }

    // MARK: Quản trị
    static func staffList() async throws -> [StaffUser] { try list(try await Api.shared.get("/rest/v1/users?select=*&auth_id=not.is.null&order=id.asc")) }
    static func staffByAuth(_ authId: String) async throws -> StaffUser? { try await me(authId: authId) }
}
