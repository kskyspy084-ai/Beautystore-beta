import SwiftUI
import WebKit

// MARK: - Khuyến mại & thanh lý

/// Bản nháp ưu đãi (tạo mới / sửa)
struct DealDraft: Identifiable {
    let id = UUID()
    var dealId: Int?
    var productId: Int = 0
    var kind = "SALE"
    var dealPrice = 0
    var title = ""
    var note = ""
    var startDay = Fmt.dayStart()
    var endDay = Fmt.dayStart() + 13 * Fmt.dayMs
    var active = true
    var limited = false
    var limit = 20
    var soldQty = 0
    var reservedQty = 0

    init() {}
    init(deal d: Deal) {
        dealId = d.id; productId = d.productId; kind = d.kind ?? "SALE"; dealPrice = d.dealPrice ?? 0; title = d.title ?? ""; note = d.note ?? ""
        startDay = Fmt.dayStart(Date(timeIntervalSince1970: Double(d.startAt ?? Fmt.nowMs) / 1000))
        endDay = Fmt.dayStart(Date(timeIntervalSince1970: Double(d.endAt ?? Fmt.nowMs) / 1000))
        active = d.active ?? true; limited = d.quantityLimit != nil; limit = d.quantityLimit ?? 20; soldQty = d.soldQty ?? 0; reservedQty = d.reservedQty ?? 0
    }
    /// Khuyến mại (giảm 10%, 14 ngày) / thanh lý (giảm 30%, tiêu đề cận date, tới trước HSD gần nhất, tối đa 30 ngày)
    static func quick(_ p: Product, kind: String, lots: [BatchFull]) -> DealDraft {
        var d = DealDraft(); d.productId = p.id; d.kind = kind
        if kind == "SALE" { d.dealPrice = p.price * 9 / 10 / 1000 * 1000; return d }
        d.dealPrice = p.price * 7 / 10 / 1000 * 1000
        let d0 = Fmt.dayStart()
        if let near = lots.filter({ $0.quantity > 0 && ($0.expiryDate ?? 0) >= d0 }).compactMap(\.expiryDate).min() {
            let c = Calendar.current.dateComponents([.month, .year], from: Date(timeIntervalSince1970: Double(near) / 1000))
            d.title = String(format: "Cận date %02d/%d", c.month ?? 1, c.year ?? 2026)
            d.endDay = max(d0, min(Fmt.dayStart(Date(timeIntervalSince1970: Double(near) / 1000)) - Fmt.dayMs, d0 + 29 * Fmt.dayMs))
        } else { d.endDay = d0 + 29 * Fmt.dayMs }
        return d
    }
}

@MainActor
struct DealsView: View {
    @EnvironmentObject var state: AppState
    @State private var deals: [Deal] = []
    @State private var products: [Int: Product] = [:]
    @State private var status = "running"
    @State private var editing: DealDraft?
    @State private var extending: Deal?

    private func load() async {
        deals = (try? await Repo.allDeals()) ?? []
        if products.isEmpty { products = Dictionary(uniqueKeysWithValues: ((try? await Repo.allProducts()) ?? []).map { ($0.id, $0) }) }
    }
    private var shown: [Deal] {
        let now = Fmt.nowMs
        return deals.filter { d in
            switch status {
            case "running": return (d.active ?? false) && now >= (d.startAt ?? 0) && now <= (d.endAt ?? 0)
            case "upcoming": return (d.active ?? false) && now < (d.startAt ?? 0)
            case "ended": return !(d.active ?? false) || now > (d.endAt ?? 0)
            default: return true
            }
        }
    }

