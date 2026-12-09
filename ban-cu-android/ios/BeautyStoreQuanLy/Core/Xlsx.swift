import Foundation
import Compression

// MARK: - Gói ZIP (file .xlsx là gói zip chứa các tệp XML)

enum Zip {
    static func u16(_ d: Data, _ o: Int) -> Int { Int(d[d.startIndex + o]) | Int(d[d.startIndex + o + 1]) << 8 }
    static func u32(_ d: Data, _ o: Int) -> Int { u16(d, o) | u16(d, o + 2) << 16 }

    /// Đọc mọi tệp trong gói zip (hỗ trợ không nén và nén deflate)
    static func read(_ data: Data) throws -> [String: Data] {
        let d = Data(data)
        var eocd = -1
        var i = d.count - 22
        while i >= max(0, d.count - 65_557) { if u32(d, i) == 0x06054b50 { eocd = i; break }; i -= 1 }
        guard eocd >= 0 else { throw ApiError(message: "File không phải Excel (.xlsx) hợp lệ") }
        let count = u16(d, eocd + 10)
        var p = u32(d, eocd + 16)
        var out: [String: Data] = [:]
        for _ in 0..<count {
            guard u32(d, p) == 0x02014b50 else { break }
            let method = u16(d, p + 10), csize = u32(d, p + 20), usize = u32(d, p + 24)
            let nlen = u16(d, p + 28), elen = u16(d, p + 30), clen = u16(d, p + 32), local = u32(d, p + 42)
            let name = String(data: d.subdata(in: (p + 46)..<(p + 46 + nlen)), encoding: .utf8) ?? ""
            p += 46 + nlen + elen + clen
            let nameLen: Int = u16(d, local + 26)
            let extraLen: Int = u16(d, local + 28)
            let lstart: Int = local + 30 + nameLen + extraLen
            let raw = d.subdata(in: lstart..<(lstart + csize))
            if method == 0 { out[name] = raw }
            else if method == 8 {
                var dst = Data(count: max(usize, 1))
                let n = dst.withUnsafeMutableBytes { (db: UnsafeMutableRawBufferPointer) -> Int in
                    raw.withUnsafeBytes { (sb: UnsafeRawBufferPointer) -> Int in
                        compression_decode_buffer(db.bindMemory(to: UInt8.self).baseAddress!, usize, sb.bindMemory(to: UInt8.self).baseAddress!, csize, nil, COMPRESSION_ZLIB)
                    }
                }
                out[name] = dst.prefix(n)
            }
        }
        return out
    }

    private static let crcTable: [UInt32] = (0..<256).map { n -> UInt32 in
        var c = UInt32(n); for _ in 0..<8 { c = (c & 1) != 0 ? 0xEDB88320 ^ (c >> 1) : c >> 1 }; return c
    }
    static func crc32(_ d: Data) -> UInt32 { var c: UInt32 = 0xFFFFFFFF; for b in d { c = crcTable[Int((c ^ UInt32(b)) & 0xFF)] ^ (c >> 8) }; return c ^ 0xFFFFFFFF }

    /// Tạo gói zip (không nén) từ danh sách tệp
    static func write(_ files: [(String, Data)]) -> Data {
        var out = Data()
        var central = Data()
        func put16(_ d: inout Data, _ v: Int) { var x = UInt16(truncatingIfNeeded: v).littleEndian; withUnsafeBytes(of: &x) { d.append(contentsOf: $0) } }
        func put32(_ d: inout Data, _ v: UInt32) { var x = v.littleEndian; withUnsafeBytes(of: &x) { d.append(contentsOf: $0) } }
        for (name, body) in files {
            let n = Data(name.utf8)
            let crc = crc32(body)
            let size = UInt32(body.count)
            let off = UInt32(out.count)
            // Phần đầu tệp (local header)
            put32(&out, 0x04034b50); put16(&out, 20); put16(&out, 0x0800); put16(&out, 0)
            put16(&out, 0); put16(&out, 0x21)
            put32(&out, crc); put32(&out, size); put32(&out, size)
            put16(&out, n.count); put16(&out, 0)
            out.append(n); out.append(body)
            // Mục lục (central directory)
            put32(&central, 0x02014b50); put16(&central, 20); put16(&central, 20); put16(&central, 0x0800); put16(&central, 0)
            put16(&central, 0); put16(&central, 0x21)
            put32(&central, crc); put32(&central, size); put32(&central, size)
            put16(&central, n.count); put16(&central, 0); put16(&central, 0); put16(&central, 0); put16(&central, 0)
            put32(&central, 0); put32(&central, off)
            central.append(n)
        }
        let cdOff = UInt32(out.count)
        let cdSize = UInt32(central.count)
        out.append(central)
        put32(&out, 0x06054b50); put16(&out, 0); put16(&out, 0); put16(&out, files.count); put16(&out, files.count)
        put32(&out, cdSize); put32(&out, cdOff); put16(&out, 0)
        return out
    }
}

