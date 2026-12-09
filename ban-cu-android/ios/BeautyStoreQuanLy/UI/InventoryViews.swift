import SwiftUI

/// Danh sách phiếu nhập
@MainActor
struct ReceiptsView: View {
    @EnvironmentObject var state: AppState
    @State private var range: DateRange = .month
    @State private var items: [Receipt] = []
    @State private var loaded = false

    var body: some View {
        List {
            Section { RangeChips(range: $range, options: [.today, .week, .month, .lastMonth, .year]) }
            if loaded && items.isEmpty { Text("Chưa có phiếu nhập").foregroundStyle(Theme.muted) }
            ForEach(items) { r in
                NavigationLink(value: Route.receiptDetail(r.id)) {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(r.code ?? "").font(.subheadline.bold())
                            Text("\(Fmt.dateTime(r.createdAt)) • \(r.supplierName?.isEmpty == false ? r.supplierName! : "Không có NCC")").font(.caption).foregroundStyle(Theme.muted)
                        }
                        Spacer()
                        if state.can("cost") { Text(Fmt.vnd(r.total)).font(.subheadline.bold()) }
                    }
                }
            }
        }
        .navigationTitle("Nhập kho")
        .toolbar { if state.can("receipts") { ToolbarItem(placement: .navigationBarTrailing) { Button { state.push(.receiptNew) } label: { Image(systemName: "plus") } } } }
        .task(id: range) { let (a, b) = range.bounds; items = (try? await Repo.receipts(from: a, to: b)) ?? []; loaded = true }
        .refreshable { let (a, b) = range.bounds; items = (try? await Repo.receipts(from: a, to: b)) ?? [] }
    }
}

@MainActor
struct ReceiptDetailView: View {
    @EnvironmentObject var state: AppState
    let receiptId: Int
    @State private var data: (Receipt, [ReceiptItem])?
    var body: some View {
        List {
            if let d = data {
                let r = d.0, items = d.1
                Section {
                    KV(k: "Mã phiếu", v: r.code ?? ""); KV(k: "Ngày", v: Fmt.dateTime(r.createdAt))
                    KV(k: "Nhà cung cấp", v: r.supplierName ?? "-"); KV(k: "Người nhập", v: r.userName ?? "")
                    if state.can("cost") { KV(k: "Tổng tiền", v: Fmt.vnd(r.total), color: Theme.accent) }
                    if let n = r.note, !n.isEmpty { Text(n).font(.caption).foregroundStyle(Theme.muted) }
                }
                Section("Hàng nhập (\(items.count) dòng)") {
                    ForEach(items) { i in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(i.productName ?? "").font(.subheadline)
                            HStack {
                                Text("\(i.quantity)" + ((i.lotNumber ?? "").isEmpty ? "" : " • lô \(i.lotNumber!)") + (i.expiryDate.map { " • HSD \(Fmt.date($0))" } ?? ""))
                                    .font(.caption).foregroundStyle(Theme.muted)
                                Spacer()
                                if state.can("cost") { Text("\(Fmt.vnd(i.unitCost)) × \(i.quantity)").font(.caption) }
                            }
                        }
                        .overlay { if let pid = i.productId { NavigationLink("", value: Route.productDetail(pid)).opacity(0) } }
                    }
                }
            } else { ProgressView() }
        }
        .navigationTitle("Phiếu nhập").navigationBarTitleDisplayMode(.inline)
        .task { data = try? await Repo.receipt(receiptId) }
    }
}

/// Một dòng phiếu nhập đang soạn
struct ReceiptDraftLine: Identifiable {
    let id = UUID()
    let product: Product
    var quantity = 1
    var unitCost = 0
    var lot = ""
    var expiry: Int?
    var mfg: Int?
}

