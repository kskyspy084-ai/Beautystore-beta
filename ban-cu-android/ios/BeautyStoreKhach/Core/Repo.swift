import Foundation

/// Lấy dữ liệu cho các màn hình (cùng bảng xem / hàm máy chủ với bản Android)
enum Repo {
    static let decoder: JSONDecoder = {
        let d = JSONDecoder()
        d.keyDecodingStrategy = .convertFromSnakeCase
        return d
    }()

    static func list<T: Decodable>(_ data: Data) throws -> [T] {
        if data.isEmpty || String(data: data, encoding: .utf8) == "null" { return [] }
        return try decoder.decode([T].self, from: data)
    }
    static func one<T: Decodable>(_ data: Data) throws -> T { try decoder.decode(T.self, from: data) }

    /// Mã hóa chữ tìm kiếm cho đường dẫn (giữ dấu * của bộ lọc)
    private static func enc(_ s: String) -> String {
        var allowed = CharacterSet.alphanumerics; allowed.insert(charactersIn: "-._~")
        return s.addingPercentEncoding(withAllowedCharacters: allowed) ?? s
    }

    /// Chữ tìm kiếm không dấu, chữ thường ("Son Dưỡng" -> "son duong"), khớp cột search_text trên máy chủ
    static func norm(_ s: String) -> String {
        s.lowercased().replacingOccurrences(of: "đ", with: "d")
            .folding(options: [.diacriticInsensitive, .caseInsensitive], locale: Locale(identifier: "vi_VN"))
    }

    /// Bộ lọc tìm kiếm: không dấu (máy chủ mới), hoặc kiểu cũ có dấu (máy chủ chưa cập nhật)
    private static func searchFilter(_ term: String, accentless: Bool) -> String {
        if accentless { return "&search_text=ilike.*" + enc(norm(term)) + "*" }
        let t = "*" + enc(term) + "*"
        return "&or=(name.ilike.\(t),brand.ilike.\(t),sku.ilike.\(t))"
    }

    /// Sắp xếp danh sách sản phẩm
    enum CatalogSort: String, CaseIterable, Identifiable {
        case relevant = "Phù hợp", priceAsc = "Giá thấp → cao", priceDesc = "Giá cao → thấp", newest = "Mới nhất"
        var id: String { rawValue }
        var order: String {
            switch self {
            case .relevant: return "in_stock.desc,name.asc"
            case .priceAsc: return "in_stock.desc,sale_price.asc,name.asc"
            case .priceDesc: return "in_stock.desc,sale_price.desc,name.asc"
            case .newest: return "in_stock.desc,created_at.desc"
            }
        }
    }

    /// Thương hiệu đang có hàng (nhiều sản phẩm trước)
    static func brands() async -> [BrandItem] {
        (try? list(try await Api.shared.get("/rest/v1/v_brands?select=*&order=product_count.desc,brand.asc&limit=300"))) ?? []
    }

    /// Sản phẩm cùng danh mục, còn hàng (trang chi tiết)
    static func similar(to p: CatalogItem, limit: Int = 10) async -> [CatalogItem] {
        guard let c = p.categoryId else { return [] }
        return (try? list(try await Api.shared.get("/rest/v1/v_catalog?select=*&category_id=eq.\(c)&in_stock=is.true&id=neq.\(p.id)&order=name.asc&limit=\(limit)"))) ?? []
    }

    // MARK: Công khai

    /// categoryIds: lọc theo nhóm / danh mục con; withUncategorized: kèm sản phẩm chưa có danh mục (nhóm "Sản phẩm khác").
    /// Có chữ tìm kiếm thì tìm trên toàn bộ sản phẩm.
    static func catalog(categoryIds: [Int]? = nil, withUncategorized: Bool = false, query: String = "", newest: Bool = false, limit: Int = 200) async throws -> [CatalogItem] {
        var q = "/rest/v1/v_catalog?select=*"
        let term = query.trimmingCharacters(in: .whitespaces)
            .replacingOccurrences(of: ",", with: " ").replacingOccurrences(of: "(", with: " ").replacingOccurrences(of: ")", with: " ")
        if term.isEmpty, let ids = categoryIds {
            let list = ids.map(String.init).joined(separator: ",")
            q += withUncategorized ? "&or=(category_id.is.null,category_id.in.(\(list)))" : "&category_id=in.(\(list))"
        }
        let tail = (newest ? "&order=created_at.desc" : "&order=name.asc") + "&limit=\(limit)"
        if term.isEmpty { return try list(try await Api.shared.get(q + tail)) }
        do { return try list(try await Api.shared.get(q + searchFilter(term, accentless: true) + tail)) }
        catch { return try list(try await Api.shared.get(q + searchFilter(term, accentless: false) + tail)) }
    }

