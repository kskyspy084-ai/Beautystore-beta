import Foundation

/// Sao lưu / khôi phục toàn bộ dữ liệu máy chủ.
/// Cùng định dạng file (.json.gz) với bản web và app Android: file tạo ở nơi nào cũng khôi phục được ở nơi khác.
enum Backup {
    /// Các bảng được nạp lại khi khôi phục (trùng public.backup_restore_tables() trên máy chủ)
    static let restoreTables = ["store_settings", "categories", "suppliers", "customers", "products", "batches",
                                "purchase_receipts", "purchase_items", "orders", "order_items", "point_transactions",
                                "loyalty_tiers", "gifts", "gift_redemptions", "promotions", "posts", "product_deals",
                                "reservations", "reservation_items"]
    /// Chỉ lưu để tham khảo, KHÔNG nạp lại (gắn với tài khoản đăng nhập)
    static let referenceTables = ["users", "customer_accounts"]
    static let confirmWord = "KHOI PHUC"

    static let labels: [String: String] = [
        "store_settings": "Cài đặt cửa hàng", "categories": "Danh mục", "suppliers": "Nhà cung cấp", "customers": "Khách hàng",
        "products": "Sản phẩm", "batches": "Lô hàng", "purchase_receipts": "Phiếu nhập", "purchase_items": "Dòng phiếu nhập",
        "orders": "Hóa đơn", "order_items": "Dòng hóa đơn", "point_transactions": "Nhật ký điểm", "loyalty_tiers": "Hạng thành viên",
        "gifts": "Quà tặng", "gift_redemptions": "Phiếu đổi quà", "promotions": "Khuyến mại tích điểm", "posts": "Bài đăng",
        "product_deals": "Hàng khuyến mại", "reservations": "Đơn giữ hàng", "reservation_items": "Dòng đơn giữ hàng",
        "users": "Nhân viên (tham khảo)", "customer_accounts": "Tài khoản app khách (tham khảo)"
    ]
    static func label(_ t: String) -> String { labels[t] ?? t }

    private static let page = 1000
    private static let chunk = 1000