    var body: some View {
        List {
            ForEach(deals.filter { ($0.active ?? false) && $0.soldOutAt != nil }) { d in
                VStack(alignment: .leading, spacing: 6) {
                    Text("Đã bán hết suất: \(products[d.productId]?.displayName ?? "#\(d.productId)")").font(.subheadline.bold()).foregroundStyle(Theme.danger)
                    Text("Đã bán \(d.soldQty ?? 0)/\(d.quantityLimit ?? 0) suất giá \(Fmt.vnd(d.dealPrice)). Đang bán giá thường.").font(.caption)
                    HStack {
                        Button("Thêm suất") { extending = d }.buttonStyle(.borderedProminent)
                        Button("Dừng chương trình") { Task { try? await Repo.update("product_deals", id: d.id, ["active": false]); await load() } }.buttonStyle(.bordered)
                    }
                }
            }
            Section {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack { ForEach([("running", "Đang chạy"), ("upcoming", "Sắp diễn ra"), ("ended", "Đã kết thúc / tắt"), ("all", "Tất cả")], id: \.0) { k, l in Chip(title: l, on: status == k) { status = k } } }
                }
            }
            ForEach(shown) { d in
                let p = products[d.productId]
                Button { editing = DealDraft(deal: d) } label: {
                    VStack(alignment: .leading, spacing: 3) {
                        HStack { StatusTag(text: dealKindLabel(d.kind), fg: .white, bg: Theme.danger); Text(p?.displayName ?? "#\(d.productId)").font(.subheadline.bold()).foregroundStyle(Theme.ink).lineLimit(1) }
                        HStack {
                            Text(Fmt.vnd(d.dealPrice)).bold().foregroundStyle(Theme.danger)
                            if let p { Text(Fmt.vnd(p.price)).font(.caption).strikethrough().foregroundStyle(Theme.muted)
                                Text("-\(Int((Double(p.price - (d.dealPrice ?? 0)) * 100 / Double(max(1, p.price))).rounded()))%").font(.caption.bold()).foregroundStyle(Theme.danger) }
                        }
                        Text("\(Fmt.date(d.startAt)) → \(Fmt.date(d.endAt))" + (d.quantityLimit.map { " • còn \(d.remaining ?? 0)/\($0) (bán \(d.soldQty ?? 0), giữ \(d.reservedQty ?? 0))" } ?? " • không giới hạn suất"))
                            .font(.caption).foregroundStyle(Theme.muted)
                        if let t = d.title, !t.isEmpty { Text(t).font(.caption).foregroundStyle(Theme.danger) }
                    }
                }
                .swipeActions { Button("Xóa", role: .destructive) { Task { try? await Repo.delete("product_deals", id: d.id); await load() } } }
            }
        }
        .navigationTitle("Khuyến mại & thanh lý")
        .toolbar { ToolbarItem(placement: .navigationBarTrailing) { Button { editing = DealDraft() } label: { Image(systemName: "plus") } } }
        .task { await load() }
        .refreshable { await load() }
        .sheet(item: $editing) { d in DealFormSheet(draft: d, products: Array(products.values).sorted { ($0.name ?? "") < ($1.name ?? "") }, lockProduct: false) { Task { await load() } } }
        .sheet(item: $extending) { d in
            PromptSheet(title: "Thêm suất ưu đãi", placeholder: "Thêm bao nhiêu suất", message: "Ưu đãi tiếp tục với giá \(Fmt.vnd(d.dealPrice)).", keyboard: .numberPad, confirm: "Tiếp tục ưu đãi") { v in
                guard let more = Int(v.filter(\.isNumber)), more > 0 else { return }
                let base = max(d.quantityLimit ?? 0, (d.soldQty ?? 0) + (d.reservedQty ?? 0))
                Task { try? await Repo.update("product_deals", id: d.id, ["quantity_limit": base + more]); state.show("Đã thêm suất"); await load() }
            }
        }
    }
}

