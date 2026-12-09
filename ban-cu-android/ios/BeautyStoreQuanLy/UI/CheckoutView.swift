import SwiftUI

/// Thanh toán: dòng hàng + lô sẽ xuất, khách hàng, điểm, giảm giá, phương thức, tiền khách đưa
@MainActor
struct CheckoutView: View {
    @EnvironmentObject var state: AppState
    @State private var lots: [Int: [Batch]] = [:]
    @State private var discountText = ""
    @State private var pointsText = ""
    @State private var method = "Tiền mặt"
    @State private var givenText = ""
    @State private var note = ""
    @State private var pickingCustomer = false
    @State private var pickingLot: CartLine?
    @State private var busy = false
    @State private var paidOrderId: Int?
    @State private var savingDraft = false

    private var cfg: LoyaltyConfig { state.settings.loyalty }
    private var subtotal: Int { state.cart.reduce(0) { $0 + $1.price * $1.quantity } }
    private var discount: Int { state.can("discount") ? min(Fmt.parseMoney(discountText), subtotal) : 0 }
    private var pointValue: Int { max(1, cfg.pointValue) }
    private var maxPoints: Int {
        guard let c = state.cartCustomer, cfg.enabled else { return 0 }
        return max(0, min(c.points ?? 0, (subtotal - discount) * cfg.maxRedeemPercent / 100 / pointValue))
    }
    private var points: Int { min(Int(pointsText.filter(\.isNumber)) ?? 0, maxPoints) }
    private var total: Int { max(0, subtotal - discount - points * pointValue) }
    private var given: Int { Fmt.parseMoney(givenText) }
    private var plan: [String: LinePlan] { LotPlanner.plan(state.cart, lots: lots) }
    private var lotProductIds: [Int] { Array(Set(state.cart.filter { $0.product.tracksExpiry }.map(\.product.id))).sorted() }

