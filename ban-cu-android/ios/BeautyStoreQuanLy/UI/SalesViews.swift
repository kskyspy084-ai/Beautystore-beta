import SwiftUI

/// Danh sách đơn hàng
@MainActor
struct OrdersView: View {
    @EnvironmentObject var state: AppState
    @State private var range: DateRange = .today
    @State private var search = ""
    @State private var items: [Order] = []
    @State private var summary: OrderListSummary?
    @State private var loaded = false

    private func load() async {
        let (a, b) = range.bounds
        async let o = Repo.orders(from: a, to: b, search: search); async let s = Repo.orderSummary(from: a, to: b, search: search)
        items = (try? await o) ?? []; summary = try? await s; loaded = true
    }

    var body: some View {
        List {
            Section {
                RangeChips(range: $range, options: [.today, .week, .month, .lastMonth, .year])
                if let s = summary {
                    HStack {
                        Text("\(s.completedCount?.value ?? 0) đơn thành công").font(.subheadline.bold())
                        Spacer()
                        Text(Fmt.vnd(s.completedTotal?.value)).font(.headline).foregroundStyle(Theme.accent)
                    }
                    let cancelled = (s.totalCount?.value ?? 0) - (s.completedCount?.value ?? 0)
                    if cancelled > 0 { Text("\(cancelled) đơn đã hủy").font(.caption).foregroundStyle(Theme.muted) }
                }
            }
            if loaded && items.isEmpty { Text("Không có đơn nào").foregroundStyle(Theme.muted) }
            ForEach(items) { o in
                NavigationLink(value: Route.orderDetail(o.id)) {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(o.code ?? "").font(.subheadline.bold())
                            Text("\(o.customerName ?? "Khách lẻ") • \(Fmt.dateTime(o.createdAt))").font(.caption).foregroundStyle(Theme.muted)
                        }
                        Spacer()
                        VStack(alignment: .trailing, spacing: 2) {
                            Text(Fmt.vnd(o.total)).font(.subheadline.bold()).foregroundStyle(o.cancelled ? Theme.muted : Theme.accent).strikethrough(o.cancelled)
                            Text(o.cancelled ? "Đã hủy" : (o.paymentMethod ?? "")).font(.caption2).foregroundStyle(o.cancelled ? Theme.danger : Theme.muted)
                        }
                    }
                }
            }
        }
        .navigationTitle("Đơn hàng")
        .searchable(text: $search, prompt: "Mã đơn, tên khách, SĐT")
        .onSubmit(of: .search) { Task { await load() } }
        .onValueChange(of: search) { v in if v.isEmpty { Task { await load() } } }
        .task(id: range) { await load() }
        .refreshable { await load() }
    }
}

/// Chi tiết hóa đơn: bill, lô đã xuất, giá vốn & lãi (theo quyền), hủy đơn (theo quyền)
@MainActor
struct OrderDetailView: View {
    @EnvironmentObject var state: AppState
    let orderId: Int
    @State private var data: (Order, [OrderItem])?
    @State private var cancelling = false
    @State private var showBill = false

    private func load() async { data = try? await Repo.order(orderId) }

