import SwiftUI

/// Đơn tạm: đơn bán hàng chưa hoàn thành, lưu trên máy chủ để chính nhân viên đó hoặc quản trị viên tiếp tục
struct PosDraft: Decodable, Identifiable, Hashable {
    let id: Int
    let code: String?
    let userName: String?
    let mine: Bool?
    let customerId: Int?
    let customerName: String?
    let customerPhone: String?
    let total: Int?
    let itemCount: Int?
    let createdAt: Int?
    let updatedAt: Int?
    let data: DraftData?
}
struct DraftData: Decodable, Hashable {
    let lines: [DraftLine]?
    let discount: Int?
    let points: Int?
    let method: String?
    let given: Int?
    let note: String?
}
struct DraftLine: Decodable, Hashable {
    let productId: Int
    let name: String?
    let qty: Int
    let price: Int?
    let dealId: Int?
    let batchId: Int?
}
/// Đơn tạm đang tiếp tục trong giỏ
struct DraftRef: Hashable { let id: Int; let code: String; let owner: String? }
/// Giảm giá / điểm / phương thức... của đơn tạm, màn Thanh toán đọc lại khi mở
struct DraftExtras: Hashable { var discount = 0; var points = 0; var method = ""; var given = 0; var note = "" }

extension Repo {
    static func draftList() async throws -> [PosDraft] { try list(try await Api.shared.rpc("pos_draft_list")) }

    /// Lưu giỏ thành đơn tạm (id = đơn đang tiếp tục thì cập nhật). Trả về id
    static func draftSave(id: Int?, lines: [CartLine], customerId: Int?, extras: DraftExtras, total: Int) async throws -> Int {
        let ls: [[String: Any]] = lines.map { l in
            var o: [String: Any] = ["product_id": l.product.id, "name": l.product.displayName, "qty": l.quantity, "price": l.price]
            if let d = l.dealId { o["deal_id"] = d }
            if let b = l.batchId { o["batch_id"] = b }
            return o
        }
        var p: [String: Any] = [
            "total": total, "item_count": lines.reduce(0) { $0 + $1.quantity },
            "data": ["lines": ls, "discount": extras.discount, "points": extras.points, "method": extras.method, "given": extras.given, "note": extras.note] as [String: Any]
        ]
        p["id"] = id.map { $0 as Any } ?? NSNull()
        p["customer_id"] = customerId.map { $0 as Any } ?? NSNull()
        let data = try await Api.shared.rpc("pos_draft_save", ["p": p])
        let v = try JSONSerialization.jsonObject(with: data, options: .fragmentsAllowed)
        if let n = v as? Int { return n }
        if let n = v as? NSNumber { return n.intValue }
        if let s = v as? String, let n = Int(s) { return n }
        throw ApiError(message: "Không lưu được đơn tạm")
    }

    static func draftDelete(_ id: Int) async throws { _ = try await Api.shared.rpc("pos_draft_delete", ["p_id": id]) }
}

extension AppState {
    /// Lưu giỏ hiện tại thành đơn tạm rồi làm trống giỏ. Trả về mã đơn tạm (nil: lỗi)
    @discardableResult
    func saveDraft(extras: DraftExtras, total: Int) async -> String? {
        guard !cart.isEmpty else { return nil }
        do {
            let id = try await Repo.draftSave(id: draft?.id, lines: cart, customerId: cartCustomer?.id, extras: extras, total: total)
            let list = (try? await Repo.draftList()) ?? []
            draftCount = list.count
            let code = list.first(where: { $0.id == id })?.code ?? ""
            clearCart()
            return code
        } catch { show(error.localizedDescription); return nil }
    }

    func reloadDraftCount() async { if let l = try? await Repo.draftList() { draftCount = l.count } }

    /// Nạp đơn tạm vào giỏ theo giá / tồn kho / ưu đãi HIỆN TẠI. Trả về các lưu ý
    func resumeDraft(_ d: PosDraft) async -> [String] {
        if let s = try? await Repo.sellableStock() { stockMap = s }
        if let dl = try? await Repo.activeDeals() { deals = dl }
        var notes: [String] = []
        var used: [Int: Int] = [:]
        var dealUsed: [Int: Int] = [:]
        var next: [CartLine] = []
        func add(_ l: CartLine) {
            if let i = next.firstIndex(where: { $0.id == l.id }) { next[i].quantity += l.quantity } else { next.append(l) }
        }
        for l in d.data?.lines ?? [] {
            let label = (l.name ?? "").isEmpty ? "#\(l.productId)" : l.name!
            guard let p = try? await Repo.product(l.productId), p.active ?? true else { notes.append("\(label): đã ngừng bán"); continue }
            let avail = max(0, available(p) - (used[p.id] ?? 0))
            var qty = min(l.qty, avail)
            if qty < l.qty { notes.append("\(p.displayName): chỉ còn \(avail) (đơn tạm \(l.qty))") }
            used[p.id, default: 0] += qty
            if qty <= 0 { continue }
            if let dId = l.dealId {
                if let dl = deals.first(where: { $0.id == dId && $0.applicable() && ($0.dealPrice ?? 0) > 0 && ($0.dealPrice ?? 0) < p.price }) {
                    let left = dl.remaining.map { $0 - (dealUsed[dl.id] ?? 0) }
                    if left == nil || left! > 0 {
                        let q = left == nil ? qty : min(qty, left!)
                        dealUsed[dl.id, default: 0] += q
                        add(CartLine(product: p, quantity: q, price: dl.dealPrice ?? p.price, dealId: dl.id, batchId: l.batchId))
                        qty -= q
                        if qty > 0 { notes.append("\(p.displayName): hết suất ưu đãi cho \(qty) sp, tính giá thường") }
                    } else { notes.append("\(p.displayName): hết suất ưu đãi, tính giá thường") }
                } else { notes.append("\(p.displayName): ưu đãi đã kết thúc, tính giá thường") }
            } else if let old = l.price, old != p.price {
                notes.append("\(p.displayName): giá đổi \(Fmt.vnd(old)) → \(Fmt.vnd(p.price))")
            }
            if qty > 0 { add(CartLine(product: p, quantity: qty, price: p.price, dealId: nil, batchId: l.batchId)) }
        }
        cart = next
        cartCustomer = nil
        if let cid = d.customerId { cartCustomer = try? await Repo.customerById(cid) }
        draft = DraftRef(id: d.id, code: d.code ?? "", owner: (d.mine ?? false) ? nil : d.userName)
        let x = d.data
        draftExtras = DraftExtras(discount: x?.discount ?? 0, points: x?.points ?? 0, method: x?.method ?? "", given: x?.given ?? 0, note: x?.note ?? "")
        return notes
    }
}