    static func product(_ id: Int) async throws -> CatalogItem? {
        let rows: [CatalogItem] = try list(try await Api.shared.get("/rest/v1/v_catalog?select=*&id=eq.\(id)"))
        return rows.first
    }

    /// Hàng ưu đãi đang chạy; kind: SALE | DISCOUNT | CLEARANCE, nil = tất cả
    static func deals(kind: String? = nil) async throws -> [DealItem] {
        try list(try await Api.shared.get("/rest/v1/v_deals?select=*" + (kind.map { "&kind=eq.\($0)" } ?? "") + "&order=percent_off.desc&limit=200"))
    }

    /// Danh mục; máy chủ chưa cập nhật (chưa có cột sort_order) thì đọc kiểu cũ để không mất hàng danh mục
    static func categories() async throws -> [CategoryItem] {
        do { return try list(try await Api.shared.get("/rest/v1/v_categories?select=*&order=sort_order.asc,name.asc")) }
        catch { return try list(try await Api.shared.get("/rest/v1/v_categories?select=*&order=name.asc")) }
    }

    /// Một trang danh mục sản phẩm + tổng số (cuộn tới đâu tải tới đó); còn hàng lên trước
    static func catalogPage(categoryIds: [Int]?, withUncategorized: Bool, query: String, offset: Int, limit: Int = 40,
                            inStockOnly: Bool = false, brand: String? = nil, sort: CatalogSort = .relevant) async throws -> ([CatalogItem], Int?) {
        var q = "/rest/v1/v_catalog?select=*"
        let term = query.trimmingCharacters(in: .whitespaces)
            .replacingOccurrences(of: ",", with: " ").replacingOccurrences(of: "(", with: " ").replacingOccurrences(of: ")", with: " ")
        if term.isEmpty, let ids = categoryIds {
            let list = ids.map(String.init).joined(separator: ",")
            q += withUncategorized ? "&or=(category_id.is.null,category_id.in.(\(list)))" : "&category_id=in.(\(list))"
        }
        if inStockOnly { q += "&in_stock=is.true" }
        if let brand, !brand.isEmpty { q += "&brand=eq." + enc(brand) }
        let tail = "&order=\(sort.order)&limit=\(limit)&offset=\(offset)"
        if term.isEmpty {
            let (data, total) = try await Api.shared.getPage(q + tail)
            return (try list(data), total)
        }
        do {
            let (data, total) = try await Api.shared.getPage(q + searchFilter(term, accentless: true) + tail)
            return (try list(data), total)
        } catch {
            // Máy chủ chưa chạy schema.sql mới (chưa có cột search_text): tìm kiểu cũ
            let (data, total) = try await Api.shared.getPage(q + searchFilter(term, accentless: false) + tail)
            return (try list(data), total)
        }
    }

    /// Sản phẩm bán chạy 60 ngày gần nhất (bảng xem v_best_sellers); máy chủ chưa có thì trả rỗng
    static func bestSellers(limit: Int = 12) async -> [CatalogItem] {
        (try? list(try await Api.shared.get("/rest/v1/v_best_sellers?select=*&order=sales_rank.asc&limit=\(limit)"))) ?? []
    }
    static func promotions() async throws -> [PromotionItem] { try list(try await Api.shared.get("/rest/v1/v_promotions?select=*&order=start_at.asc")) }
    static func gifts() async throws -> [GiftItem] { try list(try await Api.shared.get("/rest/v1/v_gifts?select=*&order=points_cost.asc")) }
    static func tiers() async throws -> [TierItem] { try list(try await Api.shared.get("/rest/v1/v_tiers?select=*&order=min_spend.asc")) }