@MainActor
struct DealFormSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    @State var draft: DealDraft
    let products: [Product]
    let lockProduct: Bool
    let onSaved: () -> Void
    @State private var byPercent = false
    @State private var percent = 10
    @State private var picking = false
    @State private var picked: Product?

    private var product: Product? { picked ?? products.first { $0.id == draft.productId } }
    private var price: Int { guard let p = product else { return 0 }; return byPercent ? p.price * (100 - min(99, percent)) / 100 / 100 * 100 : draft.dealPrice }

    var body: some View {
        NavigationStack {
            Form {
                Section("Sản phẩm") {
                    if let p = product {
                        HStack { Text(p.displayName); Spacer(); Text(Fmt.vnd(p.price)).foregroundStyle(Theme.muted) }
                        if draft.dealId == nil && !lockProduct { Button("Đổi sản phẩm") { picking = true } }
                    } else { Button("Chọn sản phẩm") { picking = true } }
                }
                Section("Ưu đãi") {
                    Picker("Loại", selection: $draft.kind) { Text("Khuyến mại").tag("SALE"); Text("Giảm giá").tag("DISCOUNT"); Text("Thanh lý").tag("CLEARANCE") }.pickerStyle(.segmented)
                    Picker("", selection: $byPercent) { Text("Nhập giá").tag(false); Text("Nhập % giảm").tag(true) }.pickerStyle(.segmented)
                    if byPercent { Stepper("Giảm \(percent)%", value: $percent, in: 1...99) } else { MoneyField(title: "Giá ưu đãi", value: $draft.dealPrice) }
                    if let p = product, price > 0 { KV(k: "Giá bán cho khách", v: "\(Fmt.vnd(price)) (-\(Int((Double(p.price - price) * 100 / Double(max(1, p.price))).rounded()))%)", color: Theme.danger) }
                    TextField("Tiêu đề hiển thị cho khách (VD: Cận date 03/2027)", text: $draft.title)
                    Toggle("Giới hạn số suất", isOn: $draft.limited)
                    if draft.limited {
                        Stepper("Số suất: \(draft.limit)", value: $draft.limit, in: 1...100_000)
                        if draft.dealId != nil { Text("Đã bán \(draft.soldQty), đang giữ \(draft.reservedQty)").font(.caption).foregroundStyle(Theme.muted) }
                    }
                }
                Section("Thời gian") {
                    DatePicker("Từ ngày", selection: dayBinding($draft.startDay), displayedComponents: .date)
                    DatePicker("Đến hết ngày", selection: dayBinding($draft.endDay), displayedComponents: .date)
                    Toggle("Đang bật", isOn: $draft.active)
                    TextField("Ghi chú", text: $draft.note)
                }
            }
            .environment(\.locale, Locale(identifier: "vi_VN"))
            .navigationTitle(draft.dealId == nil ? "Thêm ưu đãi" : "Sửa ưu đãi").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Lưu") { save() } }
            }
            .sheet(isPresented: $picking) { ProductPickerSheet(title: "Chọn sản phẩm") { p in picked = p; draft.productId = p.id; draft.dealPrice = p.price * 9 / 10 / 1000 * 1000 } }
        }
    }

    private func dayBinding(_ b: Binding<Int>) -> Binding<Date> {
        Binding(get: { Date(timeIntervalSince1970: Double(b.wrappedValue) / 1000) }, set: { b.wrappedValue = Fmt.dayStart($0) })
    }

    private func save() {
        guard let p = product else { state.show("Vui lòng chọn sản phẩm"); return }
        guard price > 0, price < p.price else { state.show("Giá ưu đãi phải lớn hơn 0 và thấp hơn giá bán (\(Fmt.vnd(p.price)))"); return }
        guard draft.endDay >= draft.startDay else { state.show("Ngày kết thúc phải sau ngày bắt đầu"); return }
        // Số đã bán / đang giữ do máy chủ quản lý: không gửi
        var row: [String: Any] = ["product_id": p.id, "kind": draft.kind, "deal_price": price, "title": draft.title.trimmingCharacters(in: .whitespaces),
                                  "note": draft.note, "start_at": draft.startDay, "end_at": draft.endDay + Fmt.dayMs - 1, "active": draft.active]
        row["quantity_limit"] = draft.limited ? draft.limit as Any : NSNull()
        Task {
            do { if let id = draft.dealId { try await Repo.update("product_deals", id: id, row) } else { let _: Deal = try await Repo.insert("product_deals", row) }
                 state.show("Đã lưu ưu đãi"); onSaved(); dismiss() } catch { state.show(error.localizedDescription) }
        }
    }
}

// MARK: - Bài đăng & banner

@MainActor
struct PostsView: View {
    @EnvironmentObject var state: AppState
    @State private var posts: [Post] = []
    @State private var editing: Post?
    @State private var creating = false
    private func load() async { posts = (try? await Repo.posts()) ?? [] }
    var body: some View {
        List {
            Text("Banner hiện ở trang chủ app khách; tin hiện ở mục \"Tin từ shop\".").font(.caption).foregroundStyle(Theme.muted)
            ForEach(posts) { p in
                let now = Fmt.nowMs
                let showing = (p.published ?? false) && (p.startAt == nil || p.startAt! <= now) && (p.endAt == nil || p.endAt! >= now)
                Button { editing = p } label: {
                    VStack(alignment: .leading, spacing: 3) {
                        HStack {
                            StatusTag(text: p.kind == "BANNER" ? "Banner" : "Tin")
                            StatusTag(text: showing ? "Đang hiển thị" : "Không hiển thị", fg: showing ? Theme.success : Theme.muted, bg: showing ? Theme.successBg : Theme.line)
                            if let ids = p.customerIds, !ids.isEmpty { StatusTag(text: "Gửi riêng \(ids.count) khách", fg: Theme.warning, bg: Theme.warningBg) }
                        }
                        Text(p.title ?? "").font(.subheadline.bold()).foregroundStyle(Theme.ink)
                        Text(p.body ?? "").font(.caption).foregroundStyle(Theme.muted).lineLimit(2)
                    }
                }
                .swipeActions { Button("Xóa", role: .destructive) { Task { try? await Repo.delete("posts", id: p.id); await load() } } }
            }
        }
        .navigationTitle("Bài đăng & banner")
        .toolbar { ToolbarItem(placement: .navigationBarTrailing) { Button { creating = true } label: { Image(systemName: "plus") } } }
        .task { await load() }
        .refreshable { await load() }
        .sheet(item: $editing) { p in PostFormSheet(post: p) { Task { await load() } } }
        .sheet(isPresented: $creating) { PostFormSheet(post: nil) { Task { await load() } } }
    }
}

