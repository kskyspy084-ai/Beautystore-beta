import SwiftUI

/// Tổng quan: doanh thu, cảnh báo, việc cần chú ý, đơn gần đây
@MainActor
struct DashboardView: View {
    @EnvironmentObject var state: AppState
    @State private var today: ReportSummary?
    @State private var month: ReportSummary?
    @State private var expiring: [ExpiringBatch] = []
    @State private var low: [Product] = []
    @State private var lowCount = 0
    @State private var outCount = 0
    @State private var recent: [Order] = []
    @State private var openRes = 0
    @State private var soldOut = 0
    @State private var loaded = false
    @State private var error: String?

    private func load() async {
        let t0 = Fmt.dayStart(), t1 = t0 + Fmt.dayMs - 1
        let m0 = Fmt.monthStart(), m1 = Fmt.nowMs
        do {
            async let a = Repo.summary(from: t0, to: t1)
            async let b = Repo.summary(from: m0, to: m1)
            async let c = Repo.expiring(until: t0 + state.settings.expiryWarningDays * Fmt.dayMs)
            async let d = Repo.stockAlerts()
            async let e = Repo.recentOrders()
            today = try await a; month = try await b
            expiring = (try? await c) ?? []
            if let s = try? await d { low = Array(s.low.prefix(8)); lowCount = s.low.count; outCount = s.outCount } else { low = []; lowCount = 0; outCount = 0 }
            recent = (try? await e) ?? []
            error = nil
        } catch { self.error = error.localizedDescription }
        openRes = await Repo.openReservationsCount()
        soldOut = state.can("deals") ? await Repo.soldOutDealsCount() : 0
        loaded = true
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text("Xin chào, \(state.user?.name ?? "") 👋").font(.title2.bold()).foregroundStyle(Theme.ink)
                if let error { LineCard { Label(error, systemImage: "exclamationmark.triangle").foregroundStyle(Theme.danger) } }
                if openRes > 0 {
                    alert("\(openRes) đơn giữ hàng cần xử lý", "Khách giữ hàng / đặt hàng từ app. Bấm để nhận đơn hoặc xác nhận thanh toán.", Theme.accent)
                        .onTapGesture { state.push(.reservations) }
                }
                if soldOut > 0 { alert("\(soldOut) ưu đãi đã bán hết suất", "Tiếp tục (thêm suất) hay dừng chương trình?", Theme.danger).onTapGesture { state.push(.deals) } }

                let revenue = today?.revenue?.value ?? 0, cost = today?.cost?.value ?? 0
                VStack(alignment: .leading, spacing: 6) {
                    Text("Doanh thu hôm nay").font(.caption).foregroundStyle(.white.opacity(0.85))
                    Text(Fmt.vnd(revenue)).font(.system(size: 30, weight: .bold)).foregroundStyle(.white)
                    Text("\(today?.orderCount?.value ?? 0) đơn" + (state.can("cost") ? " • Lãi \(Fmt.vnd(revenue - cost))" : ""))
                        .font(.subheadline).foregroundStyle(.white.opacity(0.9))
                }
                .padding(18).frame(maxWidth: .infinity, alignment: .leading)
                .background(LinearGradient(colors: [Theme.accent, Color(hex: 0xE0457B)], startPoint: .topLeading, endPoint: .bottomTrailing),
                            in: RoundedRectangle(cornerRadius: 20))

                let expired = expiring.filter { ($0.expiryDate ?? 0) < Fmt.dayStart() }.count
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                    stat("Doanh thu tháng", Fmt.vnd(month?.revenue?.value), "\(month?.orderCount?.value ?? 0) đơn")
                    stat("Lô sắp hết hạn", Fmt.num(expiring.count - expired), expired > 0 ? "Đã hết hạn: \(expired)" : "trong \(state.settings.expiryWarningDays) ngày",
                         warn: expired > 0)
                    stat("Sắp hết hàng", Fmt.num(lowCount), "Hết hàng: \(Fmt.num(outCount))", warn: lowCount > 0)
                    Button { state.tab = .pos } label: { stat("Bán hàng", "Mở quầy", "bấm để bán") }.buttonStyle(.plain)
                }

                if !expiring.isEmpty || !low.isEmpty {
                    LineCard {
                        Text("Cần chú ý").font(.headline)
                        ForEach(expiring.prefix(6)) { b in
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text((b.productName ?? "") + ((b.variant ?? "").isEmpty ? "" : " (\(b.variant!))")).font(.subheadline).lineLimit(1)
                                    Text("Lô \(b.lotNumber?.isEmpty == false ? b.lotNumber! : "-") • còn \(b.quantity ?? 0)").font(.caption).foregroundStyle(Theme.muted)
                                }
                                Spacer()
                                let isExpired = (b.expiryDate ?? 0) < Fmt.dayStart()
                                StatusTag(text: "HSD \(Fmt.date(b.expiryDate))", fg: isExpired ? Theme.danger : Theme.warning, bg: isExpired ? Theme.accentSoft : Theme.warningBg)
                            }
                        }
                        ForEach(low) { p in
                            HStack {
                                Text(p.displayName).font(.subheadline).lineLimit(1)
                                Spacer()
                                StatusTag(text: "Còn \(p.stock ?? 0)", fg: Theme.warning, bg: Theme.warningBg)
                            }
                        }
                    }
                } else if loaded {
                    LineCard { Text("Không có gì cần chú ý 🎉").foregroundStyle(Theme.muted) }
                }

                if !recent.isEmpty {
                    LineCard {
                        Text("Đơn gần đây").font(.headline)
                        ForEach(recent) { o in
                            NavigationLink(value: Route.orderDetail(o.id)) {
                                HStack {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(o.code ?? "").font(.subheadline.bold()).foregroundStyle(Theme.ink)
                                        Text("\(Fmt.dateTime(o.createdAt)) • \(o.customerName ?? "Khách lẻ")").font(.caption).foregroundStyle(Theme.muted)
                                    }
                                    Spacer()
                                    VStack(alignment: .trailing) {
                                        Text(Fmt.vnd(o.total)).font(.subheadline.bold()).foregroundStyle(o.cancelled ? Theme.muted : Theme.accent)
                                        if o.cancelled { Text("Đã hủy").font(.caption2).foregroundStyle(Theme.danger) }
                                    }
                                }
                            }.buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(16)
        }
        .screenBackground()
        .navigationTitle(state.settings.storeName.isEmpty ? "Tổng quan" : state.settings.storeName)
        .navigationBarTitleDisplayMode(.inline)
        .refreshable { await load() }
        .task { await load() }
    }

    private func stat(_ label: String, _ value: String, _ sub: String, warn: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label).font(.caption).foregroundStyle(Theme.muted)
            Text(value).font(.headline).foregroundStyle(warn ? Theme.danger : Theme.ink).lineLimit(1).minimumScaleFactor(0.7)
            Text(sub).font(.caption2).foregroundStyle(warn ? Theme.danger : Theme.muted)
        }
        .padding(12).frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.white, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Theme.line))
    }

    private func alert(_ title: String, _ sub: String, _ color: Color) -> some View {
        HStack(spacing: 10) {
            Image(systemName: "bell.badge.fill").foregroundStyle(color)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.subheadline.bold()).foregroundStyle(Theme.ink)
                Text(sub).font(.caption).foregroundStyle(Theme.muted)
            }
            Spacer()
        }
        .padding(12).background(color.opacity(0.08), in: RoundedRectangle(cornerRadius: 14))
    }
}