    /// Thư mục lưu bản sao lưu trong máy (app Tệp > Trên iPhone > BeautyStore nếu bật chia sẻ tệp)
    static var folder: URL {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        let dir = docs.appendingPathComponent("SaoLuu", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    static func localFiles() -> [URL] {
        let keys: [URLResourceKey] = [.contentModificationDateKey, .fileSizeKey]
        let urls = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: keys)) ?? []
        return urls.filter { $0.lastPathComponent.hasSuffix(".json.gz") || $0.lastPathComponent.hasSuffix(".json") }
            .sorted { (mdate($0) ?? .distantPast) > (mdate($1) ?? .distantPast) }
    }
    static func mdate(_ u: URL) -> Date? { (try? u.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate }
    static func size(_ u: URL) -> Int { (try? u.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0 }

    private static func stamp(_ d: Date) -> String {
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyyMMdd-HHmm"
        return f.string(from: d)
    }

    // MARK: Sao lưu

    private static func readTable(_ table: String, progress: @escaping (String) -> Void) async throws -> [Any] {
        let order = table == "store_settings" ? "key" : table == "customer_accounts" ? "auth_id" : "id"
        var out: [Any] = []
        var from = 0
        while true {
            let data = try await Api.shared.get("/rest/v1/\(table)?select=*&order=\(order).asc&offset=\(from)&limit=\(page)")
            guard let rows = try JSONSerialization.jsonObject(with: data) as? [Any] else {
                throw ApiError(message: "Máy chủ trả dữ liệu không hợp lệ (\(table))")
            }
            out.append(contentsOf: rows)
            progress("Đang đọc \(label(table)): \(Fmt.num(out.count)) dòng")
            if rows.count < page { return out }
            from += page
        }
    }

    /// Đọc toàn bộ dữ liệu, nén gzip, lưu vào thư mục SaoLuu. Trả về đường dẫn file.
    static func export(prefix: String = "beautystore-saoluu", username: String,
                       progress: @escaping (String, Double) -> Void) async throws -> URL {
        let all = restoreTables + referenceTables
        var tables: [String: Any] = [:]
        var counts: [String: Int] = [:]
        for (i, t) in all.enumerated() {
            let rows = try await readTable(t) { msg in progress(msg, Double(i) / Double(all.count)) }
            tables[t] = rows
            counts[t] = rows.count
        }
        let now = Date()
        let server = Config.baseURL.replacingOccurrences(of: "https://", with: "").components(separatedBy: ".").first ?? ""
        let doc: [String: Any] = [
            "format": "beautystore-backup", "version": 1,
            "created_at": Int64(now.timeIntervalSince1970 * 1000), "created_by": username, "source": "ios",
            "server": server, "counts": counts, "tables": tables
        ]
        progress("Đang nén file...", 1)
        let json = try JSONSerialization.data(withJSONObject: doc)
        let gz = try Gzip.compress(json)
        let url = folder.appendingPathComponent("\(prefix)-\(stamp(now)).json.gz")
        try gz.write(to: url, options: .atomic)
        return url
    }

    // MARK: Đọc file

    struct File {
        let name: String
        let createdAt: Int?
        let createdBy: String
        let source: String
        let tables: [String: [Any]]
        var counts: [String: Int] { tables.mapValues { $0.count } }
    }

    static func read(url: URL) throws -> File {
        var data = try Data(contentsOf: url)
        if Gzip.isGzip(data) { data = try Gzip.decompress(data) }
        guard let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              o["format"] as? String == "beautystore-backup",
              let t = o["tables"] as? [String: Any]
        else { throw ApiError(message: "File không phải bản sao lưu BeautyStore") }
        if let v = (o["version"] as? NSNumber)?.intValue, v > 1 {
            throw ApiError(message: "File được tạo từ phiên bản mới hơn. Hãy cập nhật ứng dụng.")
        }
        var tables: [String: [Any]] = [:]
        for (k, v) in t { if let rows = v as? [Any] { tables[k] = rows } }
        guard tables["products"] != nil, tables["orders"] != nil else { throw ApiError(message: "File sao lưu bị thiếu dữ liệu") }
        return File(name: url.lastPathComponent,
                    createdAt: (o["created_at"] as? NSNumber)?.intValue,
                    createdBy: o["created_by"] as? String ?? "",
                    source: o["source"] as? String ?? "",
                    tables: tables)
    }

    /// Số dòng hiện có trên máy chủ (để so sánh trước khi khôi phục)
    static func currentCounts() async -> [String: Int] {
        var out: [String: Int] = [:]
        for t in restoreTables {
            let order = t == "store_settings" ? "key" : "id"
            // Đếm nhẹ: chỉ đọc cột khóa
            var n = 0, from = 0
            while true {
                guard let d = try? await Api.shared.get("/rest/v1/\(t)?select=\(order)&order=\(order).asc&offset=\(from)&limit=\(page)"),
                      let rows = try? JSONSerialization.jsonObject(with: d) as? [Any] else { break }
                n += rows.count
                if rows.count < page { break }
                from += page
            }
            out[t] = n
        }
        return out
    }

    // MARK: Khôi phục

    /// Thay toàn bộ dữ liệu trên máy chủ bằng dữ liệu trong file. Trả về số dòng từng bảng sau khi nạp.
    static func restore(_ file: File, progress: @escaping (String, Double) -> Void) async throws -> [String: Int] {
        _ = try await Api.shared.rpc("restore_begin", ["p_confirm": confirmWord])
        let total = max(1, restoreTables.reduce(0) { $0 + (file.tables[$1]?.count ?? 0) })
        var done = 0
        for t in restoreTables {
            let rows = file.tables[t] ?? []
            // Danh mục nạp một lần để gắn đúng nhóm cha
            let size = t == "categories" ? max(rows.count, 1) : chunk
            var i = 0
            while i < rows.count {
                let part = Array(rows[i..<min(i + size, rows.count)])
                _ = try await Api.shared.rpc("restore_rows", ["p_table": t, "p_rows": part])
                done += part.count
                i += size
                progress("Đang nạp \(label(t)): \(Fmt.num(min(i, rows.count))) / \(Fmt.num(rows.count))", Double(done) / Double(total))
            }
        }
        var info: [String: Any] = ["file": file.name, "created_by": file.createdBy, "source": file.source]
        if let c = file.createdAt { info["created_at"] = c }
        let data = try await Api.shared.rpc("restore_finish", ["p_info": info])
        let o = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
        return o.compactMapValues { ($0 as? NSNumber)?.intValue }
    }
}

/// Nén / giải nén gzip (định dạng chuẩn RFC 1952, đọc được bằng Android, trình duyệt, 7-Zip...).
/// Phần nén dùng thư viện có sẵn của iOS (NSData.compressed, thuật toán zlib = DEFLATE thô).
enum Gzip {
    static func isGzip(_ d: Data) -> Bool { d.count > 18 && d[d.startIndex] == 0x1f && d[d.startIndex + 1] == 0x8b }

    static func compress(_ data: Data) throws -> Data {
        let deflated = try (data as NSData).compressed(using: .zlib) as Data
        var out = Data([0x1f, 0x8b, 0x08, 0x00, 0, 0, 0, 0, 0x00, 0x03])
        out.append(deflated)
        appendLE(&out, crc32(data))
        appendLE(&out, UInt32(truncatingIfNeeded: data.count))
        return out
    }

    static func decompress(_ d: Data) throws -> Data {
        let b = [UInt8](d)
        guard b.count > 18, b[0] == 0x1f, b[1] == 0x8b, b[2] == 8 else { throw ApiError(message: "File nén không hợp lệ") }
        let flags = b[3]
        var p = 10
        if flags & 0x04 != 0 { p += 2 + Int(b[p]) + Int(b[p + 1]) << 8 }          // FEXTRA
        if flags & 0x08 != 0 { while p < b.count && b[p] != 0 { p += 1 }; p += 1 } // FNAME
        if flags & 0x10 != 0 { while p < b.count && b[p] != 0 { p += 1 }; p += 1 } // FCOMMENT
        if flags & 0x02 != 0 { p += 2 }                                            // FHCRC
        guard p < b.count - 8 else { throw ApiError(message: "File nén không hợp lệ") }
        let body = Data(b[p..<(b.count - 8)])
        let out = try (body as NSData).decompressed(using: .zlib) as Data
        let expected = UInt32(b[b.count - 8]) | UInt32(b[b.count - 7]) << 8 | UInt32(b[b.count - 6]) << 16 | UInt32(b[b.count - 5]) << 24
        if crc32(out) != expected { throw ApiError(message: "File sao lưu bị hỏng (sai mã kiểm tra)") }
        return out
    }

    private static func appendLE(_ d: inout Data, _ v: UInt32) {
        d.append(contentsOf: [UInt8(v & 0xff), UInt8((v >> 8) & 0xff), UInt8((v >> 16) & 0xff), UInt8((v >> 24) & 0xff)])
    }

    private static let table: [UInt32] = (0..<256).map { i -> UInt32 in
        var c = UInt32(i)
        for _ in 0..<8 { c = (c & 1) != 0 ? 0xEDB88320 ^ (c >> 1) : c >> 1 }
        return c
    }

    static func crc32(_ data: Data) -> UInt32 {
        var c: UInt32 = 0xffffffff
        let t = table
        data.withUnsafeBytes { (buf: UnsafeRawBufferPointer) in
            for byte in buf { c = t[Int((c ^ UInt32(byte)) & 0xff)] ^ (c >> 8) }
        }
        return c ^ 0xffffffff
    }
}