@MainActor
struct PostFormSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let post: Post?
    let onSaved: () -> Void
    @State private var kind = "NEWS"
    @State private var title = ""
    @State private var bodyText = ""
    @State private var published = true
    @State private var limited = false
    @State private var startDay = Fmt.dayStart()
    @State private var endDay = Fmt.dayStart() + 7 * Fmt.dayMs
    @State private var selectedOnly = false
    @State private var picked: [Customer] = []
    @State private var term = ""
    @State private var found: [Customer] = []

    var body: some View {
        NavigationStack {
            Form {
                Picker("Loại", selection: $kind) { Text("Banner trang chủ").tag("BANNER"); Text("Tin từ shop").tag("NEWS") }.pickerStyle(.segmented)
                TextField("Tiêu đề", text: $title)
                TextField("Nội dung", text: $bodyText, axis: .vertical).lineLimit(3...8)
                Toggle("Hiển thị trên app khách", isOn: $published)
                Toggle("Chỉ hiện trong khoảng thời gian", isOn: $limited)
                if limited {
                    DatePicker("Từ ngày", selection: day($startDay), displayedComponents: .date)
                    DatePicker("Đến hết ngày", selection: day($endDay), displayedComponents: .date)
                }
                Section("Ai thấy bài này") {
                    Picker("", selection: $selectedOnly) { Text("Tất cả khách").tag(false); Text("Khách được chọn").tag(true) }.pickerStyle(.segmented)
                    if selectedOnly {
                        Text("Chỉ khách đã xác minh tài khoản app mới thấy bài riêng.").font(.caption).foregroundStyle(Theme.muted)
                        Button("🎂 Thêm khách sinh nhật tháng \(Calendar.current.component(.month, from: Date()))") {
                            Task {
                                let rows = (try? await Repo.customers(search: "", birthdayMonth: Calendar.current.component(.month, from: Date()))) ?? []
                                let add = rows.filter { r in !picked.contains { $0.id == r.id } }
                                picked += add; state.show(rows.isEmpty ? "Chưa có khách nào sinh nhật tháng này" : "Đã thêm \(add.count) khách")
                            }
                        }
                        TextField("Tìm khách (tên hoặc SĐT)", text: $term)
                        ForEach(found.filter { f in !picked.contains { $0.id == f.id } }) { c in
                            Button("+ \(c.name ?? "") • \(c.phone ?? "")") { picked.append(c); term = "" }
                        }
                        Text(picked.isEmpty ? "Chưa chọn khách nào" : "Đã chọn \(picked.count) khách").font(.caption.bold()).foregroundStyle(picked.isEmpty ? Theme.danger : Theme.ink)
                        ForEach(picked) { c in
                            HStack { Text("\(c.name ?? "") • \(c.phone ?? "")").font(.caption); Spacer()
                                Button { picked.removeAll { $0.id == c.id } } label: { Image(systemName: "xmark.circle") }.buttonStyle(.borderless) }
                        }
                    }
                }
            }
            .environment(\.locale, Locale(identifier: "vi_VN"))
            .navigationTitle(post == nil ? "Bài mới" : "Sửa bài đăng").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Lưu") { save() } }
            }
            .task(id: term) {
                let t = term.trimmingCharacters(in: .whitespaces); guard t.count >= 2 else { found = []; return }
                try? await Task.sleep(nanoseconds: 300_000_000); found = (try? await Repo.searchCustomers(t)) ?? []
            }
            .task {
                guard let p = post else { return }
                kind = p.kind ?? "NEWS"; title = p.title ?? ""; bodyText = p.body ?? ""; published = p.published ?? true
                limited = p.startAt != nil || p.endAt != nil
                if let s = p.startAt { startDay = Fmt.dayStart(Date(timeIntervalSince1970: Double(s) / 1000)) }
                if let e = p.endAt { endDay = Fmt.dayStart(Date(timeIntervalSince1970: Double(e) / 1000)) }
                let ids = p.customerIds ?? []
                selectedOnly = !ids.isEmpty
                if !ids.isEmpty {
                    let data = try? await Api.shared.get("/rest/v1/customers?select=*&id=in.(\(ids.map(String.init).joined(separator: ",")))")
                    picked = data.flatMap { try? Repo.list($0) } ?? []
                }
            }
        }
    }
    private func day(_ b: Binding<Int>) -> Binding<Date> { Binding(get: { Date(timeIntervalSince1970: Double(b.wrappedValue) / 1000) }, set: { b.wrappedValue = Fmt.dayStart($0) }) }
    private func save() {
        guard !title.trimmingCharacters(in: .whitespaces).isEmpty else { state.show("Vui lòng nhập tiêu đề"); return }
        if selectedOnly && picked.isEmpty { state.show("Hãy chọn ít nhất một khách hoặc chọn Tất cả khách"); return }
        if limited && endDay < startDay { state.show("Ngày kết thúc phải sau ngày bắt đầu"); return }
        var row: [String: Any] = ["kind": kind, "title": title.trimmingCharacters(in: .whitespaces), "body": bodyText, "published": published,
                                  "customer_ids": selectedOnly ? picked.map(\.id) : [Int]()]
        row["start_at"] = limited ? startDay as Any : NSNull(); row["end_at"] = limited ? (endDay + Fmt.dayMs - 1) as Any : NSNull()
        Task {
            do { if let p = post { try await Repo.update("posts", id: p.id, row) } else { let _: Post = try await Repo.insert("posts", row) }
                 state.show("Đã lưu bài đăng"); onSaved(); dismiss() } catch { state.show(error.localizedDescription) }
        }
    }
}