// MARK: - Đọc bảng tính (.xlsx / .csv) -> mảng dòng chữ

enum SheetReader {
    static func read(url: URL) throws -> [[String]] {
        let data = try Data(contentsOf: url)
        if url.pathExtension.lowercased() == "csv" { return csv(String(decoding: data, as: UTF8.self)) }
        let files = try Zip.read(data)
        let shared = files["xl/sharedStrings.xml"].map { SharedStringsParser.parse($0) } ?? []
        guard let sheetName = files.keys.filter({ $0.hasPrefix("xl/worksheets/sheet") && $0.hasSuffix(".xml") }).sorted().first,
              let sheet = files[sheetName] else { throw ApiError(message: "File Excel không có trang tính") }
        return SheetParser.parse(sheet, shared: shared)
    }

    static func csv(_ text: String) -> [[String]] {
        let sep: Character = (text.split(separator: "\n").first ?? "").filter { $0 == ";" }.count > (text.split(separator: "\n").first ?? "").filter { $0 == "," }.count ? ";" : ","
        var rows: [[String]] = [], row: [String] = [], cur = "", quoted = false
        for ch in text {
            if quoted { if ch == "\"" { quoted = false } else { cur.append(ch) }; continue }
            switch ch {
            case "\"": quoted = true
            case sep: row.append(cur); cur = ""
            case "\n": row.append(cur.trimmingCharacters(in: .init(charactersIn: "\r"))); rows.append(row); row = []; cur = ""
            default: cur.append(ch)
            }
        }
        if !cur.isEmpty || !row.isEmpty { row.append(cur); rows.append(row) }
        return rows
    }
}

final class SharedStringsParser: NSObject, XMLParserDelegate {
    private var out: [String] = [], cur = "", inT = false
    static func parse(_ d: Data) -> [String] { let p = SharedStringsParser(); let x = XMLParser(data: d); x.delegate = p; x.parse(); return p.out }
    func parser(_ p: XMLParser, didStartElement e: String, namespaceURI: String?, qualifiedName: String?, attributes: [String: String] = [:]) {
        if e == "si" { cur = "" } else if e == "t" { inT = true }
    }
    func parser(_ p: XMLParser, foundCharacters s: String) { if inT { cur += s } }
    func parser(_ p: XMLParser, didEndElement e: String, namespaceURI: String?, qualifiedName: String?) {
        if e == "t" { inT = false } else if e == "si" { out.append(cur) }
    }
}

final class SheetParser: NSObject, XMLParserDelegate {
    private var rows: [Int: [Int: String]] = [:]
    private var shared: [String] = []
    private var ref = "", type = "", val = "", inV = false
    static func parse(_ d: Data, shared: [String]) -> [[String]] {
        let p = SheetParser(); p.shared = shared
        let x = XMLParser(data: d); x.delegate = p; x.parse()
        guard let maxR = p.rows.keys.max() else { return [] }
        return (1...maxR).map { r in
            let cells = p.rows[r] ?? [:]
            guard let maxC = cells.keys.max() else { return [] }
            return (0...maxC).map { cells[$0] ?? "" }
        }
    }
    private func pos(_ ref: String) -> (Int, Int) {
        var col = 0, rowStr = ""
        for ch in ref { if ch.isLetter, let a = ch.asciiValue { col = col * 26 + Int(a) - 64 } else { rowStr.append(ch) } }
        return (Int(rowStr) ?? 0, col - 1)
    }
    func parser(_ p: XMLParser, didStartElement e: String, namespaceURI: String?, qualifiedName: String?, attributes a: [String: String] = [:]) {
        if e == "c" { ref = a["r"] ?? ""; type = a["t"] ?? ""; val = "" }
        else if e == "v" || e == "t" { inV = true }
    }
    func parser(_ p: XMLParser, foundCharacters s: String) { if inV { val += s } }
    func parser(_ p: XMLParser, didEndElement e: String, namespaceURI: String?, qualifiedName: String?) {
        if e == "v" || e == "t" { inV = false }
        else if e == "c" {
            let (r, c) = pos(ref)
            var v = val
            if type == "s", let i = Int(val), i < shared.count { v = shared[i] }
            if type == "b" { v = val == "1" ? "Có" : "Không" }
            if !v.isEmpty { rows[r, default: [:]][c] = v }
        }
    }
}