/// Tạo phiếu nhập: nhà cung cấp, nhiều dòng hàng (lô, HSD, NSX, giá vốn)
@MainActor
struct ReceiptNewView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    @State private var suppliers: [Supplier] = []
    @State private var supplierId: Int?
    @State private var note = ""
    @State private var lines: [ReceiptDraftLine] = []
    @State private var picking = false
    @State private var busy = false

    private var total: Int { lines.reduce(0) { $0 + $1.quantity * $1.unitCost } }

    var body: some View {
        Form {
            Section { SupplierPicker(supplierId: $supplierId, suppliers: suppliers); TextField("Ghi chú", text: $note) }
            ForEach($lines) { $l in
                Section {
                    HStack { Text(l.product.displayName).font(.subheadline.bold()); Spacer()
                        Button(role: .destructive) { lines.removeAll { $0.id == l.id } } label: { Image(systemName: "trash") }.buttonStyle(.borderless) }
                    Stepper("Số lượng: \(l.quantity)", value: $l.quantity, in: 1...100_000)
                    MoneyField(title: "Giá vốn / sp", value: $l.unitCost)
                    TextField("Số lô (không bắt buộc)", text: $l.lot).textInputAutocapitalization(.characters)
                    if l.product.tracksExpiry {
                        OptionalDateField(title: "Hạn sử dụng (bắt buộc)", value: $l.expiry)
                    } else {
                        OptionalDateField(title: "Hạn sử dụng", value: $l.expiry)
                    }
                    OptionalDateField(title: "Ngày sản xuất", value: $l.mfg)
                }
            }
            Section {
                Button { picking = true } label: { Label("Thêm hàng (tìm / quét mã)", systemImage: "plus.circle") }
                if state.can("cost") { KV(k: "Tổng tiền", v: Fmt.vnd(total), color: Theme.accent) }
                PrimaryButton(title: "Lưu phiếu nhập", busy: busy, enabled: !lines.isEmpty) { save() }.listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
            }
        }
        .navigationTitle("Phiếu nhập mới").navigationBarTitleDisplayMode(.inline)
        .task { suppliers = (try? await Repo.suppliers()) ?? [] }
        .sheet(isPresented: $picking) {
            ProductPickerSheet(title: "Chọn hàng nhập") { p in lines.append(ReceiptDraftLine(product: p, unitCost: p.costPrice ?? 0)) }
        }
    }

    private func save() {
        if let bad = lines.first(where: { $0.product.tracksExpiry && $0.expiry == nil }) { state.show("\(bad.product.displayName): hàng quản lý HSD cần nhập hạn sử dụng"); return }
        if let bad = lines.first(where: { ($0.expiry ?? Int.max) < Fmt.dayStart() }) { state.show("\(bad.product.displayName): lô đã hết hạn, không nhập kho"); return }
        busy = true
        let payload: [[String: Any]] = lines.map { l in
            var o: [String: Any] = ["product_id": l.product.id, "quantity": l.quantity, "unit_cost": l.unitCost, "lot_number": l.lot.trimmingCharacters(in: .whitespaces).uppercased()]
            o["expiry_date"] = l.expiry.map { $0 as Any } ?? NSNull(); o["manufacture_date"] = l.mfg.map { $0 as Any } ?? NSNull()
            return o
        }
        Task {
            do { let id = try await Repo.receiveGoods(supplierId: supplierId, note: note, lines: payload); state.show("Đã nhập kho"); dismiss()
                 if id > 0 { state.push(.receiptDetail(id)) } }
            catch { state.show(error.localizedDescription) }
            busy = false
        }
    }
}

/// Nhà cung cấp
@MainActor
struct SuppliersView: View {
    @EnvironmentObject var state: AppState
    @State private var items: [Supplier] = []
    @State private var search = ""
    @State private var editing: SupplierDraft?
    private func load() async { items = (try? await Repo.suppliers()) ?? [] }
    var body: some View {
        List {
            ForEach(items.filter { search.isEmpty || ($0.name ?? "").localizedStandardContains(search) || ($0.phone ?? "").contains(search) }) { s in
                NavigationLink(value: Route.supplierDetail(s.id)) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(s.name ?? "").font(.subheadline.bold())
                        Text([s.phone, s.address].compactMap { ($0 ?? "").isEmpty ? nil : $0 }.joined(separator: " • ")).font(.caption).foregroundStyle(Theme.muted)
                    }
                }
            }
        }
        .navigationTitle("Nhà cung cấp")
        .searchable(text: $search, prompt: "Tên, số điện thoại")
        .toolbar { ToolbarItem(placement: .navigationBarTrailing) { Button { editing = SupplierDraft() } label: { Image(systemName: "plus") } } }
        .task { await load() }
        .refreshable { await load() }
        .sheet(item: $editing) { d in SupplierFormSheet(draft: d) { Task { await load() } } }
    }
}

struct SupplierDraft: Identifiable { let id = UUID(); var supplierId: Int?; var name = ""; var phone = ""; var address = ""; var note = "" }

@MainActor
struct SupplierFormSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    @State var draft: SupplierDraft
    let onSaved: () -> Void
    var body: some View {
        NavigationStack {
            Form {
                TextField("Tên nhà cung cấp *", text: $draft.name)
                TextField("Điện thoại", text: $draft.phone).keyboardType(.phonePad)
                TextField("Địa chỉ", text: $draft.address)
                TextField("Ghi chú", text: $draft.note, axis: .vertical)
            }
            .navigationTitle(draft.supplierId == nil ? "Thêm nhà cung cấp" : "Sửa nhà cung cấp").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Lưu") {
                        let n = draft.name.trimmingCharacters(in: .whitespaces); guard !n.isEmpty else { state.show("Vui lòng nhập tên"); return }
                        let row: [String: Any] = ["name": n, "phone": draft.phone, "address": draft.address, "note": draft.note]
                        Task {
                            do { if let id = draft.supplierId { try await Repo.update("suppliers", id: id, row) } else { let _: Supplier = try await Repo.insert("suppliers", row) }
                                 onSaved(); dismiss() } catch { state.show(error.localizedDescription) }
                        }
                    }
                }
            }
        }
    }
}