    /// Bài chung + bài shop gửi riêng cho mình (bài riêng lên trước)
    static func posts() async throws -> [PostItem] {
        let rows: [PostItem] = try list(try await Api.shared.rpc("my_posts"))
        return rows.sorted { ($0.personal ?? false) && !($1.personal ?? false) }
    }

    static func storeInfo() async throws -> StoreInfo {
        let data = try await Api.shared.get("/rest/v1/v_store?select=*")
        var info = StoreInfo()
        guard let rows = try JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return info }
        for r in rows {
            guard let key = r["key"] as? String, let raw = (r["value"] as? String)?.data(using: .utf8),
                  let v = try? JSONSerialization.jsonObject(with: raw) as? [String: Any] else { continue }
            if key == "store_info" { info.name = v["name"] as? String ?? ""; info.address = v["address"] as? String ?? "" }
            if key == "bill" { info.phone = v["phone"] as? String ?? ""; info.footer = v["footer"] as? String ?? "" }
        }
        return info
    }

    // MARK: Của khách

    static func account() async throws -> Account { try one(try await Api.shared.rpc("my_account")) }
    static func linkCode() async throws -> LinkCode { try one(try await Api.shared.rpc("my_link_code")) }
    static func pointsHistory(limit: Int = 50) async throws -> [PointTx] { try list(try await Api.shared.rpc("my_points_history", ["p_limit": limit])) }
    static func orders(limit: Int = 30) async throws -> [OrderSummary] { try list(try await Api.shared.rpc("my_orders", ["p_limit": limit])) }
    static func orderLines(_ orderId: Int) async throws -> [OrderLine] { try list(try await Api.shared.rpc("my_order_items", ["p_order_id": orderId])) }
    static func redemptions() async throws -> [Redemption] { try list(try await Api.shared.rpc("my_redemptions")) }

    /// Đổi quà -> id phiếu (chờ nhận)
    static func redeem(giftId: Int, quantity: Int) async throws -> Int {
        let data = try await Api.shared.rpc("redeem_gift", ["p_gift_id": giftId, "p_qty": quantity])
        let o = try JSONSerialization.jsonObject(with: data) as? [String: Any]
        return (o?["id"] as? NSNumber)?.intValue ?? 0
    }

    static func cancelRedemption(_ id: Int) async throws { _ = try await Api.shared.rpc("cancel_my_redemption", ["p_id": id]) }

    /// Gửi đơn giữ hàng. type: PICKUP | DELIVERY -> id đơn
    static func createReservation(type: String, address: String, note: String, items: [HoldItem]) async throws -> Int {
        let lines: [[String: Any]] = items.map { h in
            var o: [String: Any] = ["product_id": h.productId, "quantity": h.quantity]
            if let d = h.dealId { o["deal_id"] = d }
            return o
        }
        let p: [String: Any] = ["type": type, "address": address, "note": note, "items": lines]
        let data = try await Api.shared.rpc("create_reservation", ["p": p])
        let o = try JSONSerialization.jsonObject(with: data) as? [String: Any]
        return (o?["id"] as? NSNumber)?.intValue ?? 0
    }

    static func myReservations() async throws -> [MyReservation] { try list(try await Api.shared.rpc("my_reservations")) }
    static func cancelReservation(_ id: Int) async throws { _ = try await Api.shared.rpc("cancel_my_reservation", ["p_id": id]) }

    /// Khách tự cập nhật ngày sinh / giới tính
    static func updateProfile(birthday: String, gender: String) async throws {
        _ = try await Api.shared.rpc("update_my_profile", ["p_birthday": birthday, "p_gender": gender])
    }

    /// Khách tự xóa tài khoản app (Apple yêu cầu). Hồ sơ, điểm, hóa đơn tại shop vẫn giữ.
    static func deleteMyAccount() async throws { _ = try await Api.shared.rpc("delete_my_account") }
}

/// Thương hiệu (bảng xem v_brands)
struct BrandItem: Decodable, Identifiable, Hashable {
    let brand: String
    let productCount: Int?
    var id: String { brand }
}
