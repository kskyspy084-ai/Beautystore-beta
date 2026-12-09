import SwiftUI

/// Đổi quà bằng điểm
@MainActor
struct GiftsView: View {
    @EnvironmentObject var state: AppState
    @State private var gifts: [GiftItem] = []
    @State private var picking: GiftItem?
    @State private var qty = 1
    @State private var busy = false

    private var points: Int { state.account?.points ?? 0 }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                LineCard {
                    HStack {
                        VStack(alignment: .leading) {
                            Text("Bạn đang có").font(.caption).foregroundStyle(Theme.muted)
                            Text("\(Fmt.num(points)) điểm").font(.title2.bold()).foregroundStyle(Theme.accent)
                        }
                        Spacer()
                        Button("Quà của tôi") { state.push(.vouchers) }
                    }
                }
                if state.account?.isLinked == false {
                    LineCard {
                        Text("Tài khoản chưa xác minh tại shop nên chưa đổi quà được.").font(.subheadline).foregroundStyle(Theme.muted)
                        Button("Mở mã xác minh") { state.push(.verify) }
                    }
                }
                if gifts.isEmpty { EmptyBox(text: "Shop chưa có quà để đổi") }
                ForEach(gifts) { g in
                    let enough = points >= g.cost
                    LineCard {
                        HStack(spacing: 12) {
                            Image(systemName: "gift.fill").font(.title).foregroundStyle(Theme.accent)
                                .frame(width: 64, height: 64).background(Theme.placeholder, in: RoundedRectangle(cornerRadius: 12))
                            VStack(alignment: .leading, spacing: 4) {
                                Text(g.name ?? "").font(.subheadline.bold()).foregroundStyle(Theme.ink)
                                if let d = g.description, !d.isEmpty { Text(d).font(.caption).foregroundStyle(Theme.muted).lineLimit(2) }
                                Text("\(Fmt.num(g.cost)) điểm" + ((g.unlimited ?? false) ? "" : " • còn \(g.stock ?? 0)"))
                                    .font(.caption.weight(.semibold)).foregroundStyle(Theme.goldInk)
                            }
                            Spacer()
                            Button(enough ? "Đổi" : "Thiếu\n\(Fmt.num(g.cost - points))") { qty = 1; picking = g }
                                .font(.caption.bold()).multilineTextAlignment(.center)
                                .padding(.horizontal, 12).padding(.vertical, 8)
                                .background(enough && g.available ? Theme.accent : Theme.line, in: Capsule())
                                .foregroundStyle(enough && g.available ? .white : Theme.muted)
                                .disabled(!enough || !g.available || state.account?.isLinked != true)
                        }
                    }
                }
            }
            .padding(16)
        }
        .screenBackground()
        .navigationTitle("Đổi quà")
        .refreshable { await load() }
        .task { await load() }
        .sheet(item: $picking) { g in
            NavigationStack {
                Form {
                    Section {
                        Text(g.name ?? "").font(.headline)
                        Stepper("Số lượng: \(qty)", value: $qty, in: 1...max(1, min(points / max(1, g.cost), (g.unlimited ?? false) ? 99 : (g.stock ?? 1))))
                        Text("Trừ \(Fmt.num(g.cost * qty)) điểm • còn \(Fmt.num(points - g.cost * qty)) điểm").foregroundStyle(Theme.muted)
                    } footer: { Text("Sau khi đổi, đưa mã QR phiếu quà cho nhân viên để nhận quà tại shop.") }
                }
                .navigationTitle("Đổi quà").navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("Hủy") { picking = nil } }
                    ToolbarItem(placement: .confirmationAction) { Button("Xác nhận đổi") { redeem(g) }.disabled(busy) }
                }
            }
            .presentationDetents([.medium])
        }
    }

    private func load() async {
        gifts = (try? await Repo.gifts()) ?? []
        _ = try? await state.refreshAccount()
    }

    private func redeem(_ g: GiftItem) {
        busy = true
        Task {
            do {
                let id = try await Repo.redeem(giftId: g.id, quantity: qty)
                _ = try? await state.refreshAccount()
                picking = nil
                state.show("Đổi quà thành công")
                state.push(.voucher(id))
            } catch { state.show(error.localizedDescription) }
            busy = false
        }
    }
}

extension GiftItem: Hashable {
    static func == (l: GiftItem, r: GiftItem) -> Bool { l.id == r.id }
    func hash(into h: inout Hasher) { h.combine(id) }
}

/// Phiếu quà của khách
@MainActor
struct VouchersView: View {
    @State private var items: [Redemption] = []
    @State private var loaded = false
    var body: some View {
        List {
            if loaded && items.isEmpty { Text("Bạn chưa đổi quà nào").foregroundStyle(Theme.muted) }
            ForEach(items) { r in
                NavigationLink(value: Route.voucher(r.id)) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("\(r.quantity ?? 0) × \(r.giftName ?? "")").font(.subheadline.bold())
                        HStack {
                            VoucherStatus(r: r)
                            Text("-\(Fmt.num(r.points)) điểm • \(Fmt.date(r.createdAt))").font(.caption).foregroundStyle(Theme.muted)
                        }
                    }
                }
            }
        }
        .navigationTitle("Quà của tôi")
        .refreshable { items = (try? await Repo.redemptions()) ?? [] }
        .task { items = (try? await Repo.redemptions()) ?? []; loaded = true }
    }
}

@MainActor
struct VoucherStatus: View {
    let r: Redemption
    var body: some View {
        switch r.status {
        case "PENDING": StatusTag(text: r.statusLabel, fg: Theme.warning, bg: Theme.warningBg)
        case "DONE": StatusTag(text: r.statusLabel, fg: Theme.success, bg: Theme.successBg)
        default: StatusTag(text: r.statusLabel, fg: Theme.muted, bg: Theme.line)
        }
    }
}

