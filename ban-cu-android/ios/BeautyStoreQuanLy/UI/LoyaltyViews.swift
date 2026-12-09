import SwiftUI

/// Tích điểm: Tổng quan, Cấu hình, Hạng, Khuyến mại điểm, Quà tặng, Lịch sử
@MainActor
struct LoyaltyView: View {
    @EnvironmentObject var state: AppState
    @State private var tab = "overview"
    private let tabs = [("overview", "Tổng quan"), ("config", "Cấu hình"), ("tiers", "Hạng"), ("promos", "Khuyến mại"), ("gifts", "Quà tặng"), ("history", "Lịch sử")]
    var body: some View {
        VStack(spacing: 0) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack { ForEach(tabs, id: \.0) { k, l in Chip(title: l, on: tab == k) { tab = k } } }.padding(.horizontal, 16).padding(.vertical, 8)
            }
            Group {
                switch tab {
                case "config": LoyaltyConfigTab()
                case "tiers": TiersTab()
                case "promos": PromosTab()
                case "gifts": GiftsTab()
                case "history": PointHistoryTab()
                default: LoyaltyOverviewTab()
                }
            }
        }
        .screenBackground()
        .navigationTitle("Tích điểm").navigationBarTitleDisplayMode(.inline)
    }
}

@MainActor
struct LoyaltyOverviewTab: View {
    @State private var o: LoyaltyOverview?
    var body: some View {
        List {
            if let o {
                Section {
                    KV(k: "Điểm đang lưu hành", v: Fmt.num(o.circulating)); KV(k: "Khách có điểm", v: Fmt.num(o.withPoints))
                    KV(k: "Tích 30 ngày qua", v: "+" + Fmt.num(o.earned30), color: Theme.success); KV(k: "Dùng 30 ngày qua", v: "-" + Fmt.num(o.used30), color: Theme.danger)
                    KV(k: "Khuyến mại điểm đang chạy", v: Fmt.num(o.runningPromotions)); KV(k: "Khách sắp lên hạng", v: Fmt.num(o.nearNext))
                }
                Section("Khách theo hạng") {
                    ForEach(o.tiers ?? [], id: \.self) { t in
                        HStack { Circle().fill(Color(hexString: t.color)).frame(width: 10, height: 10); Text(t.name ?? ""); Spacer()
                            Text("\(Fmt.num(t.count)) khách").foregroundStyle(Theme.muted) }
                    }
                }
            } else { ProgressView() }
        }
        .task { o = try? await Repo.loyaltyOverview() }
        .refreshable { o = try? await Repo.loyaltyOverview() }
    }
}

@MainActor
struct LoyaltyConfigTab: View {
    @EnvironmentObject var state: AppState
    @State private var c = LoyaltyConfig()
    var body: some View {
        Form {
            Toggle("Bật tích điểm", isOn: $c.enabled)
            MoneyField(title: "Chi tiêu ra 1 điểm", value: $c.earnStep)
            MoneyField(title: "Giá trị 1 điểm khi dùng", value: $c.pointValue)
            IntField(title: "Dùng tối thiểu (điểm)", value: $c.minRedeemPoints)
            Stepper("Trả bằng điểm tối đa \(c.maxRedeemPercent)% đơn", value: $c.maxRedeemPercent, in: 1...100, step: 5)
            Picker("Hạng tính theo chi tiêu", selection: $c.tierMonths) {
                Text("Toàn thời gian").tag(0); Text("6 tháng gần nhất").tag(6); Text("12 tháng gần nhất").tag(12); Text("24 tháng gần nhất").tag(24)
            }
            Text("Điểm cộng = Khách cần trả × hệ số hạng × hệ số khuyến mại ÷ \(Fmt.vnd(c.earnStep)) (làm tròn xuống) + điểm thưởng").font(.caption).foregroundStyle(Theme.muted)
            PrimaryButton(title: "Lưu cấu hình", enabled: state.can("loyalty")) {
                Task {
                    do {
                        try await Repo.saveSetting("loyalty", ["enabled": c.enabled, "earnStep": max(1000, c.earnStep), "pointValue": max(1, c.pointValue),
                                                               "minRedeemPoints": c.minRedeemPoints, "maxRedeemPercent": c.maxRedeemPercent, "tierMonths": c.tierMonths] as [String: Any])
                        await state.reloadSettings(); state.show("Đã lưu cấu hình tích điểm")
                    } catch { state.show(error.localizedDescription) }
                }
            }.listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
        }
        .onAppear { c = state.settings.loyalty }
    }
}

