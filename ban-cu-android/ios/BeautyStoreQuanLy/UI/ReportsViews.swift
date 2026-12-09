import SwiftUI
import Charts

/// Báo cáo kinh doanh
@MainActor
struct ReportsView: View {
    @EnvironmentObject var state: AppState
    @State private var range: DateRange = .month
    @State private var tab = "day"
    @State private var summary: ReportSummary?
    @State private var daily: [DailyRow] = []
    @State private var payments: [PaymentRow] = []
    @State private var products: [ProductProfit] = []
    @State private var suppliers: [SupplierProfit] = []
    @State private var inventory: Int?

    private func load() async {
        let (a, b) = range.bounds
        async let s = Repo.summary(from: a, to: b); async let d = Repo.reportDaily(from: a, to: b); async let p = Repo.reportPayment(from: a, to: b)
        async let pr = Repo.reportProducts(from: a, to: b); async let sp = Repo.reportSuppliers(from: a, to: b)
        summary = try? await s; daily = (try? await d) ?? []; payments = (try? await p) ?? []
        products = ((try? await pr) ?? []).sorted { ($0.revenue?.value ?? 0) > ($1.revenue?.value ?? 0) }
        suppliers = ((try? await sp) ?? []).sorted { ($0.revenue?.value ?? 0) > ($1.revenue?.value ?? 0) }
        if state.can("cost") && inventory == nil { inventory = try? await Repo.inventoryValue() }
    }

    var body: some View {
        List {
            Section { RangeChips(range: $range, options: [.today, .week, .month, .lastMonth, .year]) }
            Section {
                let rev = summary?.revenue?.value ?? 0, cost = summary?.cost?.value ?? 0, n = summary?.orderCount?.value ?? 0
                KV(k: "Doanh thu", v: Fmt.vnd(rev), color: Theme.accent)
                KV(k: "Số hóa đơn", v: Fmt.num(n))
                KV(k: "Trung bình / đơn", v: Fmt.vnd(n > 0 ? rev / n : 0))
                if state.can("cost") {
                    KV(k: "Giá vốn", v: Fmt.vnd(cost)); KV(k: "Lãi gộp", v: Fmt.vnd(rev - cost), color: Theme.success)
                    if rev > 0 { KV(k: "Biên lãi", v: String(format: "%.1f%%", Double(rev - cost) * 100 / Double(rev))) }
                    if let inv = inventory { KV(k: "Giá trị tồn kho (giá vốn)", v: Fmt.vnd(inv)) }
                }
            }
            Section {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack { ForEach([("day", "Theo ngày"), ("pay", "Thanh toán"), ("product", "Sản phẩm"), ("supplier", "Nhà cung cấp")], id: \.0) { k, l in Chip(title: l, on: tab == k) { tab = k } } }
                }
                switch tab {
                case "pay":
                    ForEach(payments, id: \.self) { p in KV(k: "\(p.method ?? "") (\(p.cnt?.value ?? 0) đơn)", v: Fmt.vnd(p.amount?.value)) }
                case "product":
                    ForEach(products.prefix(100), id: \.self) { p in
                        let rev = (p.revenue?.value ?? 0) - (p.discount?.value ?? 0)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(p.productName ?? "").font(.subheadline).lineLimit(1)
                            HStack { Text("SL \(p.qty?.value ?? 0)").font(.caption).foregroundStyle(Theme.muted); Spacer(); Text(Fmt.vnd(rev)).font(.caption.bold())
                                if state.can("cost") { Text("lãi \(Fmt.vnd(rev - (p.cost?.value ?? 0)))").font(.caption).foregroundStyle(Theme.success) } }
                        }
                    }
                case "supplier":
                    ForEach(suppliers, id: \.self) { s in
                        let rev = (s.revenue?.value ?? 0) - (s.discount?.value ?? 0)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(s.supplierName?.isEmpty == false ? s.supplierName! : "(Không rõ nhà cung cấp)").font(.subheadline)
                            HStack { Text("\(s.productCount?.value ?? 0) sp • SL \(s.qty?.value ?? 0)").font(.caption).foregroundStyle(Theme.muted); Spacer()
                                Text(Fmt.vnd(rev)).font(.caption.bold())
                                if state.can("cost") { Text("lãi \(Fmt.vnd(rev - (s.cost?.value ?? 0)))").font(.caption).foregroundStyle(Theme.success) } }
                        }
                    }
                default:
                    if !daily.isEmpty {
                        Chart(daily, id: \.day) { r in
                            BarMark(x: .value("Ngày", String(r.day.suffix(5))), y: .value("Doanh thu", r.revenue?.value ?? 0)).foregroundStyle(Theme.accent)
                        }
                        .frame(height: 200)
                    }
                    ForEach(daily.reversed(), id: \.self) { r in
                        HStack { Text(r.day).font(.caption); Spacer(); Text(Fmt.vnd(r.revenue?.value)).font(.caption.bold())
                            if state.can("cost") { Text("lãi \(Fmt.vnd(r.profit?.value))").font(.caption).foregroundStyle(Theme.success) } }
                    }
                }
            }
        }
        .navigationTitle("Báo cáo")
        .task(id: range) { await load() }
        .refreshable { await load() }
    }
}