    var body: some View {
        List {
            if let d = data {
                let o = d.0, items = d.1
                Section {
                    KV(k: "Mã hóa đơn", v: o.code ?? ""); KV(k: "Thời gian", v: Fmt.dateTime(o.createdAt))
                    KV(k: "Khách hàng", v: (o.customerName ?? "Khách lẻ") + ((o.customerPhone ?? "").isEmpty ? "" : " • \(o.customerPhone!)"))
                    KV(k: "Thu ngân", v: o.userName ?? ""); KV(k: "Thanh toán", v: o.paymentMethod ?? "")
                    if o.cancelled { StatusTag(text: "Đã hủy" + ((o.note ?? "").isEmpty ? "" : ": \(o.note!)"), fg: Theme.danger, bg: Theme.accentSoft) }
                }
                Section("Hàng (\(items.count) dòng)") {
                    ForEach(items) { i in
                        VStack(alignment: .leading, spacing: 2) {
                            HStack { Text(i.productName ?? "").font(.subheadline); Spacer(); Text(Fmt.vnd(i.unitPrice * i.quantity)).font(.subheadline) }
                            Text("\(i.quantity) × \(Fmt.vnd(i.unitPrice))" + ((i.lotNumber ?? "").isEmpty ? "" : " • lô \(i.lotNumber!)") + (i.expiryDate.map { " • HSD \(Fmt.date($0))" } ?? ""))
                                .font(.caption).foregroundStyle(Theme.muted)
                            if state.can("cost"), let c = i.unitCost { Text("Giá vốn \(Fmt.vnd(c)) • lãi \(Fmt.vnd((i.unitPrice - c) * i.quantity))").font(.caption2).foregroundStyle(Theme.success) }
                        }
                    }
                }
                Section {
                    KV(k: "Tạm tính", v: Fmt.vnd(o.subtotal))
                    if (o.discount ?? 0) > 0 { KV(k: "Giảm giá", v: "-" + Fmt.vnd(o.discount)) }
                    if (o.pointsUsed ?? 0) > 0 { KV(k: "Dùng \(o.pointsUsed!) điểm", v: "-" + Fmt.vnd(o.pointMoney)) }
                    KV(k: "Tổng cộng", v: Fmt.vnd(o.total), color: Theme.accent)
                    if (o.pointsEarned ?? 0) > 0 { KV(k: "Điểm tích lũy", v: "+\(o.pointsEarned!)", color: Theme.success) }
                    if state.can("cost") { KV(k: "Lãi gộp", v: Fmt.vnd((o.total ?? 0) - (o.totalCost ?? 0)), color: Theme.success) }
                }
                Section {
                    Button { state.push(.bill(o.id)) } label: { Label("Xem / gửi / in hóa đơn", systemImage: "doc.text") }
                    if state.can("orders_cancel") && !o.cancelled { Button("Hủy hóa đơn", role: .destructive) { cancelling = true } }
                }
            } else { ProgressView() }
        }
        .navigationTitle(data?.0.code ?? "Hóa đơn").navigationBarTitleDisplayMode(.inline)
        .task { await load() }
        .sheet(isPresented: $cancelling) {
            PromptSheet(title: "Hủy hóa đơn", placeholder: "Lý do hủy", message: "Hàng được trả về kho (đúng lô), điểm khách được thu hồi / hoàn lại.", confirm: "Hủy hóa đơn") { reason in
                Task { do { try await Repo.cancelOrder(orderId, reason: reason); state.show("Đã hủy hóa đơn"); await load() } catch { state.show(error.localizedDescription) } }
            }
        }
    }
}

/// Khách hàng: danh sách, sinh nhật tháng này, tài khoản app khách
@MainActor
struct CustomersView: View {
    @EnvironmentObject var state: AppState
    @State private var search = ""
    @State private var bdayOnly = false
    @State private var items: [Customer] = []
    @State private var creating = false
    private let month = Calendar.current.component(.month, from: Date())

    private func load() async { items = (try? await Repo.customers(search: search, birthdayMonth: bdayOnly ? month : nil)) ?? [] }

    var body: some View {
        List {
            Section {
                HStack {
                    Chip(title: "🎂 Sinh nhật tháng \(month)", on: bdayOnly) { bdayOnly.toggle() }
                    if state.can("customers_app") { Chip(title: "📱 Tài khoản app", on: false) { state.push(.appAccounts) } }
                }
            }
            ForEach(items) { c in
                NavigationLink(value: Route.customerDetail(c.id)) {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(c.name ?? "").font(.subheadline.bold()) + (Birthday.isToday(c.birthday) ? Text(" 🎂").font(.subheadline) : Text(""))
                            Text([c.phone, Birthday.format(c.birthday).isEmpty ? nil : "SN \(Birthday.format(c.birthday))"].compactMap { $0 }.joined(separator: " • "))
                                .font(.caption).foregroundStyle(Theme.muted)
                        }
                        Spacer()
                        Text("\(Fmt.num(c.points)) điểm").font(.caption).foregroundStyle(Theme.goldInk)
                    }
                }
            }
        }
        .navigationTitle("Khách hàng")
        .searchable(text: $search, prompt: "Tên hoặc số điện thoại")
        .onSubmit(of: .search) { Task { await load() } }
        .toolbar { ToolbarItem(placement: .navigationBarTrailing) { Button { creating = true } label: { Image(systemName: "person.badge.plus") } } }
        .task(id: "\(bdayOnly)") { await load() }
        .onValueChange(of: search) { v in Task { try? await Task.sleep(nanoseconds: 350_000_000); if search == v { await load() } } }
        .refreshable { await load() }
        .sheet(isPresented: $creating) { CustomerFormSheet(customer: nil) { Task { await load() } } }
    }
}