/// Chi tiết phiếu quà: mã QR nhận quà, hủy phiếu (hoàn điểm)
@MainActor
struct VoucherView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let redemptionId: Int
    @State private var r: Redemption?
    @State private var confirmCancel = false

    var body: some View {
        ScrollView {
            if let r {
                VStack(spacing: 14) {
                    Text("\(r.quantity ?? 0) × \(r.giftName ?? "")").font(.title3.bold()).foregroundStyle(Theme.ink).multilineTextAlignment(.center)
                    VoucherStatus(r: r)
                    if r.status == "PENDING", let code = r.code {
                        QRCodeView(text: code).frame(width: 200, height: 200)
                            .padding(12).background(Color.white, in: RoundedRectangle(cornerRadius: 16))
                        Text(code).font(.system(.title3, design: .monospaced).bold())
                        Text("Đưa mã này cho nhân viên để nhận quà").foregroundStyle(Theme.muted)
                        if let e = r.expiresAt { Text("Hạn nhận: \(Fmt.dateTime(e))").font(.caption).foregroundStyle(Theme.warning) }
                    } else if r.status == "DONE" {
                        Image(systemName: "checkmark.seal.fill").font(.system(size: 60)).foregroundStyle(Theme.success)
                        Text("Đã nhận quà \(Fmt.dateTime(r.receivedAt))").foregroundStyle(Theme.muted)
                    }
                    LineCard {
                        info("Điểm đã dùng", "\(Fmt.num(r.points)) điểm")
                        info("Ngày đổi", Fmt.dateTime(r.createdAt))
                    }
                    if r.status == "PENDING" {
                        Button("Hủy phiếu và hoàn \(Fmt.num(r.points)) điểm", role: .destructive) { confirmCancel = true }
                    }
                }
                .padding(20)
            } else {
                ProgressView().padding(40)
            }
        }
        .screenBackground()
        .navigationTitle("Phiếu quà")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
        .alert("Hủy phiếu quà?", isPresented: $confirmCancel) {
            Button("Hủy phiếu", role: .destructive) { cancel() }
            Button("Giữ lại", role: .cancel) {}
        } message: { Text("Bạn sẽ được hoàn \(Fmt.num(r?.points)) điểm.") }
    }

    private func load() async { r = ((try? await Repo.redemptions()) ?? []).first { $0.id == redemptionId } }

    private func cancel() {
        Task {
            do {
                try await Repo.cancelRedemption(redemptionId)
                _ = try? await state.refreshAccount()
                state.show("Đã hủy phiếu và hoàn điểm")
                await load()
            } catch { state.show(error.localizedDescription) }
        }
    }

    private func info(_ k: String, _ v: String) -> some View {
        HStack { Text(k).foregroundStyle(Theme.muted); Spacer(); Text(v).foregroundStyle(Theme.ink) }.font(.subheadline)
    }
}

/// Đơn hàng đã mua tại shop
@MainActor
struct OrdersView: View {
    @State private var orders: [OrderSummary] = []
    @State private var lines: [Int: [OrderLine]] = [:]
    @State private var open: Set<Int> = []
    @State private var loaded = false

    var body: some View {
        List {
            if loaded && orders.isEmpty { Text("Chưa có đơn hàng nào (cần xác minh tài khoản tại shop)").foregroundStyle(Theme.muted) }
            ForEach(orders) { o in
                VStack(alignment: .leading, spacing: 6) {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(o.code ?? "").font(.subheadline.bold())
                            Text("\(Fmt.dateTime(o.createdAt)) • \(o.paymentMethod ?? "")").font(.caption).foregroundStyle(Theme.muted)
                        }
                        Spacer()
                        VStack(alignment: .trailing, spacing: 2) {
                            Text(Fmt.vnd(o.total)).font(.subheadline.bold()).foregroundStyle(o.status == "CANCELLED" ? Theme.muted : Theme.accent)
                            if o.status == "CANCELLED" { Text("Đã hủy").font(.caption2).foregroundStyle(Theme.danger) }
                            else if (o.pointsEarned ?? 0) > 0 { Text("+\(o.pointsEarned!) điểm").font(.caption2).foregroundStyle(Theme.success) }
                        }
                    }
                    if open.contains(o.id) {
                        if let ls = lines[o.id] {
                            if ls.isEmpty { Text("Không có chi tiết").font(.caption).foregroundStyle(Theme.muted) }
                            ForEach(ls, id: \.self) { l in
                                HStack {
                                    Text("\(l.quantity ?? 0) × \(l.productName ?? "")").font(.caption)
                                    Spacer()
                                    Text(Fmt.vnd((l.unitPrice ?? 0) * (l.quantity ?? 0))).font(.caption)
                                }
                            }
                            if (o.pointsUsed ?? 0) > 0 { Text("Đã dùng \(o.pointsUsed!) điểm").font(.caption2).foregroundStyle(Theme.muted) }
                        } else { ProgressView() }
                    }
                }
                .contentShape(Rectangle())
                .onTapGesture { toggle(o.id) }
            }
        }
        .navigationTitle("Đơn hàng đã mua")
        .refreshable { orders = (try? await Repo.orders()) ?? [] }
        .task { orders = (try? await Repo.orders()) ?? []; loaded = true }
    }

    private func toggle(_ id: Int) {
        if open.contains(id) { open.remove(id); return }
        open.insert(id)
        if lines[id] == nil { Task { lines[id] = (try? await Repo.orderLines(id)) ?? [] } }
    }
}