/// Sổ doanh thu thuế mẫu S2a-HKD (Thông tư 152/2025/TT-BTC): xem trước + xuất Excel
@MainActor
struct TaxBookView: View {
    @EnvironmentObject var state: AppState
    @State private var year = Calendar.current.component(.year, from: Date())
    @State private var type = "year"
    @State private var quarter = (Calendar.current.component(.month, from: Date()) - 1) / 3 + 1
    @State private var month = Calendar.current.component(.month, from: Date())
    @State private var untilToday = false
    @State private var methods: [String] = []
    @State private var days: [(Date, Int)] = []
    @State private var prior = 0
    @State private var loading = false
    @State private var sharing: URL?

    private struct Period { let start: Date; let end: Date; let label: String; let suffix: String }
    private var period: Period {
        let cal = Calendar.current
        func d(_ y: Int, _ m: Int, _ day: Int) -> Date { cal.date(from: DateComponents(year: y, month: m, day: day))! }
        switch type {
        case "quarter": let roman = ["I", "II", "III", "IV"][quarter - 1]
            return Period(start: d(year, (quarter - 1) * 3 + 1, 1), end: cal.date(byAdding: .day, value: -1, to: d(year, quarter * 3 + 1, 1))!, label: "Quý \(roman) năm \(year)", suffix: "Q\(quarter)_\(year)")
        case "month": return Period(start: d(year, month, 1), end: cal.date(byAdding: .day, value: -1, to: d(year, month + 1, 1))!, label: "Tháng \(month) năm \(year)", suffix: String(format: "T%02d_%d", month, year))
        default: return Period(start: d(year, 1, 1), end: d(year, 12, 31), label: "Năm \(year)", suffix: "\(year)")
        }
    }
    private func tax(_ total: Int, _ pct: Double) -> Int { Int((Double(total) * pct / 100).rounded()) }
    private func pitYear(_ rev: Int) -> Int { tax(max(0, rev - state.settings.threshold), state.settings.pit) }
    private var total: Int { days.reduce(0) { $0 + $1.1 } }

    private func load() async {
        loading = true
        let cal = Calendar.current, p = period
        var end = p.end
        let today = cal.startOfDay(for: Date())
        if untilToday && today < end && today >= p.start { end = today }
        let from = Int(p.start.timeIntervalSince1970 * 1000), to = Int(cal.date(byAdding: .day, value: 1, to: end)!.timeIntervalSince1970 * 1000) - 1
        let rows = methods.isEmpty ? [] : ((try? await Repo.taxDays(from: from, to: to, methods: methods)) ?? [])
        let byDay = Dictionary(rows.map { ($0.day, $0.revenue?.value ?? 0) }, uniquingKeysWith: +)
        let f = DateFormatter(); f.dateFormat = "yyyy-MM-dd"
        var list: [(Date, Int)] = []; var d = p.start
        while d <= end { list.append((d, byDay[f.string(from: d)] ?? 0)); d = cal.date(byAdding: .day, value: 1, to: d)! }
        days = list
        let y0 = Int(cal.date(from: DateComponents(year: year, month: 1, day: 1))!.timeIntervalSince1970 * 1000)
        prior = 0
        if from > y0 && !methods.isEmpty { prior = ((try? await Repo.taxDays(from: y0, to: from - 1, methods: methods)) ?? []).reduce(0) { $0 + ($1.revenue?.value ?? 0) } }
        loading = false
    }