@MainActor
struct CustomerFormSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let customer: Customer?
    let onSaved: () -> Void
    @State private var name = ""
    @State private var phone = ""
    @State private var address = ""
    @State private var birthday = ""
    @State private var gender = ""
    var body: some View {
        NavigationStack {
            Form {
                TextField("Họ tên *", text: $name).textInputAutocapitalization(.words)
                TextField("Số điện thoại *", text: $phone).keyboardType(.phonePad)
                TextField("Địa chỉ", text: $address)
                TextField("Ngày sinh (14/03/1995 hoặc 14/03)", text: Birthday.binding($birthday)).keyboardType(.numberPad)
                if Birthday.parse(birthday) == nil { Text("Ngày sinh không hợp lệ").font(.caption).foregroundStyle(Theme.danger) }
                Picker("Giới tính", selection: $gender) { Text("Không rõ").tag(""); ForEach(GENDERS, id: \.code) { Text($0.label).tag($0.code) } }.pickerStyle(.segmented)
            }
            .navigationTitle(customer == nil ? "Thêm khách" : "Sửa khách").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Lưu") { save() } }
            }
            .onAppear {
                if let c = customer { name = c.name ?? ""; phone = c.phone ?? ""; address = c.address ?? ""; birthday = Birthday.format(c.birthday); gender = c.gender ?? "" }
            }
        }
    }
    private func save() {
        let ph = Config.normalizePhone(phone)
        guard !name.trimmingCharacters(in: .whitespaces).isEmpty else { state.show("Vui lòng nhập họ tên"); return }
        guard (10...11).contains(ph.count) else { state.show("Số điện thoại không hợp lệ"); return }
        guard let b = Birthday.parse(birthday) else { state.show("Ngày sinh không hợp lệ"); return }
        let row: [String: Any] = ["name": name.trimmingCharacters(in: .whitespaces), "phone": ph, "address": address, "birthday": b, "gender": gender]
        Task {
            do { if let c = customer { try await Repo.update("customers", id: c.id, row) } else { let _: Customer = try await Repo.insert("customers", row) }
                 state.show("Đã lưu"); onSaved(); dismiss() } catch { state.show(error.localizedDescription) }
        }
    }
}

/// Chi tiết khách: hạng, điểm, lịch sử điểm, đơn đã mua, sửa, đổi quà, điều chỉnh điểm
@MainActor
struct CustomerDetailView: View {
    @EnvironmentObject var state: AppState
    let customerId: Int
    @State private var c: Customer?
    @State private var standing: Standing?
    @State private var orders: [Order] = []
    @State private var points: [PointTx] = []
    @State private var editing = false
    @State private var redeeming = false
    @State private var adjusting = false

    private func load() async {
        c = try? await Repo.customerById(customerId)
        async let s = Repo.standing(customerId); async let o = Repo.customerOrders(customerId); async let p = Repo.customerPoints(customerId)
        standing = try? await s; orders = (try? await o) ?? []; points = (try? await p) ?? []
    }