    var body: some View {
        Form {
            if state.cart.isEmpty {
                Section { Text("Giỏ hàng trống").foregroundStyle(Theme.muted) }
            }
            Section("Sản phẩm (\(state.cart.reduce(0) { $0 + $1.quantity }))") {
                ForEach(state.cart) { line in lineRow(line) }
                    .onDelete { idx in idx.map { state.cart[$0].id }.forEach { state.setQuantity($0, 0) } }
            }
            Section("Khách hàng") {
                if let c = state.cartCustomer {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(c.name ?? "").font(.subheadline.bold())
                            Text("\(c.phone ?? "") • \(Fmt.num(c.points)) điểm").font(.caption).foregroundStyle(Theme.muted)
                            if isBirthdayToday(c.birthday) { Text("🎂 Hôm nay là sinh nhật khách!").font(.caption.bold()).foregroundStyle(Theme.danger) }
                        }
                        Spacer()
                        Button("Đổi") { pickingCustomer = true }
                        Button(role: .destructive) { state.cartCustomer = nil; pointsText = "" } label: { Image(systemName: "xmark.circle.fill") }
                            .buttonStyle(.borderless)
                    }
                } else {
                    Button { pickingCustomer = true } label: { Label("Chọn khách (tích điểm)", systemImage: "person.badge.plus") }
                    Text("Không chọn: bán cho khách lẻ").font(.caption).foregroundStyle(Theme.muted)
                }
                if state.cartCustomer != nil && cfg.enabled {
                    HStack {
                        Text("Dùng điểm")
                        TextField("0", text: $pointsText).keyboardType(.numberPad).multilineTextAlignment(.trailing)
                        Text("/ \(maxPoints)").foregroundStyle(Theme.muted)
                    }
                    if points > 0 { Text("Trừ \(Fmt.vnd(points * pointValue)) (1 điểm = \(Fmt.vnd(pointValue)))").font(.caption).foregroundStyle(Theme.muted) }
                }
            }
            Section("Thanh toán") {
                if state.can("discount") {
                    HStack { Text("Giảm giá"); TextField("0", text: moneyBinding($discountText)).keyboardType(.numberPad).multilineTextAlignment(.trailing); Text("đ") }
                }
                Picker("Hình thức", selection: $method) { ForEach(PAYMENT_METHODS, id: \.self) { Text($0).tag($0) } }
                if method == "Tiền mặt" {
                    HStack { Text("Khách đưa"); TextField("0", text: moneyBinding($givenText)).keyboardType(.numberPad).multilineTextAlignment(.trailing); Text("đ") }
                    if given > 0 {
                        HStack { Text("Tiền thừa"); Spacer(); Text(given >= total ? Fmt.vnd(given - total) : "Chưa đủ").bold().foregroundStyle(given >= total ? Theme.success : Theme.danger) }
                    }
                }
                TextField("Ghi chú (không bắt buộc)", text: $note)
            }
            Section {
                row("Tạm tính", Fmt.vnd(subtotal))
                if discount > 0 { row("Giảm giá", "-" + Fmt.vnd(discount)) }
                if points > 0 { row("Dùng \(points) điểm", "-" + Fmt.vnd(points * pointValue)) }
                HStack { Text("Khách cần trả").bold(); Spacer(); Text(Fmt.vnd(total)).font(.title3.bold()).foregroundStyle(Theme.accent) }
                if state.cartCustomer != nil && cfg.enabled { Text("Điểm được cộng tính theo hạng thành viên và khuyến mại đang chạy").font(.caption).foregroundStyle(Theme.muted) }
                PrimaryButton(title: busy ? "Đang thanh toán..." : "Thanh toán \(Fmt.vnd(total))", busy: busy, enabled: !state.cart.isEmpty && !savingDraft) { pay() }
                    .listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
                Button { saveDraft() } label: {
                    Label(savingDraft ? "Đang lưu..." : "Lưu tạm (tiếp tục sau)", systemImage: "tray.and.arrow.down").frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered).disabled(state.cart.isEmpty || busy || savingDraft)
                .listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
            }
        }
        .navigationTitle(state.draft.map { "Thanh toán • \($0.code)" } ?? "Thanh toán")
        .onAppear {
            // Tiếp tục đơn tạm: lấy lại giảm giá / điểm / phương thức / tiền khách đưa / ghi chú đã lưu
            if let x = state.draftExtras {
                discountText = x.discount > 0 ? String(x.discount) : ""
                pointsText = x.points > 0 ? String(x.points) : ""
                if PAYMENT_METHODS.contains(x.method) { method = x.method }
                givenText = x.given > 0 ? String(x.given) : ""
                note = x.note
                state.draftExtras = nil
            }
        }
        .navigationBarTitleDisplayMode(.inline)
        .task(id: lotProductIds) { lots = (try? await Repo.sellableLots(productIds: lotProductIds)) ?? [:] }
        .sheet(isPresented: $pickingCustomer) { CustomerPickerSheet { c in state.cartCustomer = c; pointsText = "" } }
        .sheet(item: $pickingLot) { line in
            LotPickerSheet(line: line, lots: lots[line.product.id] ?? [], free: LotPlanner.free(for: line, in: state.cart, lots: lots[line.product.id] ?? []),
                           warnDays: state.settings.expiryWarningDays) { batchId, qty in state.assignLot(line.id, batchId: batchId, quantity: qty) }
        }
        .fullScreenCover(item: Binding(get: { paidOrderId.map { PaidId(id: $0) } }, set: { paidOrderId = $0?.id })) { p in
            NavigationStack {
                BillScreen(orderId: p.id, justPaid: true)
                    .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Xong, bán đơn tiếp") { paidOrderId = nil; state.posPath = NavigationPath() } } }
            }
        }
    }

    private struct PaidId: Identifiable { let id: Int }

    @ViewBuilder private func lineRow(_ line: CartLine) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .top, spacing: 10) {
                ProductArt(name: line.product.name, imageUrl: line.product.imageUrl, corner: 8).frame(width: 46, height: 46)
                VStack(alignment: .leading, spacing: 2) {
                    Text(line.product.displayName).font(.subheadline).lineLimit(2)
                    HStack(spacing: 4) {
                        Text(Fmt.vnd(line.price)).font(.caption.bold()).foregroundStyle(line.dealId != nil ? Theme.danger : Theme.ink)
                        if line.dealId != nil { Text(Fmt.vnd(line.product.price)).font(.caption2).strikethrough().foregroundStyle(Theme.muted) }
                    }
                }
                Spacer()
                Text(Fmt.vnd(line.price * line.quantity)).font(.subheadline.bold())
            }
            Stepper("Số lượng: \(line.quantity)", onIncrement: { state.setQuantity(line.id, line.quantity + 1) },
                    onDecrement: { state.setQuantity(line.id, line.quantity - 1) }).font(.subheadline)
            if line.product.tracksExpiry { lotBox(line) }
        }
        .padding(.vertical, 2)
    }

    @ViewBuilder private func lotBox(_ line: CartLine) -> some View {
        let lp = plan[line.id]
        let count = (lots[line.product.id] ?? []).count
        HStack(alignment: .top) {
            VStack(alignment: .leading, spacing: 2) {
                Text(line.batchId != nil ? "Lô đã chọn" : "Tự động: hạn gần nhất trước").font(.caption2.bold())
                    .foregroundStyle(line.batchId != nil ? Theme.accent : Theme.muted)
                ForEach(lp?.takes ?? [], id: \.self) { t in
                    let d = Fmt.daysLeft(t.batch.expiryDate)
                    Text("\(t.quantity) sp • HSD \(Fmt.date(t.batch.expiryDate))" + ((t.batch.lotNumber ?? "").isEmpty ? "" : " • lô \(t.batch.lotNumber!)") + " • nhập \(Fmt.date(t.batch.createdAt))")
                        .font(.caption).foregroundStyle(d.map { $0 <= 30 ? Theme.danger : ($0 <= state.settings.expiryWarningDays ? Theme.warning : Theme.ink) } ?? Theme.ink)
                }
                if let m = lp?.missing, m > 0, lots[line.product.id] != nil {
                    Text(line.batchId != nil ? "Lô này thiếu \(m) sản phẩm, hãy chọn lại" : "Thiếu \(m) sản phẩm còn hạn").font(.caption).foregroundStyle(Theme.danger)
                }
            }
            Spacer()
            if count > 1 || line.batchId != nil {
                Button("Chọn lô") { pickingLot = line }.font(.caption.bold()).buttonStyle(.bordered)
            }
        }
        .padding(8).background(Theme.placeholder.opacity(0.6), in: RoundedRectangle(cornerRadius: 10))
    }

    private func row(_ k: String, _ v: String) -> some View { HStack { Text(k); Spacer(); Text(v) } }

    /// Ô nhập tiền: tự thêm dấu chấm ngăn nghìn
    private func moneyBinding(_ b: Binding<String>) -> Binding<String> {
        Binding(get: { b.wrappedValue }, set: { v in let n = Fmt.parseMoney(v); b.wrappedValue = n > 0 ? Fmt.num(n) : "" })
    }

    private func isBirthdayToday(_ b: String?) -> Bool {
        let p = (b ?? "").split(separator: "-").compactMap { Int($0) }
        guard p.count == 3 else { return false }
        let c = Calendar.current.dateComponents([.month, .day], from: Date())
        return p[1] == c.month && p[2] == c.day
    }

    /// Lưu đơn chưa xong thành đơn tạm để tiếp tục sau (mở lại ở nút Đơn tạm màn Bán hàng)
    private func saveDraft() {
        savingDraft = true
        Task {
            let ex = DraftExtras(discount: discount, points: points, method: method, given: given, note: note)
            if let code = await state.saveDraft(extras: ex, total: total) {
                discountText = ""; pointsText = ""; givenText = ""; note = ""; method = "Tiền mặt"
                state.show("Đã lưu đơn tạm \(code)")
                state.posPath = NavigationPath()
            }
            savingDraft = false
        }
    }

    private func pay() {
        if method == "Tiền mặt" && given > 0 && given < total { state.show("Khách đưa chưa đủ tiền"); return }
        if points > 0 && points < cfg.minRedeemPoints { state.show("Cần dùng tối thiểu \(cfg.minRedeemPoints) điểm"); return }
        if let bad = state.cart.first(where: { $0.batchId != nil && (plan[$0.id]?.missing ?? 0) > 0 }) {
            state.show("Lô đã chọn của \(bad.product.displayName) không đủ hàng, hãy chọn lại lô"); return
        }
        busy = true
        Task {
            do {
                let id = try await Repo.checkout(lines: state.cart, customerId: state.cartCustomer?.id, discount: discount, pointsUsed: points,
                                                 method: method, amountPaid: method == "Tiền mặt" && given > 0 ? given : 0, note: note)
                // Đơn tạm đã hoàn thành -> xóa khỏi danh sách đơn tạm
                if let d = state.draft { try? await Repo.draftDelete(d.id); await state.reloadDraftCount() }
                state.clearCart()
                discountText = ""; pointsText = ""; givenText = ""; note = ""; method = "Tiền mặt"
                if let s = try? await Repo.sellableStock() { state.stockMap = s }
                if let d = try? await Repo.activeDeals() { state.deals = d }
                paidOrderId = id
            } catch { state.show(error.localizedDescription) }
            busy = false
        }
    }
}