// MARK: - Đơn giữ hàng

@MainActor
struct ReservationsView: View {
    @EnvironmentObject var state: AppState
    @State private var tab = "open"
    @State private var items: [Reservation] = []
    private let statuses = ["open": ["PENDING", "CONFIRMED"], "done": ["COMPLETED"], "closed": ["CANCELLED", "EXPIRED"]]
    private func load() async { items = (try? await Repo.reservations(statuses: statuses[tab] ?? [])) ?? [] }
    var body: some View {
        List {
            Section { HStack { Chip(title: "Cần xử lý", on: tab == "open") { tab = "open" }; Chip(title: "Đã thanh toán", on: tab == "done") { tab = "done" }; Chip(title: "Hủy / quá hạn", on: tab == "closed") { tab = "closed" } } }
            if items.isEmpty { Text(tab == "open" ? "Không có đơn cần xử lý" : "Chưa có đơn").foregroundStyle(Theme.muted) }
            ForEach(items) { r in
                NavigationLink(value: Route.reservationDetail(r.id)) {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(r.code ?? "").font(.subheadline.bold())
                            Text("\(r.customerName ?? "") • \(r.customerPhone ?? "")").font(.caption)
                            Text("\(r.typeLabel) • \(r.statusLabel)").font(.caption2).foregroundStyle(r.status == "PENDING" ? Theme.warning : Theme.muted)
                        }
                        Spacer()
                        Text(Fmt.vnd(r.total)).font(.subheadline.bold()).foregroundStyle(Theme.accent)
                    }
                }
            }
        }
        .navigationTitle("Đơn giữ hàng")
        .task(id: tab) { await load() }
        .refreshable { await load() }
    }
}

@MainActor
struct ReservationDetailView: View {
    @EnvironmentObject var state: AppState
    let reservationId: Int
    @State private var data: (Reservation, [ReservationItem])?
    @State private var method = "Tiền mặt"
    @State private var paying = false
    @State private var cancelling = false
    private func load() async { data = try? await Repo.reservation(reservationId) }
    var body: some View {
        List {
            if let d = data {
                let r = d.0, items = d.1
                Section {
                    StatusTag(text: r.statusLabel)
                    KV(k: "Mã đơn", v: r.code ?? ""); KV(k: "Khách", v: "\(r.customerName ?? "") • \(r.customerPhone ?? "")")
                    KV(k: "Hình thức", v: r.typeLabel)
                    if r.type == "DELIVERY" { KV(k: "Địa chỉ giao", v: r.address ?? "") }
                    if let n = r.note, !n.isEmpty { KV(k: "Ghi chú", v: n) }
                    KV(k: "Đặt lúc", v: Fmt.dateTime(r.createdAt))
                    if r.isOpen { KV(k: "Giữ hàng đến", v: Fmt.dateTime(r.holdUntil), color: Theme.warning) }
                    if r.customerId == nil { Text("Khách chưa xác minh tài khoản: hóa đơn ghi là khách lẻ (không tích điểm).").font(.caption).foregroundStyle(Theme.warning) }
                    if let c = r.cancelReason, !c.isEmpty { KV(k: "Lý do", v: c) }
                }
                Section("Hàng") {
                    ForEach(items) { i in
                        HStack { VStack(alignment: .leading) { Text("\(i.quantity) × \(i.productName ?? "")").font(.subheadline)
                            if i.dealId != nil { Text("Giá ưu đãi đã chốt").font(.caption2).foregroundStyle(Theme.danger) } }
                            Spacer(); Text(Fmt.vnd(i.unitPrice * i.quantity)) }
                    }
                    KV(k: "Tổng tiền", v: Fmt.vnd(r.total), color: Theme.accent)
                }
                if let oid = r.orderId { Section { NavigationLink("Xem hóa đơn", value: Route.orderDetail(oid)) } }
                if r.isOpen && state.can("reservations") {
                    Section {
                        if r.status == "PENDING" {
                            Button("Nhận đơn") { Task { do { try await Repo.rpcVoid("accept_reservation", ["p_id": r.id]); state.show("Đã nhận đơn"); await load() } catch { state.show(error.localizedDescription) } } }
                        }
                        Picker("Khách thanh toán bằng", selection: $method) { ForEach(PAYMENT_METHODS, id: \.self) { Text($0).tag($0) } }
                        Button(paying ? "Đang thanh toán..." : "Xác nhận thanh toán (tạo hóa đơn, trừ kho, tích điểm)") {
                            paying = true
                            Task {
                                do { let oid = try await Repo.completeReservation(r.id, method: method); state.show("Đã thanh toán"); await load(); if oid > 0 { state.push(.bill(oid)) } }
                                catch { state.show(error.localizedDescription) }
                                paying = false
                            }
                        }.disabled(paying)
                        Button("Hủy đơn", role: .destructive) { cancelling = true }
                    }
                }
            } else { ProgressView() }
        }
        .navigationTitle(data?.0.code ?? "Đơn giữ hàng").navigationBarTitleDisplayMode(.inline)
        .task { await load() }
        .sheet(isPresented: $cancelling) {
            PromptSheet(title: "Hủy đơn giữ hàng", placeholder: "Lý do hủy", confirm: "Hủy đơn") { reason in
                Task { do { try await Repo.rpcVoid("cancel_reservation", ["p_id": reservationId, "p_reason": reason]); state.show("Đã hủy đơn"); await load() } catch { state.show(error.localizedDescription) } }
            }
        }
    }
}

