import Foundation

/// Nhập Excel (cùng cột, cùng quy tắc với bản web): hàng hóa, nhà cung cấp, khách hàng, đơn hàng
enum ImportKind: String, CaseIterable, Identifiable {
    case products = "Hàng hóa", suppliers = "Nhà cung cấp", customers = "Khách hàng", orders = "Đơn hàng"
    var id: String { rawValue }
}

struct ImportPlan {
    var summary: [(String, String)] = []
    var issues: [String] = []
    var apply: (_ progress: @escaping (String) -> Void) async throws -> String = { _ in "" }
}

enum Importer {
    // MARK: Chuẩn hóa
    static func norm(_ s: String) -> String {
        s.replacingOccurrences(of: "đ", with: "d").replacingOccurrences(of: "Đ", with: "d").folding(options: [.diacriticInsensitive, .caseInsensitive], locale: .current)
            .lowercased().filter { $0.isLetter || $0.isNumber }
    }
    /// "435.000" -> 435000; "1,5" -> 1.5; "12000" -> 12000
    static func number(_ raw: String) -> Double? {
        var s = raw.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: " ", with: "").replacingOccurrences(of: "đ", with: "")
        if s.isEmpty { return nil }
        if s.range(of: "^-?\\d{1,3}(\\.\\d{3})+(,\\d+)?$", options: .regularExpression) != nil { s = s.replacingOccurrences(of: ".", with: "").replacingOccurrences(of: ",", with: ".") }
        else if s.contains(",") && !s.contains(".") { s = s.replacingOccurrences(of: ",", with: ".") }
        else { s = s.replacingOccurrences(of: ",", with: "") }
        return Double(s)
    }
    static func int(_ raw: String) -> Int? { number(raw).map { Int($0.rounded()) } }
    static func yesNo(_ raw: String, _ def: Bool) -> Bool {
        let n = norm(raw); if n.isEmpty { return def }
        if ["co", "x", "yes", "1", "true", "dung"].contains(n) { return true }
        if ["khong", "no", "0", "false", "sai"].contains(n) { return false }
        return def
    }
    /// Ngày: ô ngày Excel (số), "dd/mm/yyyy[ hh:mm[:ss]]", "yyyy-mm-dd" -> mili-giây (giờ máy)
    static func date(_ raw: String, keepTime: Bool = false) -> Int? {
        let s = raw.trimmingCharacters(in: .whitespaces); if s.isEmpty { return nil }
        if let v = Double(s), v > 20000, v < 80000 {
            let secs = (v - 25569) * 86400
            var utc = Calendar(identifier: .gregorian); utc.timeZone = TimeZone(identifier: "UTC")!
            let c = utc.dateComponents([.year, .month, .day, .hour, .minute, .second], from: Date(timeIntervalSince1970: secs.rounded()))
            guard let d = Calendar.current.date(from: keepTime ? c : DateComponents(year: c.year, month: c.month, day: c.day)) else { return nil }
            return Int(d.timeIntervalSince1970 * 1000)
        }
        let parts = s.split(whereSeparator: { " T".contains($0) })
        let dp = parts[0].split(whereSeparator: { "/-.".contains($0) }).compactMap { Int($0) }
        guard dp.count == 3 else { return nil }
        var c = DateComponents()
        if dp[0] > 31 { c.year = dp[0]; c.month = dp[1]; c.day = dp[2] } else { c.day = dp[0]; c.month = dp[1]; c.year = dp[2] < 100 ? 2000 + dp[2] : dp[2] }
        if keepTime, parts.count > 1 {
            let tp = parts[1].split(separator: ":").compactMap { Int($0) }
            c.hour = tp.first; c.minute = tp.count > 1 ? tp[1] : 0; c.second = tp.count > 2 ? tp[2] : 0
        }
        guard let m = c.month, (1...12).contains(m), let d = Calendar.current.date(from: c) else { return nil }
        return Int(d.timeIntervalSince1970 * 1000)
    }

    /// Cột: (khóa, tên, bắt buộc, tên khác)
    static let columns: [ImportKind: [(String, String, Bool, [String])]] = [
        .products: [("sku", "Mã SKU", true, ["masku", "sku", "mahang", "mahanghoa", "masp", "masanpham"]), ("name", "Tên sản phẩm", true, ["tensanpham", "tenhang", "tenhanghoa", "ten", "tensp"]),
                    ("brand", "Thương hiệu", false, ["thuonghieu", "nhanhieu", "hang", "brand"]), ("origin", "Xuất xứ", false, ["xuatxu", "nuocsanxuat", "origin"]),
                    ("category", "Danh mục", false, ["danhmuc", "nhomhang", "loaihang", "loai", "category"]), ("variant", "Dung tích / màu", false, ["dungtichmau", "dungtich", "mau", "quycach", "phienban", "variant"]),
                    ("unit", "Đơn vị tính", false, ["donvitinh", "dvt", "donvi", "unit"]), ("barcode", "Mã vạch", false, ["mavach", "barcode", "ean"]),
                    ("cost", "Giá vốn", false, ["giavon", "gianhap", "cost"]), ("price", "Giá bán", true, ["giaban", "gia", "price"]),
                    ("minStock", "Tồn tối thiểu", false, ["tontoithieu", "nguongcanhbao", "minstock"]), ("trackExpiry", "Quản lý HSD", false, ["quanlyhsd", "quanlyhansudung", "cohsd"]),
                    ("active", "Đang kinh doanh", false, ["dangkinhdoanh", "kinhdoanh", "active"]), ("description", "Mô tả", false, ["mota", "description"]),
                    ("qty", "Số lượng nhập kho", false, ["soluongnhapkho", "soluongnhap", "tondauky", "tonkho", "soluong"]), ("supplier", "Nhà cung cấp", false, ["nhacungcap", "ncc", "tennhacungcap"]),
                    ("lot", "Số lô", false, ["solo", "lot"]), ("expiry", "Hạn sử dụng", false, ["hansudung", "hsd", "ngayhethan"]), ("mfg", "Ngày sản xuất", false, ["ngaysanxuat", "nsx"]),
                    ("imageUrl", "Ảnh (đường dẫn)", false, ["anhduongdan", "anh", "hinhanh", "anhsanpham", "linkanh", "duongdananh", "urlanh", "image", "imageurl", "hinh"])],
        .suppliers: [("name", "Tên nhà cung cấp", true, ["tennhacungcap", "nhacungcap", "tenncc", "ncc", "ten"]), ("phone", "Điện thoại", false, ["dienthoai", "sodienthoai", "sdt"]),
                     ("address", "Địa chỉ", false, ["diachi"]), ("note", "Ghi chú", false, ["ghichu", "mathangcungcap"])],
        .customers: [("name", "Họ tên", true, ["hoten", "tenkhachhang", "tenkhach", "khachhang", "ten"]), ("phone", "Số điện thoại", true, ["sodienthoai", "sdt", "dienthoai"]),
                     ("address", "Địa chỉ", false, ["diachi"]), ("points", "Điểm tích lũy", false, ["diemtichluy", "diem", "points"]),
                     ("birthday", "Ngày sinh", false, ["ngaysinh", "sinhnhat", "birthday", "dob"]), ("gender", "Giới tính", false, ["gioitinh", "gender", "sex"])],
        .orders: [("code", "Mã hóa đơn", true, ["mahoadon", "sohoadon", "mahd", "madon", "sohd"]), ("date", "Ngày bán", true, ["ngayban", "ngay", "ngaygio", "thoigian", "ngayhoadon", "thoigiantao"]),
                  ("sku", "Mã SKU", true, ["masku", "sku", "mahang", "masp", "mavach", "barcode"]), ("productName", "Tên hàng", false, ["tenhang", "tensanpham"]),
                  ("qty", "Số lượng", true, ["soluong", "sl"]), ("price", "Đơn giá", false, ["dongia", "giaban", "gia"]), ("cost", "Giá vốn", false, ["giavon"]),
                  ("supplier", "Nhà cung cấp", false, ["nhacungcap", "ncc", "tennhacungcap"]), ("customerPhone", "SĐT khách", false, ["sdtkhach", "sodienthoaikhach", "sodienthoai", "sdt", "dienthoai"]),
                  ("customerCode", "Mã khách KiotViet", false, ["makhachkiotviet", "makhachhang", "makh", "makhach"]), ("customerName", "Tên khách", false, ["tenkhach", "tenkhachhang", "khachhang", "hoten"]),
                  ("discount", "Giảm giá hóa đơn", false, ["giamgiahoadon", "giamgia", "chietkhau"]), ("method", "Thanh toán", false, ["thanhtoan", "phuongthucthanhtoan", "hinhthucthanhtoan", "hinhthuc"]),
                  ("status", "Trạng thái", false, ["trangthai"]), ("note", "Ghi chú", false, ["ghichu"])]
    ]

    /// Dòng đầu = tiêu đề -> mảng [khóa: giá trị]
    static func map(_ rows: [[String]], _ kind: ImportKind) throws -> [[String: String]] {
        guard let header = rows.first else { throw ApiError(message: "File trống") }
        let cols = columns[kind]!
        var index: [String: Int] = [:]
        for (i, h) in header.enumerated() {
            let n = norm(h); if n.isEmpty { continue }
            if let c = cols.first(where: { index[$0.0] == nil && (norm($0.1) == n || $0.3.contains(n)) }) { index[c.0] = i }
        }
        let missing = cols.filter { $0.2 && index[$0.0] == nil }.map(\.1)
        if !missing.isEmpty { throw ApiError(message: "Thiếu cột bắt buộc: \(missing.joined(separator: ", "))") }
        return rows.dropFirst().compactMap { r in
            var o: [String: String] = [:]
            for (k, i) in index where i < r.count { let v = r[i].trimmingCharacters(in: .whitespacesAndNewlines); if !v.isEmpty { o[k] = v } }
            return o.isEmpty ? nil : o
        }
    }

    static func chunks<T>(_ a: [T], _ n: Int) -> [[T]] { stride(from: 0, to: a.count, by: n).map { Array(a[$0..<min($0 + n, a.count)]) } }

    // MARK: Lập kế hoạch
    static func plan(_ kind: ImportKind, rows: [[String: String]], fileName: String, historyMode: Bool, awardPoints: Bool) async throws -> ImportPlan {
        switch kind {
        case .suppliers: return try await planSuppliers(rows)
        case .customers: return try await planCustomers(rows, fileName: fileName)
        case .products: return try await planProducts(rows, fileName: fileName)
        case .orders: return try await planOrders(rows, fileName: fileName, history: historyMode, award: awardPoints)
        }
    }

    static func planSuppliers(_ rows: [[String: String]]) async throws -> ImportPlan {
        let existing = Dictionary(((try await Repo.suppliers())).map { (norm($0.name ?? ""), $0) }, uniquingKeysWith: { a, _ in a })
        var plan = ImportPlan(); var items: [(Supplier?, [String: Any])] = []; var seen = Set<String>()
        for (i, r) in rows.enumerated() {
            guard let name = r["name"] else { plan.issues.append("Dòng \(i + 2): thiếu tên nhà cung cấp"); continue }
            let k = norm(name); if seen.contains(k) { continue }; seen.insert(k)
            items.append((existing[k], ["name": name, "phone": r["phone"] ?? existing[k]?.phone ?? "", "address": r["address"] ?? existing[k]?.address ?? "", "note": r["note"] ?? existing[k]?.note ?? ""]))
        }
        plan.summary = [("Thêm mới", "\(items.filter { $0.0 == nil }.count)"), ("Cập nhật", "\(items.filter { $0.0 != nil }.count)")]
        plan.apply = { progress in
            for (n, it) in items.enumerated() {
                if let e = it.0 { try await Repo.update("suppliers", id: e.id, it.1) } else { let _: Supplier = try await Repo.insert("suppliers", it.1) }
                if n % 20 == 0 { progress("Đã ghi \(n)/\(items.count) nhà cung cấp") }
            }
            return "Đã nhập \(items.count) nhà cung cấp"
        }
        return plan
    }

    static func allCustomers() async throws -> [Customer] { try await Repo.allPages("/rest/v1/customers?select=*&order=id.asc") }

    static func planCustomers(_ rows: [[String: String]], fileName: String) async throws -> ImportPlan {
        let existing = Dictionary((try await allCustomers()).compactMap { c in c.phone.map { ($0, c) } }, uniquingKeysWith: { a, _ in a })
        var plan = ImportPlan(); var items: [(Customer?, [String: Any], Int?)] = []; var seen = Set<String>()
        for (i, r) in rows.enumerated() {
            let ph = Config.normalizePhone(r["phone"] ?? "")
            guard let name = r["name"], (10...11).contains(ph.count) else { plan.issues.append("Dòng \(i + 2): thiếu họ tên hoặc SĐT không hợp lệ"); continue }
            if seen.contains(ph) { plan.issues.append("Dòng \(i + 2): SĐT \(ph) bị lặp, bỏ qua"); continue }; seen.insert(ph)
            var row: [String: Any] = ["name": name, "phone": ph]
            if let a = r["address"] { row["address"] = a }
            if let b = r["birthday"] { if let p = Birthday.parse(b) { row["birthday"] = p } else { plan.issues.append("Dòng \(i + 2): ngày sinh \"\(b)\" không hợp lệ, bỏ qua ngày sinh") } }
            if let g = r["gender"] { let n = norm(g); row["gender"] = n.hasPrefix("nu") || n == "female" ? "FEMALE" : (n.hasPrefix("nam") || n == "male" ? "MALE" : "OTHER") }
            items.append((existing[ph], row, r["points"].flatMap { int($0) }))
        }
        plan.summary = [("Thêm mới", "\(items.filter { $0.0 == nil }.count)"), ("Cập nhật", "\(items.filter { $0.0 != nil }.count)"),
                        ("Có cột điểm", "\(items.filter { $0.2 != nil }.count)")]
        plan.apply = { progress in
            for (n, it) in items.enumerated() {
                var id = it.0?.id ?? 0
                if let e = it.0 { try await Repo.update("customers", id: e.id, it.1) } else { let c: Customer = try await Repo.insert("customers", it.1); id = c.id }
                if let pts = it.2 {
                    let delta = pts - (it.0?.points ?? 0)
                    if delta != 0 { try await Repo.adjustPoints(customerId: id, delta: delta, reason: "Nhập từ Excel: \(fileName)") }
                }
                if n % 20 == 0 { progress("Đã ghi \(n)/\(items.count) khách") }
            }
            return "Đã nhập \(items.count) khách hàng"
        }
        return plan
    }

    struct LotLine { let sku: String; let qty: Int; let cost: Int; let lot: String; let exp: Int?; let mfg: Int?; let supplier: String }

    static func planProducts(_ rows: [[String: String]], fileName: String) async throws -> ImportPlan {
        let products = try await Repo.allProducts()
        let bySku = Dictionary(products.compactMap { p in p.sku.map { ($0.uppercased(), p) } }, uniquingKeysWith: { a, _ in a })
        let cats = Dictionary((try await Repo.categories()).map { (norm($0.name ?? ""), $0.id) }, uniquingKeysWith: { a, _ in a })
        let sups = Dictionary((try await Repo.suppliers()).map { (norm($0.name ?? ""), $0.id) }, uniquingKeysWith: { a, _ in a })
        var plan = ImportPlan()
        var newRows: [String: [String: Any]] = [:], updates: [(Int, [String: Any])] = [], lots: [LotLine] = []
        var newCats: [String: String] = [:], newSups: [String: String] = [:], order: [String] = []
        var track: [String: Bool] = [:]
        for (i, r) in rows.enumerated() {
            guard let sku = r["sku"]?.uppercased() else { plan.issues.append("Dòng \(i + 2): thiếu mã SKU"); continue }
            let exist = bySku[sku]
            if newRows[sku] == nil && !updates.contains(where: { $0.0 == exist?.id }) && (r["name"] != nil || exist != nil) {
                var row: [String: Any] = [:]
                for k in ["name", "brand", "origin", "variant", "unit", "barcode", "description"] { if let v = r[k] { row[k] = v } }
                if let v = r["imageUrl"], v.lowercased().hasPrefix("http") { row["image_url"] = v }
                if let v = r["price"].flatMap({ int($0) }) { row["sale_price"] = v }
                if let v = r["minStock"].flatMap({ int($0) }) { row["min_stock"] = v }
                if let v = r["trackExpiry"] { row["track_expiry"] = yesNo(v, true) }
                if let v = r["active"] { row["active"] = yesNo(v, true) }
                if let c = r["category"] { let k = norm(c); if cats[k] == nil { newCats[k] = c }; row["__cat"] = k }
                if let e = exist { updates.append((e.id, row)); track[sku] = (row["track_expiry"] as? Bool) ?? e.tracksExpiry }
                else {
                    guard row["name"] != nil, row["sale_price"] != nil else { plan.issues.append("Dòng \(i + 2): sản phẩm mới \(sku) cần tên và giá bán"); continue }
                    row["sku"] = sku; if let c = r["cost"].flatMap({ int($0) }) { row["cost_price"] = c }
                    newRows[sku] = row; order.append(sku); track[sku] = (row["track_expiry"] as? Bool) ?? true
                }
            }
            if let q = r["qty"].flatMap({ int($0) }), q > 0 {
                guard bySku[sku] != nil || newRows[sku] != nil else { plan.issues.append("Dòng \(i + 2): \(sku) chưa có tên / giá bán, bỏ qua lô"); continue }
                guard let cost = r["cost"].flatMap({ int($0) }) ?? bySku[sku]?.costPrice else { plan.issues.append("Dòng \(i + 2): lô \(sku) thiếu giá vốn"); continue }
                let exp = r["expiry"].flatMap { date($0) }
                if (track[sku] ?? true) && exp == nil { plan.issues.append("Dòng \(i + 2): lô \(sku) thiếu hạn sử dụng (hàng quản lý HSD)"); continue }
                if let e = exp, e < Fmt.dayStart() { plan.issues.append("Dòng \(i + 2): lô \(sku) đã hết hạn, bỏ qua"); continue }
                let s = r["supplier"] ?? ""; if !s.isEmpty && sups[norm(s)] == nil { newSups[norm(s)] = s }
                lots.append(LotLine(sku: sku, qty: q, cost: cost, lot: (r["lot"] ?? "").uppercased(), exp: exp, mfg: r["mfg"].flatMap { date($0) }, supplier: norm(s)))
            }
        }
        plan.summary = [("Sản phẩm mới", "\(newRows.count)"), ("Cập nhật", "\(updates.count)"), ("Lô nhập kho", "\(lots.count) (\(lots.reduce(0) { $0 + $1.qty }) sp)"),
                        ("Danh mục mới", "\(newCats.count)"), ("Nhà cung cấp mới", "\(newSups.count)")]
        plan.apply = { progress in
            var catId = cats, supId = sups
            for (k, n) in newCats { let c: Category = try await Repo.insert("categories", ["name": n]); catId[k] = c.id }
            for (k, n) in newSups { let s: Supplier = try await Repo.insert("suppliers", ["name": n]); supId[k] = s.id }
            func resolve(_ row: [String: Any]) -> [String: Any] {
                var r = row; if let k = r.removeValue(forKey: "__cat") as? String { r["category_id"] = catId[k] ?? NSNull() }; return r
            }
            var skuId = Dictionary(uniqueKeysWithValues: bySku.map { ($0.key, $0.value.id) })
            for (n, part) in chunks(order, 200).enumerated() {
                let saved: [Product] = try Repo.list(try await Api.shared.callReturning("POST", "/rest/v1/products?select=id,sku", body: part.map { resolve(newRows[$0]!) }))
                for p in saved { if let s = p.sku { skuId[s.uppercased()] = p.id } }
                progress("Đã thêm \(min((n + 1) * 200, order.count))/\(order.count) sản phẩm")
            }
            for (n, u) in updates.enumerated() { try await Repo.update("products", id: u.0, resolve(u.1)); if n % 20 == 0 { progress("Đã cập nhật \(n)/\(updates.count) sản phẩm") } }
            let groups = Dictionary(grouping: lots, by: \.supplier)
            for (k, ls) in groups {
                for part in chunks(ls, 200) {
                    let lines: [[String: Any]] = part.compactMap { l in
                        guard let pid = skuId[l.sku] else { return nil }
                        var o: [String: Any] = ["product_id": pid, "quantity": l.qty, "unit_cost": l.cost, "lot_number": l.lot]
                        o["expiry_date"] = l.exp.map { $0 as Any } ?? NSNull(); o["manufacture_date"] = l.mfg.map { $0 as Any } ?? NSNull(); return o
                    }
                    _ = try await Repo.receiveGoods(supplierId: k.isEmpty ? nil : supId[k], note: "Nhập từ Excel: \(fileName)", lines: lines)
                    progress("Đang nhập kho...")
                }
            }
            return "Đã nhập \(order.count) sản phẩm mới, cập nhật \(updates.count), nhập kho \(lots.count) lô"
        }
        return plan
    }

    struct OrderDraft { var code: String; var at: Int; var lines: [[String: Any]] = []; var customerId: Int?; var newPhone: String?; var newName: String?
                        var discount = 0; var method = "Tiền mặt"; var note = ""; var bad = false }

    static func planOrders(_ rows: [[String: String]], fileName: String, history: Bool, award: Bool) async throws -> ImportPlan {
        let products = try await Repo.allProducts()
        let bySku = Dictionary(products.compactMap { p in p.sku.map { ($0.uppercased(), p) } }, uniquingKeysWith: { a, _ in a })
        let byBarcode = Dictionary(products.compactMap { p in (p.barcode ?? "").isEmpty ? nil : (p.barcode!, p) }, uniquingKeysWith: { a, _ in a })
        let customers = try await allCustomers()
        let byPhone = Dictionary(customers.compactMap { c in c.phone.map { ($0, c) } }, uniquingKeysWith: { a, _ in a })
        let byName = Dictionary(grouping: customers, by: { norm($0.name ?? "") })
        let sups = Dictionary((try await Repo.suppliers()).map { (norm($0.name ?? ""), $0.id) }, uniquingKeysWith: { a, _ in a })
        var plan = ImportPlan(); var drafts: [String: OrderDraft] = [:]; var order: [String] = []
        var linkStats = ["sku": 0, "barcode": 0, "phone": 0, "code": 0, "name": 0, "new": 0, "walkin": 0]
        var cancelled = Set<String>()
        for (i, r) in rows.enumerated() {
            guard let code = r["code"] else { plan.issues.append("Dòng \(i + 2): thiếu mã hóa đơn"); continue }
            if norm(r["status"] ?? "").contains("huy") { cancelled.insert(code); continue }
            if drafts[code] == nil {
                guard let at = r["date"].flatMap({ date($0, keepTime: true) }) else { plan.issues.append("Dòng \(i + 2): \(code) ngày bán không hợp lệ"); continue }
                var d = OrderDraft(code: code, at: at)
                d.discount = r["discount"].flatMap { int($0) } ?? 0
                if let m = r["method"] { let n = norm(m); d.method = n.contains("chuyen") || n.contains("ck") ? "Chuyển khoản" : (n.contains("the") ? "Quẹt thẻ" : (n.contains("vi") ? "Ví điện tử" : "Tiền mặt")) }
                d.note = r["note"] ?? ""
                let ph = Config.normalizePhone(r["customerPhone"] ?? "")
                if (10...11).contains(ph.count), let c = byPhone[ph] { d.customerId = c.id; linkStats["phone"]! += 1 }
                else if let kc = r["customerCode"], case let digits = kc.filter(\.isNumber), !digits.isEmpty,
                        let c = byPhone["0000" + String((String(repeating: "0", count: max(0, 6 - digits.count)) + digits).suffix(6))] { d.customerId = c.id; linkStats["code"]! += 1 }
                else if let n = r["customerName"], let list = byName[norm(n)], list.count == 1 { d.customerId = list[0].id; linkStats["name"]! += 1 }
                else if (10...11).contains(ph.count) { d.newPhone = ph; d.newName = r["customerName"] ?? ph; linkStats["new"]! += 1 }
                else { linkStats["walkin"]! += 1 }
                drafts[code] = d; order.append(code)
            }
            guard var d = drafts[code] else { continue }
            let key = r["sku"] ?? ""
            let p: Product? = bySku[key.uppercased()].map { linkStats["sku"]! += 1; return $0 } ?? byBarcode[key].map { linkStats["barcode"]! += 1; return $0 }
            guard let prod = p, let q = r["qty"].flatMap({ int($0) }), q > 0 else {
                plan.issues.append("Dòng \(i + 2): \(code) - không tìm thấy sản phẩm \"\(key)\" hoặc số lượng sai: bỏ cả hóa đơn"); d.bad = true; drafts[code] = d; continue
            }
            var line: [String: Any] = ["product_id": prod.id, "quantity": q, "unit_price": r["price"].flatMap { int($0) } ?? prod.price]
            if history {
                line["unit_cost"] = r["cost"].flatMap { int($0) } ?? prod.costPrice ?? 0
                line["supplier_id"] = r["supplier"].flatMap { sups[norm($0)] } ?? NSNull()
            } else { line["unit_cost"] = NSNull(); line["supplier_id"] = NSNull() }
            d.lines.append(line); drafts[code] = d
        }
        // Bỏ mã đã có trên hệ thống
        var existing = Set<String>()
        for part in chunks(order, 150) {
            let list = part.map { "\"\($0.replacingOccurrences(of: "\"", with: ""))\"" }.joined(separator: ",")
            let rows: [Order] = (try? Repo.list(try await Api.shared.get("/rest/v1/orders?select=id,code&code=in.(\(Repo.enc(list)))"))) ?? []
            rows.compactMap(\.code).forEach { existing.insert($0) }
        }
        let valid = order.compactMap { drafts[$0] }.filter { !$0.bad && !$0.lines.isEmpty && !existing.contains($0.code) }.sorted { $0.at < $1.at }
        plan.summary = [("Hóa đơn sẽ nhập", "\(valid.count)"), ("Dòng hàng", "\(valid.reduce(0) { $0 + $1.lines.count })"),
                        ("Bỏ qua: mã đã có", "\(existing.count)"), ("Bỏ qua: đã hủy", "\(cancelled.count)"), ("Hóa đơn lỗi", "\(order.compactMap { drafts[$0] }.filter(\.bad).count)"),
                        ("Khách theo SĐT / mã / tên", "\(linkStats["phone"]!) / \(linkStats["code"]!) / \(linkStats["name"]!)"),
                        ("Khách mới / khách lẻ", "\(linkStats["new"]!) / \(linkStats["walkin"]!)"), ("Chế độ", history ? "Chỉ lưu lịch sử (không trừ kho, không tích điểm)" : "Trừ kho như bán thật")]
        plan.apply = { progress in
            var newIds: [String: Int] = [:]
            let newCust = Dictionary(valid.compactMap { d in d.newPhone.map { ($0, d.newName ?? $0) } }, uniquingKeysWith: { a, _ in a })
            for (ph, name) in newCust { let c: Customer = try await Repo.insert("customers", ["name": name, "phone": ph]); newIds[ph] = c.id }
            var ok = 0, failed: [String] = []
            for part in chunks(valid, 100) {
                let payload: [[String: Any]] = part.map { d in
                    var o: [String: Any] = ["code": d.code, "created_at": d.at, "discount": d.discount, "points_used": 0, "payment_method": d.method, "amount_paid": 0,
                                            "note": [d.note, "Nhập từ Excel: \(fileName)"].filter { !$0.isEmpty }.joined(separator: " • "),
                                            "deduct_stock": !history, "award_points": !history && award, "lines": d.lines]
                    o["customer_id"] = (d.customerId ?? d.newPhone.flatMap { newIds[$0] }).map { $0 as Any } ?? NSNull()
                    return o
                }
                let data = try await Api.shared.rpc("import_orders", ["p_orders": payload])
                let res = (try? JSONSerialization.jsonObject(with: data) as? [[String: Any]]) ?? []
                for r in res { if (r["ok"] as? Bool) == true { ok += 1 } else { failed.append("\(r["code"] ?? ""): \(r["error"] ?? "")") } }
                progress("Đã nhập \(ok)/\(valid.count) hóa đơn")
            }
            return "Đã nhập \(ok) hóa đơn" + (failed.isEmpty ? "" : ", lỗi \(failed.count): " + failed.prefix(5).joined(separator: "; "))
        }
        return plan
    }
}