// MARK: - Tạo file .xlsx (sổ S2a)

/// Bảng tính đơn giản: chữ / số / ngày, kiểu chữ định sẵn, gộp ô, độ rộng cột, chiều cao dòng
final class XlsxSheet {
    enum Style: Int { case normal = 0, bold, formCode, formNote, title, center, th, thIdx, tdCenter, tdDate, tdText, tdMoney, tdBlank, sumLabel, sumLabelBold, sumMoneyBold, signItalic, signBold, note }
    private var cells: [Int: [Int: String]] = [:]
    private var merges: [String] = [], widths: [Int: Double] = [:], heights: [Int: Double] = [:]
    let name: String
    init(_ name: String) { self.name = name }

    static func col(_ c: Int) -> String { var n = c, s = ""; while n > 0 { let r = (n - 1) % 26; s = String(UnicodeScalar(65 + r)!) + s; n = (n - 1) / 26 }; return s }
    private static func esc(_ s: String) -> String { s.replacingOccurrences(of: "&", with: "&amp;").replacingOccurrences(of: "<", with: "&lt;").replacingOccurrences(of: ">", with: "&gt;") }
    private func put(_ r: Int, _ c: Int, _ xml: String) { cells[r, default: [:]][c] = xml }

    func text(_ r: Int, _ c: Int, _ s: String, _ st: Style) {
        put(r, c, "<c r=\"\(Self.col(c))\(r)\" s=\"\(st.rawValue)\" t=\"inlineStr\"><is><t xml:space=\"preserve\">\(Self.esc(s))</t></is></c>")
    }
    func number(_ r: Int, _ c: Int, _ v: Double, _ st: Style) { put(r, c, "<c r=\"\(Self.col(c))\(r)\" s=\"\(st.rawValue)\"><v>\(v == v.rounded() ? String(Int(v)) : String(v))</v></c>") }
    func date(_ r: Int, _ c: Int, _ d: Date, _ st: Style) {
        let comps = Calendar.current.dateComponents([.year, .month, .day], from: d)
        var utc = Calendar(identifier: .gregorian); utc.timeZone = TimeZone(identifier: "UTC")!
        let day = utc.date(from: comps)!
        number(r, c, (day.timeIntervalSince1970 / 86400) + 25569, st)
    }
    func blank(_ r: Int, _ c: Int, _ st: Style) { put(r, c, "<c r=\"\(Self.col(c))\(r)\" s=\"\(st.rawValue)\"/>") }
    func merge(_ r1: Int, _ c1: Int, _ r2: Int, _ c2: Int) { merges.append("\(Self.col(c1))\(r1):\(Self.col(c2))\(r2)") }
    func width(_ c: Int, _ w: Double) { widths[c] = w }
    func height(_ r: Int, _ h: Double) { heights[r] = h }

