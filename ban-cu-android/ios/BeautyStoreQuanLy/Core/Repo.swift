import Foundation

/// Đọc / ghi dữ liệu trên máy chủ (cùng bảng, hàm với web và Android)
enum Repo {
    static let decoder: JSONDecoder = { let d = JSONDecoder(); d.keyDecodingStrategy = .convertFromSnakeCase; return d }()

    static func list<T: Decodable>(_ data: Data) throws -> [T] {
        if data.isEmpty || String(data: data, encoding: .utf8) == "null" { return [] }
        return try decoder.decode([T].self, from: data)
    }
    static func one<T: Decodable>(_ data: Data) throws -> T { try decoder.decode(T.self, from: data) }

    /// Đọc HẾT theo trang 1.000 dòng (máy chủ giới hạn 1.000 dòng mỗi lần đọc)
    static func allPages<T: Decodable>(_ path: String) async throws -> [T] {
        var out: [T] = []
        var offset = 0
        while true {
            let sep = path.contains("?") ? "&" : "?"
            let page: [T] = try list(try await Api.shared.get(path + "\(sep)limit=1000&offset=\(offset)"))
            out += page
            if page.count < 1000 { return out }
            offset += 1000
        }
    }

    static func enc(_ s: String) -> String {
        var allowed = CharacterSet.alphanumerics; allowed.insert(charactersIn: "-._~")
        return s.addingPercentEncoding(withAllowedCharacters: allowed) ?? s
    }

    // MARK: Nhân viên & cài đặt

    static func me(authId: String) async throws -> StaffUser? {
        let rows: [StaffUser] = try list(try await Api.shared.get("/rest/v1/users?select=*&auth_id=eq.\(authId)"))
        return rows.first
    }

    static func settings() async throws -> StoreSettings {
        let data = try await Api.shared.get("/rest/v1/store_settings?select=key,value")
        var s = StoreSettings()
        guard let rows = try JSONSerialization.jsonObject(with: data) as? [[String: Any]] else { return s }
        for r in rows {
            guard let key = r["key"] as? String, let raw = r["value"] as? String else { continue }
            let obj = raw.data(using: .utf8).flatMap { try? JSONSerialization.jsonObject(with: $0) as? [String: Any] }
            switch key {
            case "store_info":
                s.storeName = obj?["name"] as? String ?? ""; s.address = obj?["address"] as? String ?? ""; s.taxCode = obj?["taxCode"] as? String ?? ""
                s.location = obj?["location"] as? String ?? ""; s.representative = obj?["representative"] as? String ?? ""
            case "tax":
                s.vat = (obj?["vat"] as? NSNumber)?.doubleValue ?? 1.5; s.pit = (obj?["pit"] as? NSNumber)?.doubleValue ?? 0.5
                s.threshold = (obj?["threshold"] as? NSNumber)?.intValue ?? 1_000_000_000
                s.taxMethods = obj?["methods"] as? [String] ?? ["Chuyển khoản", "Quẹt thẻ"]
            case "bill": s.billPhone = obj?["phone"] as? String ?? ""; s.billFooter = obj?["footer"] as? String ?? ""
            case "expiry_warning_days": s.expiryWarningDays = Int(raw) ?? 90
            case "image_server": s.imageServer = raw.trimmingCharacters(in: CharacterSet(charactersIn: "\" ")).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            case "loyalty":
                do {
                    var c = LoyaltyConfig()
                    if let o = obj {
                        c.enabled = o["enabled"] as? Bool ?? true
                        c.earnStep = (o["earnStep"] as? NSNumber)?.intValue ?? 100_000
                        c.pointValue = (o["pointValue"] as? NSNumber)?.intValue ?? 1_000
                        c.minRedeemPoints = (o["minRedeemPoints"] as? NSNumber)?.intValue ?? 0
                        c.maxRedeemPercent = (o["maxRedeemPercent"] as? NSNumber)?.intValue ?? 100
                        c.tierMonths = (o["tierMonths"] as? NSNumber)?.intValue ?? 0
                    }
                    s.loyalty = c
                }
            default: break
            }
        }
        return s
    }

    // MARK: Tổng quan

    static func summary(from: Int, to: Int) async throws -> ReportSummary? {
        let rows: [ReportSummary] = try list(try await Api.shared.rpc("report_summary", ["p_from": from, "p_to": to]))
        return rows.first
    }
    static func expiring(until: Int) async throws -> [ExpiringBatch] { try list(try await Api.shared.rpc("expiring_batches", ["p_until": until])) }
    static func lowStock() async throws -> [Product] { try await stockAlerts().low }

    /// Đọc hết sản phẩm đang bán (theo trang 1.000) để đếm ĐÚNG: sắp hết (còn hàng nhưng ≤ mức tối thiểu) và hết hàng
    static func stockAlerts() async throws -> (low: [Product], outCount: Int) {
        var all: [Product] = []
        var from = 0
        while true {
            let rows: [Product] = try list(try await Api.shared.get("/rest/v1/products?select=*&active=eq.true&order=stock.asc,id.asc&offset=\(from)&limit=1000"))
            all += rows
            if rows.count < 1000 { break }
            from += 1000
        }
        let low = all.filter { ($0.stock ?? 0) > 0 && ($0.stock ?? 0) <= ($0.minStock ?? 0) }
        return (low, all.filter { ($0.stock ?? 0) <= 0 }.count)
    }
    static func recentOrders(limit: Int = 6) async throws -> [Order] { try list(try await Api.shared.get("/rest/v1/orders?select=*&order=created_at.desc&limit=\(limit)")) }
    static func openReservationsCount() async -> Int {
        let rows: [IdOnly] = (try? list(try await Api.shared.get("/rest/v1/reservations?select=id&status=in.(PENDING,CONFIRMED)"))) ?? []
        return rows.count
    }
    static func soldOutDealsCount() async -> Int {
        let rows: [IdOnly] = (try? list(try await Api.shared.get("/rest/v1/product_deals?select=id&active=eq.true&sold_out_at=not.is.null"))) ?? []
        return rows.count
    }
    struct IdOnly: Decodable { let id: Int }