/// Chọn khách: tìm theo tên / SĐT, hoặc tạo nhanh
@MainActor
struct CustomerPickerSheet: View {
    @Environment(\.dismiss) private var dismiss
    let onPick: (Customer) -> Void
    @State private var term = ""
    @State private var found: [Customer] = []
    @State private var creating = false
    @State private var name = ""
    @State private var phone = ""
    @State private var address = ""
    @State private var busy = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                if creating {
                    Section("Khách mới") {
                        TextField("Họ tên", text: $name).textInputAutocapitalization(.words)
                        TextField("Số điện thoại", text: $phone).keyboardType(.phonePad)
                        TextField("Địa chỉ (không bắt buộc)", text: $address)
                        if let error { Text(error).foregroundStyle(Theme.danger) }
                        Button(busy ? "Đang lưu..." : "Lưu và chọn khách này") { create() }.disabled(busy)
                    }
                } else {
                    Section {
                        TextField("Tìm theo tên hoặc số điện thoại", text: $term).autocorrectionDisabled()
                        ForEach(found) { c in
                            Button { onPick(c); dismiss() } label: {
                                HStack {
                                    VStack(alignment: .leading) {
                                        Text(c.name ?? "").foregroundStyle(Theme.ink)
                                        Text(c.phone ?? "").font(.caption).foregroundStyle(Theme.muted)
                                    }
                                    Spacer()
                                    Text("\(Fmt.num(c.points)) điểm").font(.caption).foregroundStyle(Theme.goldInk)
                                }
                            }
                        }
                    }
                    Section { Button { creating = true; phone = term.allSatisfy(\.isNumber) ? term : "" } label: { Label("Thêm khách mới", systemImage: "plus") } }
                }
            }
            .navigationTitle(creating ? "Thêm khách" : "Chọn khách")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Đóng") { dismiss() } } }
            .task(id: term) {
                let t = term.trimmingCharacters(in: .whitespaces)
                guard t.count >= 2 else { found = []; return }
                try? await Task.sleep(nanoseconds: 300_000_000)
                if !Task.isCancelled { found = (try? await Repo.searchCustomers(t)) ?? [] }
            }
        }
    }

    private func create() {
        let ph = Config.normalizePhone(phone)
        if name.trimmingCharacters(in: .whitespaces).isEmpty { error = "Vui lòng nhập họ tên"; return }
        if !(10...11).contains(ph.count) { error = "Số điện thoại không hợp lệ"; return }
        busy = true
        Task {
            do {
                let c = try await Repo.createCustomer(name: name.trimmingCharacters(in: .whitespaces), phone: ph, address: address.trimmingCharacters(in: .whitespaces))
                onPick(c); dismiss()
            } catch { self.error = error.localizedDescription }
            busy = false
        }
    }
}