    func build() -> Data {
        let cols = widths.keys.sorted().map { "<col min=\"\($0)\" max=\"\($0)\" width=\"\(widths[$0]!)\" customWidth=\"1\"/>" }.joined()
        var rowsXml = ""
        for r in cells.keys.sorted() {
            let row = cells[r] ?? [:]
            var attrs = "r=\"\(r)\""
            if let h = heights[r] { attrs += " ht=\"\(h)\" customHeight=\"1\"" }
            rowsXml += "<row " + attrs + ">"
            for c in row.keys.sorted() { rowsXml += row[c] ?? "" }
            rowsXml += "</row>"
        }
        let mergeXml = merges.isEmpty ? "" : "<mergeCells count=\"\(merges.count)\">" + merges.map { "<mergeCell ref=\"\($0)\"/>" }.joined() + "</mergeCells>"
        var sheet = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetViews><sheetView workbookViewId=\"0\"/></sheetViews><sheetFormatPr defaultRowHeight=\"16.5\"/>"
        if !cols.isEmpty { sheet += "<cols>" + cols + "</cols>" }
        sheet += "<sheetData>" + rowsXml + "</sheetData>"
        sheet += mergeXml
        sheet += "<pageMargins left=\"0.5\" right=\"0.4\" top=\"0.6\" bottom=\"0.6\" header=\"0.3\" footer=\"0.3\"/><pageSetup paperSize=\"9\" orientation=\"portrait\"/></worksheet>"
        let font = { (b: Bool, i: Bool, sz: Int) in "<font>\(b ? "<b/>" : "")\(i ? "<i/>" : "")<sz val=\"\(sz)\"/><name val=\"Times New Roman\"/></font>" }
        // font: 0 thường, 1 đậm, 2 nghiêng, 3 đậm 10, 4 nghiêng 10
        let fonts = [font(false, false, 12), font(true, false, 12), font(false, true, 12), font(true, false, 10), font(false, true, 10)]
        func xf(_ f: Int, _ h: String?, _ border: Bool = false, wrap: Bool = false, num: Int = 0, v: String? = nil, indent: Int = 0) -> String {
            var al = ""
            if h != nil || wrap || v != nil || indent > 0 {
                al = "<alignment"
                if let h { al += " horizontal=\"\(h)\"" }
                al += " vertical=\"\(v ?? "center")\""
                if wrap { al += " wrapText=\"1\"" }
                if indent > 0 { al += " indent=\"\(indent)\"" }
                al += "/>"
            }
            var x = "<xf numFmtId=\"\(num)\" fontId=\"\(f)\" fillId=\"0\" borderId=\"\(border ? 1 : 0)\" xfId=\"0\""
            if num > 0 { x += " applyNumberFormat=\"1\"" }
            x += " applyFont=\"1\" applyBorder=\"1\" applyAlignment=\"1\">"
            return x + al + "</xf>"
        }
        let xfs = [xf(0, nil), xf(1, nil, wrap: true), xf(1, "center", wrap: true), xf(2, "center", wrap: true), xf(1, "center"), xf(0, "center"),
                   xf(3, "center", true, wrap: true), xf(4, "center", true, wrap: true), xf(0, "center", true), xf(0, "center", true, num: 164), xf(0, "left", true, indent: 1),
                   xf(0, "right", true, num: 3), xf(0, nil, true), xf(0, "center", true, wrap: true), xf(1, "center", true, wrap: true), xf(1, "right", true, num: 3),
                   xf(2, "center"), xf(1, "center"), xf(4, "left", wrap: true, v: "top")]
        var styles = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"dd/mm/yyyy\"/></numFmts>"
        styles += "<fonts count=\"\(fonts.count)\">" + fonts.joined() + "</fonts>"
        styles += "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>"
        styles += "<borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border><border><left style=\"thin\"/><right style=\"thin\"/><top style=\"thin\"/><bottom style=\"thin\"/><diagonal/></border></borders>"
        styles += "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
        styles += "<cellXfs count=\"\(xfs.count)\">" + xfs.joined() + "</cellXfs>"
        styles += "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>"
        let ct = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/><Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/><Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/></Types>"
        let rels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>"
        let wb = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"\(Self.esc(name))\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>"
        let wbRels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>"
        return Zip.write([("[Content_Types].xml", Data(ct.utf8)), ("_rels/.rels", Data(rels.utf8)), ("xl/workbook.xml", Data(wb.utf8)),
                          ("xl/_rels/workbook.xml.rels", Data(wbRels.utf8)), ("xl/styles.xml", Data(styles.utf8)), ("xl/worksheets/sheet1.xml", Data(sheet.utf8))])
    }
}