@MainActor
struct TiersTab: View {
    @EnvironmentObject var state: AppState
    @State private var items: [Tier] = []
    @State private var editing: Tier?
    @State private var creating = false
    private func load() async { items = (try? await Repo.tiers()) ?? [] }
    var body: some View {
        List {
            ForEach(items) { t in
                Button { editing = t } label: {
                    HStack { Circle().fill(Color(hexString: t.color)).frame(width: 14, height: 14)
                        VStack(alignment: .leading) { Text(t.name ?? "").foregroundStyle(Theme.ink).bold()
                            Text("Chi tiêu từ \(Fmt.vnd(t.minSpend)) • nhân điểm x\(String(format: "%g", t.multiplier ?? 1))").font(.caption).foregroundStyle(Theme.muted) } }
                }
                .swipeActions { if state.can("loyalty") { Button("Xóa", role: .destructive) { Task { try? await Repo.delete("loyalty_tiers", id: t.id); await load() } } } }
            }
        }
        .toolbar { if state.can("loyalty") { ToolbarItem(placement: .navigationBarTrailing) { Button { creating = true } label: { Image(systemName: "plus") } } } }
        .task { await load() }
        .sheet(item: $editing) { t in TierForm(tier: t) { Task { await load() } } }
        .sheet(isPresented: $creating) { TierForm(tier: nil) { Task { await load() } } }
    }
}

@MainActor
struct TierForm: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let tier: Tier?
    let onSaved: () -> Void
    @State private var name = ""
    @State private var minSpend = 0
    @State private var mult = 1.0
    @State private var color = "#B5174F"
    var body: some View {
        NavigationStack {
            Form {
                TextField("Tên hạng", text: $name)
                MoneyField(title: "Chi tiêu từ", value: $minSpend)
                Stepper("Nhân điểm x\(String(format: "%g", mult))", value: $mult, in: 1...5, step: 0.1)
                TextField("Màu (#RRGGBB)", text: $color).textInputAutocapitalization(.characters)
                HStack { Text("Xem trước"); Spacer(); Circle().fill(Color(hexString: color)).frame(width: 20, height: 20) }
            }
            .navigationTitle(tier == nil ? "Thêm hạng" : "Sửa hạng").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Lưu") {
                        let row: [String: Any] = ["name": name.trimmingCharacters(in: .whitespaces), "min_spend": minSpend, "multiplier": (mult * 10).rounded() / 10, "color": color]
                        Task { do { if let t = tier { try await Repo.update("loyalty_tiers", id: t.id, row) } else { let _: Tier = try await Repo.insert("loyalty_tiers", row) }
                                    onSaved(); dismiss() } catch { state.show(error.localizedDescription) } }
                    }.disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
            .onAppear { if let t = tier { name = t.name ?? ""; minSpend = t.minSpend ?? 0; mult = t.multiplier ?? 1; color = t.color ?? "#B5174F" } }
        }
    }
}

@MainActor
struct PromosTab: View {
    @EnvironmentObject var state: AppState
    @State private var items: [Promotion] = []
    @State private var editing: Promotion?
    @State private var creating = false
    private func load() async { items = (try? await Repo.promotions()) ?? [] }
    var body: some View {
        List {
            ForEach(items) { p in
                let running = (p.active ?? false) && Fmt.nowMs >= (p.startAt ?? 0) && Fmt.nowMs <= (p.endAt ?? 0)
                Button { editing = p } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        HStack { Text(p.name ?? "").bold().foregroundStyle(Theme.ink); if running { StatusTag(text: "Đang chạy", fg: Theme.success, bg: Theme.successBg) } }
                        Text(["x\(String(format: "%g", p.multiplier ?? 1)) điểm", (p.bonusPoints ?? 0) > 0 ? "+\(p.bonusPoints!) điểm" : nil,
                              (p.minOrder ?? 0) > 0 ? "đơn từ \(Fmt.vnd(p.minOrder))" : nil].compactMap { $0 }.joined(separator: " • ")).font(.caption)
                        Text("\(Fmt.date(p.startAt)) → \(Fmt.date(p.endAt))").font(.caption2).foregroundStyle(Theme.muted)
                    }
                }
                .swipeActions { if state.can("loyalty") { Button("Xóa", role: .destructive) { Task { try? await Repo.delete("promotions", id: p.id); await load() } } } }
            }
        }
        .toolbar { if state.can("loyalty") { ToolbarItem(placement: .navigationBarTrailing) { Button { creating = true } label: { Image(systemName: "plus") } } } }
        .task { await load() }
        .sheet(item: $editing) { p in PromoForm(promo: p) { Task { await load() } } }
        .sheet(isPresented: $creating) { PromoForm(promo: nil) { Task { await load() } } }
    }
}