    // MARK: Bán hàng

    static func activeProducts() async throws -> [Product] { try await allPages("/rest/v1/products?select=*&active=eq.true&order=name.asc,id.asc") }
    static func categories() async throws -> [Category] { try list(try await Api.shared.get("/rest/v1/categories?select=id,name,parent_id,sort_order,icon&order=sort_order.asc,name.asc")) }
    static func activeDeals() async throws -> [Deal] { try list(try await Api.shared.get("/rest/v1/product_deals?select=*&active=eq.true&limit=1000")) }

    /// Tồn kho bán được của mọi sản phẩm (đọc theo trang)
    static func sellableStock() async throws -> [Int: SellableStock] {
        var out: [Int: SellableStock] = [:]
        var offset = 0
        while true {
            let page: [SellableStock] = try list(try await Api.shared.call("POST", "/rest/v1/rpc/sellable_stock?limit=1000&offset=\(offset)",
                                                                           body: ["p_today": Fmt.dayStart()]))
            for r in page { out[r.productId] = r }
            if page.count < 1000 { return out }
            offset += 1000
        }
    }

    /// Lô còn bán được (còn hàng, chưa hết hạn), hạn gần nhất trước
    static func sellableLots(productIds: [Int]) async throws -> [Int: [Batch]] {
        guard !productIds.isEmpty else { return [:] }
        let ids = productIds.map(String.init).joined(separator: ",")
        let today = Fmt.dayStart()
        let rows: [Batch] = try list(try await Api.shared.get(
            "/rest/v1/batches?select=id,product_id,lot_number,expiry_date,quantity,cost_price,supplier_name,created_at" +
            "&product_id=in.(\(ids))&quantity=gt.0&or=(expiry_date.is.null,expiry_date.gte.\(today))" +
            "&order=expiry_date.asc.nullslast,created_at.asc,id.asc&limit=1000"))
        return Dictionary(grouping: rows, by: \.productId)
    }

    static func searchCustomers(_ term: String) async throws -> [Customer] {
        let t = enc(term.trimmingCharacters(in: .whitespaces))
        return try list(try await Api.shared.get("/rest/v1/customers?select=*&or=(name.ilike.*\(t)*,phone.ilike.*\(t)*)&order=name.asc&limit=10"))
    }
    static func customer(phone: String) async throws -> Customer? {
        let rows: [Customer] = try list(try await Api.shared.get("/rest/v1/customers?select=*&phone=eq.\(enc(phone))&limit=1"))
        return rows.first
    }
    static func createCustomer(name: String, phone: String, address: String) async throws -> Customer {
        let data = try await Api.shared.callReturning("POST", "/rest/v1/customers?select=*", body: ["name": name, "phone": phone, "address": address])
        let rows: [Customer] = try list(data)
        guard let c = rows.first else { throw ApiError(message: "Không tạo được khách hàng") }
        return c
    }

    /// Thanh toán -> id hóa đơn. Dòng đã chọn lô gửi trước (máy chủ xử lý theo thứ tự)
    static func checkout(lines: [CartLine], customerId: Int?, discount: Int, pointsUsed: Int, method: String, amountPaid: Int, note: String) async throws -> Int {
        let ordered = lines.sorted { ($0.batchId != nil ? 0 : 1) < ($1.batchId != nil ? 0 : 1) }
        let payloadLines: [[String: Any]] = ordered.map { l in
            var o: [String: Any] = ["product_id": l.product.id, "quantity": l.quantity, "unit_price": l.price]
            if let d = l.dealId { o["deal_id"] = d }
            if let b = l.batchId { o["batch_id"] = b }
            return o
        }
        var p: [String: Any] = ["lines": payloadLines, "discount": discount, "points_used": pointsUsed,
                                "payment_method": method, "amount_paid": amountPaid, "note": note]
        p["customer_id"] = customerId.map { $0 as Any } ?? NSNull()
        let data = try await Api.shared.rpc("checkout", ["p": p])
        let v = try JSONSerialization.jsonObject(with: data, options: .fragmentsAllowed)
        guard let id = (v as? NSNumber)?.intValue else { throw ApiError(message: "Máy chủ không trả về mã hóa đơn") }
        return id
    }

    static func order(_ id: Int) async throws -> (Order, [OrderItem]) {
        async let o: [Order] = try list(try await Api.shared.get("/rest/v1/orders?select=*&id=eq.\(id)"))
        async let i: [OrderItem] = try list(try await Api.shared.get("/rest/v1/order_items?select=*&order_id=eq.\(id)&order=id.asc"))
        guard let order = try await o.first else { throw ApiError(message: "Không tìm thấy hóa đơn") }
        return (order, try await i)
    }

    // MARK: Mã từ app khách

    struct LinkResult: Decodable { let name: String?; let phone: String?; let points: Int?; let created: Bool? }
    struct RedemptionResult: Decodable { let code: String?; let giftName: String?; let quantity: Int?; let customerName: String?; let customerPhone: String? }

    static func linkCustomerAccount(_ code: String) async throws -> LinkResult { try one(try await Api.shared.rpc("link_customer_account", ["p_code": code])) }
    static func confirmRedemption(_ code: String) async throws -> RedemptionResult { try one(try await Api.shared.rpc("confirm_redemption", ["p_code": code])) }
}