@MainActor
struct SupplierDetailView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let supplierId: Int
    @State private var s: Supplier?
    @State private var receipts: [Receipt] = []
    @State private var editing: SupplierDraft?
    @State private var confirmDelete = false
    private func load() async {
        s = ((try? await Repo.suppliers()) ?? []).first { $0.id == supplierId }
        receipts = (try? await Repo.receipts(supplierId: supplierId)) ?? []
    }
    var body: some View {
        List {
            if let s {
                Section {
                    Text(s.name ?? "").font(.headline)
                    if let p = s.phone, !p.isEmpty { KV(k: "Điện thoại", v: p) }
                    if let a = s.address, !a.isEmpty { KV(k: "Địa chỉ", v: a) }
                    if let n = s.note, !n.isEmpty { Text(n).font(.caption).foregroundStyle(Theme.muted) }
                }
                Section("Lịch sử nhập (\(receipts.count) phiếu)") {
                    if state.can("cost") { KV(k: "Tổng giá trị nhập", v: Fmt.vnd(receipts.reduce(0) { $0 + ($1.total ?? 0) }), color: Theme.accent) }
                    ForEach(receipts) { r in
                        NavigationLink(value: Route.receiptDetail(r.id)) {
                            HStack { Text(r.code ?? "").font(.subheadline); Spacer(); Text(Fmt.date(r.createdAt)).font(.caption).foregroundStyle(Theme.muted) }
                        }
                    }
                }
                if state.isAdmin { Section { Button("Xóa nhà cung cấp", role: .destructive) { confirmDelete = true } } }
            } else { ProgressView() }
        }
        .navigationTitle("Nhà cung cấp").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .navigationBarTrailing) { Button("Sửa") { if let s { editing = SupplierDraft(supplierId: s.id, name: s.name ?? "", phone: s.phone ?? "", address: s.address ?? "", note: s.note ?? "") } } } }
        .task { await load() }
        .sheet(item: $editing) { d in SupplierFormSheet(draft: d) { Task { await load() } } }
        .alert("Xóa nhà cung cấp?", isPresented: $confirmDelete) {
            Button("Xóa", role: .destructive) { Task { do { try await Repo.delete("suppliers", id: supplierId); dismiss() } catch { state.show(error.localizedDescription) } } }
            Button("Hủy", role: .cancel) {}
        }
    }
}

/// Hạn sử dụng: lô cận date / hết hạn, xuất hủy
@MainActor
struct ExpiryView: View {
    @EnvironmentObject var state: AppState
    @State private var items: [ExpiringBatch] = []
    @State private var filter = "all"
    @State private var disposing: ExpiringBatch?
    private func load() async { items = (try? await Repo.expiring(until: Fmt.dayStart() + state.settings.expiryWarningDays * Fmt.dayMs)) ?? [] }
    private var shown: [ExpiringBatch] {
        items.filter { b in
            let d = Fmt.daysLeft(b.expiryDate) ?? 9999
            switch filter { case "expired": return d < 0; case "30": return d >= 0 && d <= 30; default: return true }
        }
    }
    var body: some View {
        List {
            Section {
                HStack {
                    Chip(title: "Tất cả (\(items.count))", on: filter == "all") { filter = "all" }
                    Chip(title: "Đã hết hạn", on: filter == "expired") { filter = "expired" }
                    Chip(title: "≤ 30 ngày", on: filter == "30") { filter = "30" }
                }
                Text("Lô còn hàng hết hạn trong \(state.settings.expiryWarningDays) ngày tới").font(.caption).foregroundStyle(Theme.muted)
            }
            ForEach(shown) { b in
                let d = Fmt.daysLeft(b.expiryDate) ?? 0
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text((b.productName ?? "") + ((b.variant ?? "").isEmpty ? "" : " (\(b.variant!))")).font(.subheadline)
                        Text("Lô \(b.lotNumber?.isEmpty == false ? b.lotNumber! : "-") • còn \(b.quantity ?? 0)").font(.caption).foregroundStyle(Theme.muted)
                    }
                    Spacer()
                    VStack(alignment: .trailing) {
                        Text(Fmt.date(b.expiryDate)).font(.caption.bold()).foregroundStyle(d < 0 ? Theme.danger : (d <= 30 ? Theme.danger : Theme.warning))
                        Text(d < 0 ? "Đã hết hạn" : "còn \(d) ngày").font(.caption2).foregroundStyle(Theme.muted)
                    }
                }
                .swipeActions { if state.can("stock") { Button("Xuất hủy", role: .destructive) { disposing = b } } }
                .overlay { if let pid = b.productId { NavigationLink("", value: Route.productDetail(pid)).opacity(0) } }
            }
        }
        .navigationTitle("Hạn sử dụng")
        .task { await load() }
        .refreshable { await load() }
        .alert("Xuất hủy lô này?", isPresented: Binding(get: { disposing != nil }, set: { if !$0 { disposing = nil } })) {
            Button("Xuất hủy", role: .destructive) {
                guard let b = disposing else { return }
                Task { do { try await Repo.adjustBatch(batchId: b.batchId, actual: 0); state.show("Đã xuất hủy"); await load() } catch { state.show(error.localizedDescription) } }
            }
            Button("Hủy", role: .cancel) {}
        } message: { Text("Số lượng còn lại của lô sẽ về 0 (hàng hỏng / hết hạn bỏ đi).") }
    }
}