// MARK: - Mã app khách

@MainActor
struct AppCodesView: View {
    @EnvironmentObject var state: AppState
    @State private var code = ""
    @State private var result: (Bool, String, [String])?
    @State private var scanning = false

    private func handle(_ raw: String) {
        let c = raw.trimmingCharacters(in: .whitespacesAndNewlines); guard !c.isEmpty else { return }
        let up = c.uppercased()
        Task {
            do {
                if up.hasPrefix("BSK:") || up.range(of: "^[A-Z2-9]{6}$", options: .regularExpression) != nil {
                    let r = try await Repo.linkCustomerAccount(c)
                    result = (true, "Xác minh tài khoản thành công", ["Khách: \(r.name ?? "")", "SĐT: \(r.phone ?? "")", "Điểm hiện có: \(Fmt.num(r.points))",
                                                                      (r.created ?? false) ? "Khách mới: đã tạo hồ sơ theo số điện thoại." : "Đã gắn với hồ sơ khách sẵn có."])
                } else if up.hasPrefix("QT-") {
                    let r = try await Repo.confirmRedemption(c)
                    result = (true, "Giao quà", ["\(r.quantity ?? 0) × \(r.giftName ?? "")", "Khách: \(r.customerName ?? "") • \(r.customerPhone ?? "")", "Đã ghi nhận khách nhận quà."])
                } else if up.hasPrefix("BSC:") {
                    let phone = Config.normalizePhone(String(c.dropFirst(4)))
                    guard let cu = try await Repo.customer(phone: phone) else { throw ApiError(message: "Không tìm thấy khách có số \(phone)") }
                    result = (true, "Thẻ thành viên", ["Khách: \(cu.name ?? "")", "SĐT: \(cu.phone ?? "")", "Điểm hiện có: \(Fmt.num(cu.points))"])
                    state.push(.customerDetail(cu.id))
                } else if up.hasPrefix("GH-") {
                    guard let id = try await Repo.reservationId(code: up) else { throw ApiError(message: "Không tìm thấy đơn giữ hàng \(up)") }
                    state.push(.reservationDetail(id))
                } else { throw ApiError(message: "Mã không phải của app khách hàng: \(c)") }
            } catch { result = (false, "Không xử lý được mã", [error.localizedDescription]) }
            code = ""
        }
    }

    var body: some View {
        Form {
            Section {
                HStack {
                    TextField("Nhập mã (QT-4821-07, BSK:K7M2QX...)", text: $code).textInputAutocapitalization(.characters).autocorrectionDisabled().onSubmit { handle(code) }
                    Button { scanning = true } label: { Image(systemName: "qrcode.viewfinder") }
                }
                Button("Xử lý mã") { handle(code) }.disabled(code.isEmpty)
            }
            if let r = result {
                Section { Text(r.1).font(.headline).foregroundStyle(r.0 ? Theme.success : Theme.danger); ForEach(r.2, id: \.self) { Text($0) } }
            }
            Section("Các loại mã trên app khách") {
                Text("• Mã xác minh (BSK:): gắn tài khoản app với hồ sơ khách theo số điện thoại (hiệu lực 15 phút).").font(.caption)
                Text("• Phiếu quà (QT-): khách đổi quà trên app, quét để giao quà.").font(.caption)
                Text("• Thẻ thành viên (BSC:): mở hồ sơ khách.").font(.caption)
                Text("• Đơn giữ hàng (GH-): mở đơn để xác nhận thanh toán.").font(.caption)
            }
        }
        .navigationTitle("Mã app khách")
        .sheet(isPresented: $scanning) { ScannerSheet(title: "Quét mã app khách") { handle($0) } }
    }
}