    var body: some View {
        let s = state.settings
        let vat = tax(total, s.vat), pit = pitYear(prior + total) - pitYear(prior)
        List {
            if s.storeName.isEmpty { Text("Chưa có thông tin hộ kinh doanh: nhập ở Thêm > Cài đặt cửa hàng.").foregroundStyle(Theme.warning) }
            Section {
                Stepper("Năm \(String(year))", value: $year, in: 2020...Calendar.current.component(.year, from: Date()))
                Picker("Kỳ", selection: $type) { Text("Cả năm").tag("year"); Text("Theo quý").tag("quarter"); Text("Theo tháng").tag("month") }.pickerStyle(.segmented)
                if type == "quarter" { Picker("Quý", selection: $quarter) { ForEach(1...4, id: \.self) { Text("Quý \(["I", "II", "III", "IV"][$0 - 1])").tag($0) } }.pickerStyle(.segmented) }
                if type == "month" { Picker("Tháng", selection: $month) { ForEach(1...12, id: \.self) { Text("Tháng \($0)").tag($0) } } }
                Toggle("Chỉ liệt kê đến hôm nay (kỳ chưa kết thúc)", isOn: $untilToday)
                Text("Số tiền mỗi ngày gồm hóa đơn thanh toán bằng:").font(.caption).foregroundStyle(Theme.muted)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack { ForEach(PAYMENT_METHODS, id: \.self) { m in Chip(title: m, on: methods.contains(m)) { if methods.contains(m) { methods.removeAll { $0 == m } } else { methods.append(m) } } } }
                }
                Text("Thuế GTGT \(String(format: "%g", s.vat))% • Thuế TNCN \(String(format: "%g", s.pit))% phần doanh thu cả năm vượt \(Fmt.vnd(s.threshold))").font(.caption).foregroundStyle(Theme.muted)
            }
            Section("Xem trước: \(period.label)") {
                if loading { ProgressView() }
                KV(k: "Số ngày trong sổ / có doanh thu", v: "\(days.count) / \(days.filter { $0.1 > 0 }.count)")
                KV(k: "Tổng doanh thu", v: Fmt.vnd(total), color: Theme.accent)
                KV(k: "Thuế GTGT", v: Fmt.vnd(vat)); KV(k: "Thuế TNCN", v: Fmt.vnd(pit))
                if type != "year" { KV(k: "Doanh thu từ đầu năm đến trước kỳ", v: Fmt.vnd(prior)); KV(k: "Lũy kế đến hết kỳ", v: Fmt.vnd(prior + total)) }
                PrimaryButton(title: "Xuất file Excel (S2a-HKD)", enabled: !days.isEmpty && !loading) { export(vat: vat, pit: pit) }
                    .listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
            }
            Section("Ngày có doanh thu") {
                ForEach(days.filter { $0.1 > 0 }, id: \.0) { d in KV(k: Fmt.date(Int(d.0.timeIntervalSince1970 * 1000)), v: Fmt.vnd(d.1)) }
            }
        }
        .navigationTitle("Sổ thuế S2a")
        .onAppear { if methods.isEmpty { methods = s.taxMethods } }
        .task(id: "\(year)-\(type)-\(quarter)-\(month)-\(untilToday)-\(methods.joined(separator: "|"))") { await load() }
        .sheet(isPresented: Binding(get: { sharing != nil }, set: { if !$0 { sharing = nil } })) { if let u = sharing { ActivityView(items: [u]) } }
    }

    private func export(vat: Int, pit: Int) {
        let s = state.settings, p = period
        let x = XlsxSheet("S2a-HKD")
        func dots(_ label: String, _ v: String, _ d: String) -> String { v.trimmingCharacters(in: .whitespaces).isEmpty ? label + d : "\(label) \(v.trimmingCharacters(in: .whitespaces))" }
        func lh(_ t: String, _ minH: Double) -> Double { max(minH, 16.5 * Double((t.count + 31) / 32)) }
        for (c, w) in [(1, 2.66), (2, 15.11), (3, 16.66), (4, 32.55), (5, 25.22)] { x.width(c, w) }
        let h1 = dots("HỘ, CÁ NHÂN KINH DOANH:", s.storeName, "......"), h2 = dots("Địa chỉ:", s.address, "............................................."), h3 = dots("Mã số thuế:", s.taxCode, "........................................")
        x.text(1, 1, h1, .bold); x.merge(1, 1, 1, 3); x.text(1, 4, "Mẫu số S2a-HKD", .formCode); x.merge(1, 4, 1, 5)
        x.text(2, 1, h2, .bold); x.merge(2, 1, 2, 3)
        x.text(2, 4, "(Kèm theo Thông tư số 152/2025/TT-BTC ngày 31 tháng 12 năm 2025 của Bộ trưởng Bộ Tài chính)", .formNote); x.merge(2, 4, 2, 5)
        x.text(3, 1, h3, .bold); x.merge(3, 1, 3, 3); x.merge(3, 4, 3, 5)
        x.height(1, lh(h1, 33)); x.height(2, lh(h2, 33)); x.height(3, lh(h3, 21))
        x.text(6, 2, "SỔ CHI TIẾT DOANH THU BÁN HÀNG HÓA, DỊCH VỤ", .title); x.merge(6, 2, 6, 4)
        x.text(7, 2, dots("Địa điểm kinh doanh:", s.location, "..............................."), .center); x.merge(7, 2, 7, 4)
        x.text(8, 2, "Kỳ kê khai: " + p.label, .center); x.merge(8, 2, 8, 4)
        x.text(10, 2, "Chứng từ", .th); x.blank(10, 3, .th); x.merge(10, 2, 10, 3)
        x.text(10, 4, "Diễn giải", .th); x.blank(11, 4, .th); x.merge(10, 4, 11, 4)
        x.text(10, 5, "Số tiền", .th); x.blank(11, 5, .th); x.merge(10, 5, 11, 5)
        x.text(11, 2, "Số hiệu", .th); x.text(11, 3, "Ngày, tháng", .th)
        x.text(12, 2, "A", .thIdx); x.text(12, 3, "B", .thIdx); x.text(12, 4, "C", .thIdx); x.number(12, 5, 1, .thIdx)
        x.height(10, 18); x.height(11, 18)
        var r = 13
        for (i, d) in days.enumerated() {
            x.text(r, 2, String(format: "%03d/%d", i + 1, year), .tdCenter); x.date(r, 3, d.0, .tdDate)
            x.text(r, 4, d.1 > 0 ? "Doanh thu bán hàng" : "Không có doanh thu", .tdText); x.number(r, 5, Double(d.1), .tdMoney); r += 1
        }
        func summ(_ row: Int, _ label: String, _ ls: XlsxSheet.Style, _ v: Int, _ ms: XlsxSheet.Style) { x.blank(row, 2, .tdBlank); x.blank(row, 3, .tdBlank); x.text(row, 4, label, ls); x.number(row, 5, Double(v), ms) }
        summ(r, "Tổng cộng", .sumLabel, total, .tdMoney); summ(r + 1, "Thuế GTGT", .sumLabel, vat, .tdMoney); summ(r + 2, "Thuế TNCN", .sumLabel, pit, .tdMoney)
        summ(r + 3, "Tổng số thuế GTGT phải nộp", .sumLabelBold, vat, .sumMoneyBold); summ(r + 4, "Tổng số thuế TNCN phải nộp", .sumLabelBold, pit, .sumMoneyBold)
        var note = "Ghi chú: Thuế GTGT = \(String(format: "%g", s.vat).replacingOccurrences(of: ".", with: ","))% × Tổng cộng. Thuế TNCN = (Tổng doanh thu cả năm − \(Fmt.num(s.threshold))) × \(String(format: "%g", s.pit).replacingOccurrences(of: ".", with: ","))%, bằng 0 nếu doanh thu cả năm không vượt \(Fmt.num(s.threshold)) đồng."
        if type != "year" { note += " Doanh thu từ 01/01/\(year) đến trước kỳ: \(Fmt.num(prior)) đồng; lũy kế đến hết kỳ: \(Fmt.num(prior + total)) đồng." }
        x.text(r + 5, 2, note, .note); x.merge(r + 5, 2, r + 5, 5); x.height(r + 5, type == "year" ? 27 : 40)
        let sr = r + 7, now = Calendar.current.dateComponents([.day, .month, .year], from: Date())
        x.text(sr, 4, "Ngày \(now.day!) tháng \(now.month!) năm \(now.year!)", .signItalic); x.merge(sr, 4, sr, 5)
        x.text(sr + 1, 4, "NGƯỜI ĐẠI DIỆN HỘ KINH DOANH/", .signBold); x.merge(sr + 1, 4, sr + 1, 5)
        x.text(sr + 2, 4, "CÁ NHÂN KINH DOANH", .signBold); x.merge(sr + 2, 4, sr + 2, 5)
        x.text(sr + 3, 4, "(Ký, họ tên và đóng dấu (nếu có))", .signItalic); x.merge(sr + 3, 4, sr + 3, 5)
        if !s.representative.trimmingCharacters(in: .whitespaces).isEmpty { x.text(sr + 8, 4, s.representative, .signBold); x.merge(sr + 8, 4, sr + 8, 5) }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("So_doanh_thu_S2a-HKD_\(p.suffix).xlsx")
        do { try x.build().write(to: url); sharing = url } catch { state.show("Không tạo được file: \(error.localizedDescription)") }
    }
}