@MainActor
struct PromoForm: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let promo: Promotion?
    let onSaved: () -> Void
    @State private var name = ""
    @State private var mult = 2.0
    @State private var bonus = 0
    @State private var minOrder = 0
    @State private var start = Fmt.dayStart()
    @State private var end = Fmt.dayStart() + 6 * Fmt.dayMs
    @State private var active = true
    @State private var note = ""
    var body: some View {
        NavigationStack {
            Form {
                TextField("Tên chương trình", text: $name)
                Stepper("Nhân điểm x\(String(format: "%g", mult))", value: $mult, in: 1...10, step: 0.5)
                IntField(title: "Thưởng thêm (điểm)", value: $bonus)
                MoneyField(title: "Đơn tối thiểu", value: $minOrder)
                DatePicker("Từ ngày", selection: day($start), displayedComponents: .date)
                DatePicker("Đến hết ngày", selection: day($end), displayedComponents: .date)
                Toggle("Đang bật", isOn: $active)
                TextField("Ghi chú", text: $note)
            }
            .environment(\.locale, Locale(identifier: "vi_VN"))
            .navigationTitle(promo == nil ? "Thêm khuyến mại điểm" : "Sửa khuyến mại").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Lưu") {
                        guard end >= start else { state.show("Ngày kết thúc phải sau ngày bắt đầu"); return }
                        let row: [String: Any] = ["name": name.trimmingCharacters(in: .whitespaces), "multiplier": mult, "bonus_points": bonus, "min_order": minOrder,
                                                  "start_at": start, "end_at": end + Fmt.dayMs - 1, "active": active, "note": note]
                        Task { do { if let p = promo { try await Repo.update("promotions", id: p.id, row) } else { let _: Promotion = try await Repo.insert("promotions", row) }
                                    onSaved(); dismiss() } catch { state.show(error.localizedDescription) } }
                    }.disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
            .onAppear {
                guard let p = promo else { return }
                name = p.name ?? ""; mult = p.multiplier ?? 1; bonus = p.bonusPoints ?? 0; minOrder = p.minOrder ?? 0; active = p.active ?? true; note = p.note ?? ""
                start = Fmt.dayStart(Date(timeIntervalSince1970: Double(p.startAt ?? Fmt.nowMs) / 1000)); end = Fmt.dayStart(Date(timeIntervalSince1970: Double(p.endAt ?? Fmt.nowMs) / 1000))
            }
        }
    }
    private func day(_ b: Binding<Int>) -> Binding<Date> { Binding(get: { Date(timeIntervalSince1970: Double(b.wrappedValue) / 1000) }, set: { b.wrappedValue = Fmt.dayStart($0) }) }
}