// MARK: - Mini game Tiến lên (nhân viên)

private struct GameLeader: Decodable, Identifiable {
    let name: String; let phone: String?; let staff: Bool?; let points: Int; let wins: Int; let games: Int
    var id: String { name + (phone ?? "") }
}
private struct GameDayStat: Decodable, Identifiable { let day: String; let hands: Int; let players: Int; var id: String { day } }
private struct GameStats: Decodable { let days: [GameDayStat]; let total_hands: Int; let total_players: Int; let playing_now: Int; let open_rooms: Int }

/// Thống kê + bảng xếp hạng (kèm SĐT để trao quà) + mở game chơi cùng khách bằng tài khoản nhân viên
struct GameAdminView: View {
    @State private var period = "week"
    @State private var leaders: [GameLeader]?
    @State private var stats: GameStats?
    @State private var error: String?
    @State private var playing = false
    @State private var season: [String: Any]?
    @State private var standings: [[String: Any]] = []
    @State private var confirmAward = false
    @State private var awarding = false
    @State private var seasonTick = 0
    var body: some View {
        List {
            if let s = season { seasonSection(s) }
            Section {
                Button { playing = true } label: { Label("Mở game (tài khoản nhân viên)", systemImage: "gamecontroller") }
                Text("Khách chơi trong app khách (ô \"Mini game Tiến lên\" ở trang chủ). Chỉ chơi vui, không cược.").font(.caption).foregroundStyle(.secondary)
            }
            if let error { Section { Text(error.contains("game_admin") ? "Máy chủ chưa có chức năng này: chạy file server/tienlen_quanly.sql trên Supabase." : error).foregroundStyle(.red) } }
            if let s = stats {
                let today = s.days.first { $0.day == Self.todayKey }
                Section("Hôm nay") {
                    LabeledContent("Số ván", value: "\(today?.hands ?? 0)")
                    LabeledContent("Người chơi", value: "\(today?.players ?? 0)")
                    LabeledContent("Đang chơi / bàn chờ", value: "\(s.playing_now) / \(s.open_rooms)")
                    LabeledContent("Tổng số ván / người chơi", value: "\(s.total_hands) / \(s.total_players)")
                }
            }
            Section {
                Picker("Kỳ", selection: $period) { Text("Tuần").tag("week"); Text("Tháng").tag("month"); Text("Tất cả").tag("all") }.pickerStyle(.segmented)
                if let ls = leaders {
                    if ls.isEmpty { Text("Chưa có ván nào trong kỳ này.").foregroundStyle(.secondary) }
                    ForEach(Array(ls.enumerated()), id: \.offset) { i, r in
                        HStack {
                            Text(i < 3 ? ["🥇", "🥈", "🥉"][i] : "\(i + 1)").frame(width: 32)
                            VStack(alignment: .leading) {
                                Text(r.name + ((r.staff ?? false) ? " • nhân viên" : "")).bold()
                                Text([r.phone, "\(r.games) ván", "\(r.wins) lần nhất"].compactMap { $0?.isEmpty == false ? $0 : nil }.joined(separator: " • ")).font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer()
                            Text("\(r.points) điểm").bold()
                        }
                    }
                } else { ProgressView() }
            } header: { Text("Bảng xếp hạng") }
            if let s = stats, !s.days.isEmpty {
                Section("14 ngày gần nhất") {
                    ForEach(s.days) { d in LabeledContent(d.day.split(separator: "-").reversed().joined(separator: "/"), value: "\(d.hands) ván • \(d.players) người") }
                }
            }
        }
        .navigationTitle("Mini game Tiến lên")
        .task {
            do { stats = try JSONDecoder().decode(GameStats.self, from: try await Api.shared.rpc("game_admin_stats", ["p_days": 14])) } catch { self.error = error.localizedDescription }
        }
        .task(id: period) {
            leaders = nil
            do { leaders = try JSONDecoder().decode([GameLeader].self, from: try await Api.shared.rpc("game_admin_leaderboard", ["p_period": period])) } catch { self.error = error.localizedDescription; leaders = [] }
        }
        .task(id: seasonTick) { await loadSeason() }
        .confirmationDialog("Tổng kết & trao quà?", isPresented: $confirmAward, titleVisibility: .visible) {
            Button("Trao quà") { Task { await award() } }
        } message: { Text("Người đạt giải nhận phiếu quà trong app khách (Quà của tôi) và thông báo riêng. Sau khi trao không sửa giải được nữa.") }
        .fullScreenCover(isPresented: $playing) { GamePlayView() }
    }

    private func json(_ d: Data) -> Any? { try? JSONSerialization.jsonObject(with: d) }
    private func loadSeason() async {
        guard let list = (try? await Api.shared.rpc("game_season_list")).flatMap(json) as? [[String: Any]], let s = list.first else { return }
        season = s
        if let id = s["id"] as? Int, let rows = (try? await Api.shared.rpc("game_season_standings", ["p_season": id])).flatMap(json) as? [[String: Any]] { standings = rows }
    }
    private func award() async {
        guard let id = season?["id"] as? Int else { return }
        awarding = true; defer { awarding = false }
        do { _ = try await Api.shared.rpc("game_season_award", ["p_season": id]); seasonTick += 1 } catch { self.error = error.localizedDescription }
    }
    private func day(_ v: Any?) -> String {
        guard let ms = v as? Double ?? (v as? Int).map(Double.init) else { return "" }
        let f = DateFormatter(); f.dateFormat = "dd/MM/yyyy"; return f.string(from: Date(timeIntervalSince1970: ms / 1000))
    }
    @ViewBuilder private func seasonSection(_ s: [String: Any]) -> some View {
        let status = s["status"] as? String ?? ""
        Section {
            Text("\(day(s["start_at"])) – \(day(s["end_at"])) • khởi đầu \(s["start_points"] as? Int ?? 0) điểm • tối đa \(s["max_hands"] as? Int ?? 0) ván").font(.caption)
            ForEach(Array(((s["prizes"] as? [[String: Any]]) ?? []).enumerated()), id: \.offset) { _, p in
                Text("🎁 Hạng \(p["from"] as? Int ?? 0)\((p["to"] as? Int ?? 0) != (p["from"] as? Int ?? 0) ? "–\(p["to"] as? Int ?? 0)" : ""): \(p["title"] as? String ?? "")").font(.caption)
            }
            ForEach(Array(standings.prefix(10).enumerated()), id: \.offset) { _, r in
                HStack {
                    Text("\(r["rank"] as? Int ?? 0). \(r["name"] as? String ?? "")\((r["eligible"] as? Bool ?? true) ? "" : " (chưa đủ ván)")")
                    Spacer()
                    Text("\(r["points"] as? Int ?? 0) điểm\((r["prize"] as? String).map { " • " + $0 } ?? "")").bold()
                }.font(.subheadline)
            }
            if status == "active" { Button("Tổng kết & trao quà") { confirmAward = true }.disabled(awarding) }
            ForEach(Array(((s["awards"] as? [[String: Any]]) ?? []).enumerated()), id: \.offset) { _, a in
                let ok = a["ok"] as? Bool ?? false
                Text("\(ok ? "✅" : "⚠️") Hạng \(a["rank"] as? Int ?? 0) • \(a["name"] as? String ?? "") • \(a["prize"] as? String ?? "") • \(ok ? (a["code"] as? String ?? "") : (a["reason"] as? String ?? ""))").font(.caption)
            }
            Text("Tạo / sửa giải trên web quản lý, mục Mini game.").font(.caption2).foregroundStyle(.secondary)
        } header: {
            Text("🏆 \(s["name"] as? String ?? "") • \(status == "awarded" ? "Đã trao giải" : status == "cancelled" ? "Đã hủy" : "Đang diễn ra")")
        }
    }
    private static var todayKey: String { let f = DateFormatter(); f.dateFormat = "yyyy-MM-dd"; return f.string(from: Date()) }
}

/// Mở trang game trong app, tự đăng nhập bằng mã truy cập ngắn hạn của nhân viên
private struct GamePlayView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var url: URL?
    var body: some View {
        NavigationStack {
            Group { if let url { GameWebView(url: url).ignoresSafeArea(edges: .bottom) } else { ProgressView() } }
                .navigationTitle("Mini game Tiến lên").navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Đóng") { dismiss() } } }
        }
        .task {
            let tok = try? await Api.shared.gameToken()
            var s = "https://mploanphuong.netlify.app/game/"
            if let tok, !tok.isEmpty { s += "#app_token=" + tok }
            url = URL(string: s)
        }
    }
}

private struct GameWebView: UIViewRepresentable {
    let url: URL
    func makeUIView(context: Context) -> WKWebView {
        let c = WKWebViewConfiguration()
        c.allowsInlineMediaPlayback = true
        c.mediaTypesRequiringUserActionForPlayback = []
        let w = WKWebView(frame: .zero, configuration: c)
        w.load(URLRequest(url: url))
        return w
    }
    func updateUIView(_ v: WKWebView, context: Context) {}
}