/// Chọn lô theo HSD in trên hộp khách mua
@MainActor
struct LotPickerSheet: View {
    @Environment(\.dismiss) private var dismiss
    let line: CartLine
    let lots: [Batch]
    let free: [Int: Int]
    let warnDays: Int
    let onPick: (Int?, Int) -> Void
    @State private var selected: Int?
    @State private var qty = 1

    private var maxQty: Int { selected.map { min(line.quantity, free[$0] ?? 0) } ?? line.quantity }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    option(nil, title: "Tự động (hạn gần nhất trước)", sub: "Dùng khi không cần biết hộp thuộc lô nào", left: nil, color: Theme.ink)
                    ForEach(lots) { b in
                        let d = Fmt.daysLeft(b.expiryDate)
                        let color: Color = d.map { $0 <= 30 ? Theme.danger : ($0 <= warnDays ? Theme.warning : Theme.success) } ?? Theme.ink
                        option(b.id, title: b.expiryDate.map { "HSD \(Fmt.date($0))" } ?? "Không có HSD",
                               sub: [b.lotNumber.flatMap { $0.isEmpty ? nil : "Lô \($0)" }, "Nhập \(Fmt.date(b.createdAt))", b.supplierName,
                                     d.map { "còn \($0) ngày" }].compactMap { $0 }.joined(separator: " • "),
                               left: free[b.id] ?? 0, color: color)
                    }
                } header: { Text(line.product.displayName) }
                if selected != nil && line.quantity > 1 {
                    Section {
                        Stepper("Số hộp thuộc lô này: \(qty)", value: $qty, in: 1...max(1, maxQty))
                        Text("Dòng có \(line.quantity) sản phẩm; phần còn lại giữ chế độ cũ (tách dòng)").font(.caption).foregroundStyle(Theme.muted)
                    }
                }
            }
            .navigationTitle("Chọn lô theo HSD trên hộp")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Chọn") { onPick(selected, selected == nil ? line.quantity : max(1, min(qty, maxQty))); dismiss() }
                        .disabled(selected != nil && maxQty <= 0)
                }
            }
            .onAppear { selected = line.batchId; qty = line.quantity }
        }
    }

    private func option(_ id: Int?, title: String, sub: String, left: Int?, color: Color) -> some View {
        let disabled = (left ?? 1) <= 0
        return Button {
            guard !disabled else { return }
            selected = id; qty = id == nil ? line.quantity : min(line.quantity, left ?? line.quantity)
        } label: {
            HStack {
                Image(systemName: selected == id ? "largecircle.fill.circle" : "circle").foregroundStyle(Theme.accent)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.subheadline.bold()).foregroundStyle(color)
                    Text(sub).font(.caption).foregroundStyle(Theme.muted)
                }
                Spacer()
                if let left { Text("Còn \(left)").font(.subheadline.bold()).foregroundStyle(left > 0 ? Theme.ink : Theme.danger) }
            }
        }
        .opacity(disabled ? 0.45 : 1)
    }
}