    var body: some View {
        List {
            if let c {
                Section {
                    Text(c.name ?? "").font(.headline)
                    if Birthday.isToday(c.birthday) { Text("🎂 Hôm nay là sinh nhật khách!").font(.subheadline.bold()).foregroundStyle(Theme.danger) }
                    KV(k: "Số điện thoại", v: c.phone ?? "")
                    if let a = c.address, !a.isEmpty { KV(k: "Địa chỉ", v: a) }
                    if !Birthday.format(c.birthday).isEmpty { KV(k: "Sinh nhật", v: Birthday.format(c.birthday)) }
                    if !genderLabel(c.gender).isEmpty { KV(k: "Giới tính", v: genderLabel(c.gender)) }
                    KV(k: "Điểm hiện có", v: Fmt.num(c.points), color: Theme.goldInk)
                    if let s = standing {
                        KV(k: "Hạng", v: (s.tier?.name ?? "-") + (s.tier?.multiplier.map { " (x" + String(format: "%g", $0).replacingOccurrences(of: ".", with: ",") + ")" } ?? ""))
                        KV(k: "Chi tiêu xét hạng", v: Fmt.vnd(s.spend))
                        if let n = s.next, (s.toNext ?? 0) > 0 { Text("Còn \(Fmt.vnd(s.toNext)) để lên \(n.name ?? "")").font(.caption).foregroundStyle(Theme.accent) }
                    }
                }
                Section {
                    Button { editing = true } label: { Label("Sửa thông tin", systemImage: "pencil") }
                    Button { redeeming = true } label: { Label("Đổi quà tại quầy", systemImage: "gift") }
                    if state.can("loyalty") { Button { adjusting = true } label: { Label("Điều chỉnh điểm", systemImage: "plusminus") } }
                }
                Section("Lịch sử điểm") {
                    if points.isEmpty { Text("Chưa có giao dịch điểm").foregroundStyle(Theme.muted) }
                    ForEach(points) { t in PointTxRow(t: t, showCustomer: false) }
                }
                Section("Đơn đã mua (\(orders.count))") {
                    ForEach(orders) { o in
                        NavigationLink(value: Route.orderDetail(o.id)) {
                            HStack { Text(o.code ?? "").font(.subheadline); Spacer()
                                Text(Fmt.vnd(o.total)).font(.subheadline).foregroundStyle(o.cancelled ? Theme.muted : Theme.accent).strikethrough(o.cancelled) }
                        }
                    }
                }
            } else { ProgressView() }
        }
        .navigationTitle("Khách hàng").navigationBarTitleDisplayMode(.inline)
        .task { await load() }
        .refreshable { await load() }
        .sheet(isPresented: $editing) { CustomerFormSheet(customer: c) { Task { await load() } } }
        .sheet(isPresented: $redeeming) { if let c { RedeemSheet(customer: c) { Task { await load() } } } }
        .sheet(isPresented: $adjusting) { if let c { AdjustPointsSheet(customer: c) { Task { await load() } } } }
    }
}

@MainActor
struct PointTxRow: View {
    let t: PointTx
    let showCustomer: Bool
    var body: some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text((showCustomer ? "\(t.customerName ?? "") • " : "") + t.label).font(.subheadline)
                if let n = t.note, !n.isEmpty { Text(n).font(.caption).foregroundStyle(Theme.muted) }
                Text(Fmt.dateTime(t.createdAt) + ((t.userName ?? "").isEmpty ? "" : " • \(t.userName!)")).font(.caption2).foregroundStyle(Theme.muted)
            }
            Spacer()
            VStack(alignment: .trailing) {
                Text(((t.points ?? 0) >= 0 ? "+" : "") + "\(t.points ?? 0)").font(.headline).foregroundStyle((t.points ?? 0) >= 0 ? Theme.success : Theme.danger)
                Text("Còn \(t.balanceAfter ?? 0)").font(.caption2).foregroundStyle(Theme.muted)
            }
        }
    }
}