/// Danh sách đơn tạm: nhân viên thấy đơn của mình, quản trị viên thấy tất cả
@MainActor
struct DraftListSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    /// Gọi sau khi đã nạp đơn tạm vào giỏ (để mở màn Thanh toán)
    var onResumed: () -> Void
    @State private var drafts: [PosDraft]?
    @State private var busy: Int?
    @State private var confirmDelete: PosDraft?

    init(onResumed: @escaping () -> Void) { self.onResumed = onResumed }

    private func load() async {
        do { let l = try await Repo.draftList(); drafts = l; state.draftCount = l.count }
        catch { drafts = []; state.show(error.localizedDescription) }
    }

    var body: some View {
        NavigationStack {
            List {
                if drafts == nil { HStack { Spacer(); ProgressView(); Spacer() } }
                else if drafts!.isEmpty {
                    Text("Chưa có đơn tạm. Khi đang bán dở, bấm \"Lưu tạm\" ở màn Thanh toán để lưu lại và tiếp tục sau.").foregroundStyle(Theme.muted)
                }
                ForEach(drafts ?? []) { d in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text(d.code ?? "").bold()
                            Spacer()
                            Text(Fmt.vnd(d.total)).bold().foregroundStyle(Theme.accent)
                        }
                        Text(((d.customerName ?? "").isEmpty ? "Khách lẻ" : "👤 \(d.customerName!)" + ((d.customerPhone ?? "").isEmpty ? "" : " (\(d.customerPhone!))")) + " • \(d.itemCount ?? 0) sp")
                            .font(.caption)
                        Text(((d.mine ?? false) ? "Của bạn" : "Nhân viên: \(d.userName ?? "")") + " • lưu \(Fmt.dateTime(d.updatedAt ?? d.createdAt))")
                            .font(.caption).foregroundStyle(Theme.muted)
                        Text((d.data?.lines ?? []).map { "\($0.qty) × \($0.name ?? "#\($0.productId)")" }.joined(separator: ", "))
                            .font(.caption).foregroundStyle(Theme.muted).lineLimit(2)
                        HStack {
                            Spacer()
                            Button("Xóa", role: .destructive) { confirmDelete = d }.buttonStyle(.bordered)
                            Button(d.id == state.draft?.id ? "Đang mở" : "Tiếp tục") {
                                busy = d.id
                                Task {
                                    // Giỏ đang bán dở (khác đơn này) -> lưu thành đơn tạm trước để không mất
                                    if !state.cart.isEmpty && state.draft?.id != d.id {
                                        let sub = state.cart.reduce(0) { $0 + $1.price * $1.quantity }
                                        guard let code = await state.saveDraft(extras: DraftExtras(), total: sub) else { busy = nil; return }
                                        state.show("Giỏ đang bán dở đã được lưu thành đơn tạm \(code)")
                                    }
                                    let notes = await state.resumeDraft(d)
                                    busy = nil
                                    state.show(notes.isEmpty ? "Đã mở đơn tạm \(d.code ?? "")" : "Đã mở đơn tạm \(d.code ?? ""). Lưu ý: " + notes.joined(separator: "; "))
                                    dismiss()
                                    if !state.cart.isEmpty { onResumed() }
                                }
                            }
                            .buttonStyle(.borderedProminent)
                            .disabled(busy != nil || d.id == state.draft?.id)
                        }
                    }
                    .padding(.vertical, 4)
                }
            }
            .navigationTitle("Đơn tạm (\(drafts?.count ?? 0))")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Đóng") { dismiss() } } }
            .task { await load() }
            .refreshable { await load() }
            .alert("Xóa đơn tạm \(confirmDelete?.code ?? "")?", isPresented: Binding(get: { confirmDelete != nil }, set: { if !$0 { confirmDelete = nil } })) {
                Button("Xóa", role: .destructive) {
                    guard let d = confirmDelete else { return }
                    Task {
                        do {
                            try await Repo.draftDelete(d.id)
                            if state.draft?.id == d.id { state.draft = nil; state.draftExtras = nil }
                            state.show("Đã xóa đơn tạm \(d.code ?? "")")
                        } catch { state.show(error.localizedDescription) }
                        await load()
                    }
                }
                Button("Thôi", role: .cancel) {}
            } message: { Text("Đơn tạm sẽ bị xóa, không khôi phục được.") }
        }
    }
}