@MainActor
struct GiftsTab: View {
    @EnvironmentObject var state: AppState
    @State private var gifts: [Gift] = []
    @State private var redemptions: [Redemption] = []
    @State private var editing: Gift?
    @State private var creating = false
    private func load() async { gifts = (try? await Repo.gifts()) ?? []; redemptions = (try? await Repo.redemptions()) ?? [] }
    var body: some View {
        List {
            Section("Quà tặng") {
                ForEach(gifts) { g in
                    Button { editing = g } label: {
                        HStack { VStack(alignment: .leading) { Text(g.name ?? "").foregroundStyle(Theme.ink)
                            Text("\(Fmt.num(g.cost)) điểm • " + ((g.unlimited ?? false) ? "không giới hạn" : "còn \(g.stock ?? 0)")).font(.caption).foregroundStyle(Theme.muted) }
                            Spacer(); if !(g.active ?? true) { Text("Tắt").font(.caption).foregroundStyle(Theme.muted) } }
                    }
                }
            }
            Section("Phiếu đổi quà gần đây") {
                ForEach(redemptions) { r in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("\(r.quantity ?? 0) × \(r.giftName ?? "")").font(.subheadline)
                            Text("\(r.customerName ?? "") • \(Fmt.dateTime(r.createdAt))" + ((r.code ?? "").isEmpty ? "" : " • \(r.code!)")).font(.caption).foregroundStyle(Theme.muted)
                        }
                        Spacer()
                        StatusTag(text: r.statusLabel, fg: r.status == "PENDING" ? Theme.warning : Theme.muted, bg: r.status == "PENDING" ? Theme.warningBg : Theme.line)
                    }
                    .swipeActions {
                        if state.can("loyalty") && (r.status == "PENDING" || r.status == "DONE") {
                            Button("Hủy, hoàn điểm", role: .destructive) { Task { do { try await Repo.rpcVoid("cancel_redemption", ["p_id": r.id]); state.show("Đã hủy và hoàn điểm"); await load() } catch { state.show(error.localizedDescription) } } }
                        }
                    }
                }
            }
        }
        .toolbar { if state.can("loyalty") { ToolbarItem(placement: .navigationBarTrailing) { Button { creating = true } label: { Image(systemName: "plus") } } } }
        .task { await load() }
        .refreshable { await load() }
        .sheet(item: $editing) { g in GiftForm(gift: g) { Task { await load() } } }
        .sheet(isPresented: $creating) { GiftForm(gift: nil) { Task { await load() } } }
    }
}

@MainActor
struct GiftForm: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let gift: Gift?
    let onSaved: () -> Void
    @State private var name = ""
    @State private var desc = ""
    @State private var cost = 100
    @State private var unlimited = false
    @State private var stock = 10
    @State private var active = true
    var body: some View {
        NavigationStack {
            Form {
                TextField("Tên quà", text: $name)
                TextField("Mô tả", text: $desc, axis: .vertical)
                IntField(title: "Số điểm cần", value: $cost)
                Toggle("Không giới hạn số lượng", isOn: $unlimited)
                if !unlimited { IntField(title: "Số lượng còn", value: $stock) }
                Toggle("Đang cho đổi", isOn: $active)
            }
            .navigationTitle(gift == nil ? "Thêm quà" : "Sửa quà").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Lưu") {
                        let row: [String: Any] = ["name": name.trimmingCharacters(in: .whitespaces), "description": desc, "points_cost": max(1, cost), "unlimited": unlimited, "stock": stock, "active": active]
                        Task { do { if let g = gift { try await Repo.update("gifts", id: g.id, row) } else { let _: Gift = try await Repo.insert("gifts", row) }
                                    onSaved(); dismiss() } catch { state.show(error.localizedDescription) } }
                    }.disabled(name.trimmingCharacters(in: .whitespaces).isEmpty || !state.can("loyalty"))
                }
            }
            .onAppear { if let g = gift { name = g.name ?? ""; desc = g.description ?? ""; cost = g.cost; unlimited = g.unlimited ?? false; stock = g.stock ?? 0; active = g.active ?? true } }
        }
    }
}

@MainActor
struct PointHistoryTab: View {
    @State private var type = ""
    @State private var search = ""
    @State private var items: [PointTx] = []
    private func load() async { items = (try? await Repo.pointHistory(type: type, search: search)) ?? [] }
    var body: some View {
        List {
            Section {
                Picker("Loại", selection: $type) { Text("Tất cả").tag(""); ForEach(TX_TYPES, id: \.0) { Text($0.1).tag($0.0) } }
                TextField("Tìm tên khách / ghi chú", text: $search).onSubmit { Task { await load() } }
            }
            ForEach(items) { t in PointTxRow(t: t, showCustomer: true) }
        }
        .task(id: type) { await load() }
        .refreshable { await load() }
    }
}