/// Đổi quà tại quầy (giao ngay)
@MainActor
struct RedeemSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let customer: Customer
    let onDone: () -> Void
    @State private var gifts: [Gift] = []
    @State private var giftId: Int?
    @State private var qty = 1
    @State private var note = ""
    private var gift: Gift? { gifts.first { $0.id == giftId } }
    var body: some View {
        NavigationStack {
            Form {
                Section { Text("\(customer.name ?? "") • \(Fmt.num(customer.points)) điểm") }
                Section("Chọn quà") {
                    ForEach(gifts) { g in
                        let ok = (customer.points ?? 0) >= g.cost && ((g.unlimited ?? false) || (g.stock ?? 0) > 0)
                        Button { if ok { giftId = g.id; qty = 1 } } label: {
                            HStack {
                                Image(systemName: giftId == g.id ? "largecircle.fill.circle" : "circle").foregroundStyle(Theme.accent)
                                VStack(alignment: .leading) { Text(g.name ?? "").foregroundStyle(Theme.ink)
                                    Text("\(Fmt.num(g.cost)) điểm" + ((g.unlimited ?? false) ? "" : " • còn \(g.stock ?? 0)")).font(.caption).foregroundStyle(Theme.muted) }
                            }
                        }.opacity(ok ? 1 : 0.4)
                    }
                }
                if let g = gift {
                    Section {
                        Stepper("Số lượng: \(qty)", value: $qty, in: 1...max(1, (customer.points ?? 0) / max(1, g.cost)))
                        TextField("Ghi chú", text: $note)
                        KV(k: "Điểm cần trừ", v: Fmt.num(g.cost * qty), color: Theme.danger)
                    }
                }
            }
            .navigationTitle("Đổi quà").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Xác nhận") {
                        guard let g = gift else { return }
                        Task { do { try await Repo.redeemAtCounter(customerId: customer.id, giftId: g.id, qty: qty, note: note); state.show("Đã đổi quà"); onDone(); dismiss() }
                               catch { state.show(error.localizedDescription) } }
                    }.disabled(gift == nil)
                }
            }
            .task { gifts = (try? await Repo.gifts(activeOnly: true)) ?? [] }
        }
    }
}

@MainActor
struct AdjustPointsSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let customer: Customer
    let onDone: () -> Void
    @State private var add = true
    @State private var amount = 0
    @State private var reason = ""
    var body: some View {
        NavigationStack {
            Form {
                Text("\(customer.name ?? "") hiện có \(Fmt.num(customer.points)) điểm")
                Picker("", selection: $add) { Text("Cộng điểm").tag(true); Text("Trừ điểm").tag(false) }.pickerStyle(.segmented)
                IntField(title: "Số điểm", value: $amount)
                TextField("Lý do (bắt buộc)", text: $reason)
                if amount > 0 { KV(k: "Sau điều chỉnh", v: Fmt.num((customer.points ?? 0) + (add ? amount : -amount))) }
            }
            .navigationTitle("Điều chỉnh điểm").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Lưu") {
                        guard amount > 0 else { state.show("Nhập số điểm"); return }
                        guard !reason.trimmingCharacters(in: .whitespaces).isEmpty else { state.show("Vui lòng nhập lý do"); return }
                        Task { do { try await Repo.adjustPoints(customerId: customer.id, delta: add ? amount : -amount, reason: reason); state.show("Đã điều chỉnh điểm"); onDone(); dismiss() }
                               catch { state.show(error.localizedDescription) } }
                    }
                }
            }
        }
    }
}

/// Tài khoản app khách (quyền customers_app)
@MainActor
struct AppAccountsView: View {
    @EnvironmentObject var state: AppState
    @State private var status = "all"
    @State private var search = ""
    @State private var items: [AppAccount] = []
    @State private var open: AppAccount?
    private func load() async { items = (try? await Repo.appAccounts(status: status, search: search)) ?? [] }
    var body: some View {
        List {
            Section {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack { ForEach([("all", "Tất cả"), ("pending", "Chờ xác minh"), ("linked", "Đã liên kết"), ("locked", "Đã khóa")], id: \.0) { k, l in Chip(title: l, on: status == k) { status = k } } }
                }
            }
            ForEach(items) { a in
                Button { open = a } label: {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(a.phone ?? "").font(.subheadline.bold()).foregroundStyle(Theme.ink) + ((a.locked ?? false) ? Text(" • Đã khóa").foregroundStyle(Theme.danger) : Text(""))
                            Text(a.fullName ?? "").font(.caption).foregroundStyle(Theme.muted)
                        }
                        Spacer()
                        if a.customerId != nil { Text(a.customerName ?? "").font(.caption).foregroundStyle(Theme.success) }
                        else { StatusTag(text: "Chờ xác minh", fg: Theme.warning, bg: Theme.warningBg) }
                    }
                }
            }
        }
        .navigationTitle("Tài khoản app khách")
        .searchable(text: $search, prompt: "SĐT hoặc tên")
        .onSubmit(of: .search) { Task { await load() } }
        .task(id: status) { await load() }
        .refreshable { await load() }
        .sheet(item: $open) { a in AppAccountSheet(account: a) { Task { await load() } } }
    }
}

@MainActor
struct AppAccountSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let account: AppAccount
    let onChanged: () -> Void
    @State private var linking = false
    @State private var resetting = false
    @State private var term = ""
    @State private var found: [Customer] = []

    private func act(_ ok: String, _ f: @escaping () async throws -> Void) {
        Task { do { try await f(); state.show(ok); onChanged(); dismiss() } catch { state.show(error.localizedDescription) } }
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    KV(k: "SĐT", v: account.phone ?? ""); KV(k: "Tên khách tự khai", v: account.fullName ?? "-")
                    KV(k: "Đăng ký", v: Fmt.dateTime(account.createdAt)); KV(k: "Đăng nhập gần nhất", v: account.lastSignIn.map { Fmt.dateTime($0) } ?? "-")
                    if account.customerId != nil { KV(k: "Hồ sơ khách", v: "\(account.customerName ?? "") • \(Fmt.num(account.points)) điểm", color: Theme.success) }
                }
                if linking {
                    Section("Liên kết với hồ sơ khách") {
                        Text("Được liên kết khi SĐT trùng, hoặc hồ sơ đang dùng số tạm (0000… / 005…) - số tạm được thay bằng số thật.").font(.caption).foregroundStyle(Theme.muted)
                        TextField("Tìm tên hoặc SĐT", text: $term)
                        ForEach(found) { c in
                            Button("\(c.name ?? "") • \(c.phone ?? "") • \(Fmt.num(c.points)) điểm") {
                                act("Đã liên kết") { try await Repo.rpcVoid("staff_link_account", ["p_auth_id": account.authId, "p_customer_id": c.id]) }
                            }
                        }
                    }
                } else {
                    Section {
                        if account.customerId != nil {
                            Button("Hủy liên kết", role: .destructive) { act("Đã hủy liên kết") { try await Repo.rpcVoid("staff_unlink_account", ["p_auth_id": account.authId]) } }
                        } else { Button("Liên kết với hồ sơ khách") { linking = true; term = account.fullName ?? "" } }
                        Button("Đặt lại mật khẩu") { resetting = true }
                        Button((account.locked ?? false) ? "Mở khóa" : "Khóa đăng nhập") {
                            act((account.locked ?? false) ? "Đã mở khóa" : "Đã khóa") { try await Repo.rpcVoid("staff_lock_account", ["p_auth_id": account.authId, "p_locked": !(account.locked ?? false)]) }
                        }
                        if state.isAdmin {
                            Button("Xóa tài khoản app", role: .destructive) { act("Đã xóa tài khoản app") { try await Repo.rpcVoid("admin_delete_customer_account", ["p_auth_id": account.authId]) } }
                        }
                    }
                }
            }
            .navigationTitle("Tài khoản \(account.phone ?? "")").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Đóng") { dismiss() } } }
            .task(id: term) {
                let t = term.trimmingCharacters(in: .whitespaces)
                guard linking, t.count >= 2 else { found = []; return }
                try? await Task.sleep(nanoseconds: 300_000_000)
                found = (try? await Repo.searchCustomers(t)) ?? []
            }
            .sheet(isPresented: $resetting) {
                PromptSheet(title: "Đặt lại mật khẩu", placeholder: "Mật khẩu mới (ít nhất 6 ký tự)", message: "Báo mật khẩu mới cho khách để đăng nhập lại.", confirm: "Đặt lại") { pw in
                    guard pw.count >= 6 else { state.show("Mật khẩu cần ít nhất 6 ký tự"); return }
                    act("Đã đặt lại mật khẩu") { try await Repo.rpcVoid("staff_reset_customer_password", ["p_auth_id": account.authId, "p_password": pw]) }
                }
            }
        }
    }
}
