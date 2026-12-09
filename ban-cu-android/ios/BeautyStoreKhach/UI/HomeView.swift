import SwiftUI
import WebKit

/// Trang chủ: thẻ thành viên, thông báo, hàng giảm giá, sản phẩm mới
@MainActor
struct HomeView: View {
    @EnvironmentObject var state: AppState
    @State private var deals: [DealItem] = []
    @State private var newest: [CatalogItem] = []
    @State private var best: [CatalogItem] = []
    @State private var notices: [Notice] = []
    @State private var groups: [CategoryItem] = []
    @State private var hasGifts = false
    @State private var showingQR = false
    @State private var showingGame = false

    private func load() async {
        async let d = Repo.deals()
        async let n = Repo.catalog(newest: true, limit: 12)
        async let p = Repo.posts()
        async let pr = Repo.promotions()
        async let cg = Repo.categories()
        async let bs = Repo.bestSellers(limit: 12)
        async let gf = Repo.gifts()
        deals = (try? await d) ?? []
        newest = ((try? await n) ?? []).filter { $0.available }
        let posts = ((try? await p) ?? []).filter { ($0.personal ?? false) || $0.kind == "BANNER" }
        let now = Fmt.nowMs
        let promos = ((try? await pr) ?? []).filter { now >= ($0.startAt ?? 0) && now <= ($0.endAt ?? 0) }
        notices = posts.map { Notice(label: ($0.personal ?? false) ? "DÀNH RIÊNG CHO BẠN" : "ĐANG DIỄN RA",
                                     title: $0.title ?? "", body: String(($0.body ?? "").prefix(120)),
                                     badge: ($0.personal ?? false) ? "🎁" : "Mới", personal: $0.personal ?? false) }
            + promos.map { Notice(label: "ĐANG DIỄN RA", title: $0.name ?? "", body: promoText($0),
                                  badge: ($0.multiplier ?? 1) > 1 ? "x" + Fmt.mult($0.multiplier) : "+\($0.bonusPoints ?? 0)", personal: false) }
        groups = CategoryTree((try? await cg) ?? []).groups
        best = await bs
        hasGifts = !(((try? await gf) ?? []).isEmpty)
        _ = try? await state.refreshAccount()
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                Text("Xin chào, \(state.account?.displayName.isEmpty == false ? state.account!.displayName : "bạn") 👋")
                    .font(.title2.bold()).foregroundStyle(Theme.ink)
                MemberCard()
                if !notices.isEmpty { NoticeCarousel(items: notices) { state.tab = .offers } }
                HStack(spacing: 10) {
                    // Chưa có quà để đổi thì không hiện ô Đổi quà / Quà của tôi (tránh màn hình trống)
                    if hasGifts {
                        QuickTile(icon: "gift", title: "Đổi quà") { state.push(.gifts) }
                        QuickTile(icon: "ticket", title: "Quà của tôi") { state.push(.vouchers) }
                    } else {
                        QuickTile(icon: "qrcode", title: "Thẻ của tôi") { showingQR = true }
                    }
                    QuickTile(icon: "bag", title: "Giữ hàng") { state.push(.reservations) }
                    QuickTile(icon: "receipt", title: "Đơn hàng") { state.push(.orders) }
                }
                // Mini game Tiến lên (trang web /game): chơi với máy hoặc với khách hàng khác
                Button { showingGame = true } label: {
                    HStack(spacing: 12) {
                        Text("🃏").font(.largeTitle)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Mini game Tiến lên").font(.subheadline.bold()).foregroundStyle(Theme.ink)
                            Text("Chơi với máy hoặc mời bạn bè • bảng xếp hạng tuần").font(.caption).foregroundStyle(Theme.muted)
                        }
                        Spacer()
                        Text("Chơi ›").font(.subheadline.bold()).foregroundStyle(Theme.accent)
                    }
                    .padding(14).background(Theme.accentSoft, in: RoundedRectangle(cornerRadius: 16))
                }
                if !groups.isEmpty {
                    SectionHeader(title: "Danh mục") { state.tab = .catalog }
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(alignment: .top, spacing: 14) {
                            ForEach(groups) { g in
                                Button { state.catalogGroup = g.id; state.tab = .catalog } label: {
                                    VStack(spacing: 6) {
                                        Text((g.icon ?? "").isEmpty ? String((g.name ?? "?").prefix(1)) : (g.icon ?? ""))
                                            .font(.title2).frame(width: 58, height: 58).background(Theme.accentSoft, in: Circle())
                                        Text(g.name ?? "").font(.caption2).foregroundStyle(Theme.ink).multilineTextAlignment(.center).lineLimit(2)
                                    }.frame(width: 72)
                                }.buttonStyle(.plain)
                            }
                        }
                    }
                }
                if !deals.isEmpty {
                    SectionHeader(title: "Đang giảm giá") { state.tab = .offers }
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 12) { ForEach(deals.prefix(12)) { d in DealTile(deal: d) } }
                    }
                }
                if !best.isEmpty {
                    SectionHeader(title: "🔥 Bán chạy") { state.tab = .catalog }
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(alignment: .top, spacing: 12) { ForEach(Array(best.enumerated()), id: \.element.id) { i, p in HomeTile(p: p, rank: i + 1) } }
                    }
                }
                if !newest.isEmpty {
                    SectionHeader(title: "✨ Sản phẩm mới về") { state.tab = .catalog }
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(alignment: .top, spacing: 12) { ForEach(newest) { p in HomeTile(p: p, rank: nil) } }
                    }
                }
            }
            .padding(16)
        }
        .screenBackground()
        .navigationTitle(state.store.name.isEmpty ? "BeautyStore" : state.store.name)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            // Mở nhanh mã QR thẻ thành viên tại quầy
            ToolbarItem(placement: .navigationBarLeading) {
                Button { showingQR = true } label: { Image(systemName: "qrcode").font(.title3) }.accessibilityLabel("Mã thẻ thành viên")
            }
            ToolbarItem(placement: .navigationBarTrailing) {
                Button { state.push(.chat) } label: { Image(systemName: "bubble.left.and.bubble.right").font(.title3) }.accessibilityLabel("Hỏi shop")
            }
        }
        .sheet(isPresented: $showingQR) { MemberQRSheet() }
        .fullScreenCover(isPresented: $showingGame) { GameScreenView() }
        .refreshable { await load() }
        .task { await load() }
    }
}

/// Mã QR thẻ thành viên cỡ lớn (đưa nhân viên quét khi thanh toán)
@MainActor
struct MemberQRSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                if let a = state.account, a.isLinked {
                    Text(a.displayName).font(.title3.bold()).foregroundStyle(Theme.ink)
                    QRCodeView(text: "BSC:" + a.memberPhone).frame(width: 240, height: 240)
                        .padding(12).background(Color.white, in: RoundedRectangle(cornerRadius: 16))
                    Text(a.memberPhone).font(.headline.monospacedDigit())
                    Text("\(Fmt.num(a.points)) điểm").font(.title2.bold()).foregroundStyle(Theme.accent)
                    Text("Đưa mã này cho nhân viên khi thanh toán để tích điểm").font(.subheadline).foregroundStyle(Theme.muted).multilineTextAlignment(.center)
                } else {
                    Image(systemName: "person.badge.shield.checkmark").font(.system(size: 48)).foregroundStyle(Theme.accent)
                    Text("Tài khoản chưa xác minh").font(.title3.bold())
                    Text("Đưa mã xác minh cho nhân viên lần tới mua hàng để nhận thẻ thành viên và tích điểm.")
                        .font(.subheadline).foregroundStyle(Theme.muted).multilineTextAlignment(.center)
                    PrimaryButton(title: "Mở mã xác minh") { dismiss(); state.push(.verify) }
                }
            }
            .padding(24)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .screenBackground()
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Đóng") { dismiss() } } }
        }
        .presentationDetents([.medium, .large])
    }
}

/// Một nội dung trong ô thông báo
struct Notice: Identifiable { let id = UUID(); let label: String; let title: String; let body: String; let badge: String; let personal: Bool }

func promoText(_ p: PromotionItem) -> String {
    var parts: [String] = []
    if (p.multiplier ?? 1) > 1 { parts.append("Nhân \(Fmt.mult(p.multiplier)) điểm") }
    if (p.bonusPoints ?? 0) > 0 { parts.append("Thưởng +\(p.bonusPoints!) điểm") }
    if (p.minOrder ?? 0) > 0 { parts.append("đơn từ \(Fmt.vnd(p.minOrder))") }
    return parts.joined(separator: ", ") + " • đến \(Fmt.date(p.endAt))"
}

/// Ô thông báo tự chuyển mỗi 5 giây (bài riêng + banner chung + khuyến mại tích điểm)
@MainActor
struct NoticeCarousel: View {
    let items: [Notice]
    let onTap: () -> Void
    @State private var page = 0
    private let timer = Timer.publish(every: 5, on: .main, in: .common).autoconnect()

    var body: some View {
        VStack(spacing: 8) {
            TabView(selection: $page) {
                ForEach(Array(items.enumerated()), id: \.offset) { i, n in
                    HStack(spacing: 12) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(n.label).font(.caption2.bold()).foregroundStyle(Theme.accent)
                            Text(n.title).font(.headline).lineLimit(1).foregroundStyle(Theme.ink)
                            Text(n.body).font(.caption).foregroundStyle(Theme.muted).lineLimit(2)
                        }
                        Spacer(minLength: 0)
                        Text(n.badge).font(.headline.weight(.heavy)).foregroundStyle(Theme.accent)
                            .frame(width: 64, height: 64)
                            .background(n.personal ? Color.white : Theme.accentSoft, in: RoundedRectangle(cornerRadius: 14))
                    }
                    .padding(14)
                    .background(n.personal ? Theme.accentSoft.opacity(0.45) : Color.white, in: RoundedRectangle(cornerRadius: 18))
                    .overlay(RoundedRectangle(cornerRadius: 18).stroke(n.personal ? Theme.accent.opacity(0.35) : Theme.line))
                    .padding(.horizontal, 1)
                    .onTapGesture(perform: onTap)
                    .tag(i)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: .never))
            .frame(height: 104)
            if items.count > 1 {
                HStack(spacing: 6) {
                    ForEach(items.indices, id: \.self) { i in
                        Capsule().fill(i == page ? Theme.accent : Theme.line).frame(width: i == page ? 18 : 6, height: 6)
                    }
                }
            }
        }
        .onReceive(timer) { _ in
            guard items.count > 1 else { return }
            withAnimation { page = (page + 1) % items.count }
        }
    }
}

/// Thẻ thành viên ở trang chủ
@MainActor
struct MemberCard: View {
    @EnvironmentObject var state: AppState
    var body: some View {
        let a = state.account
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("THẺ THÀNH VIÊN").font(.caption.bold()).foregroundStyle(.white.opacity(0.8))
                Spacer()
                if let t = a?.tier, a?.isLinked == true {
                    Text(t.name ?? "").font(.caption.bold()).padding(.horizontal, 10).padding(.vertical, 4)
                        .background(Color(hexString: t.color, fallback: Theme.goldBg), in: Capsule()).foregroundStyle(.white)
                }
            }
            if a == nil {
                Text("Đang tải...").foregroundStyle(.white)
            } else if a?.isLinked == true {
                Text("\(Fmt.num(a?.points)) điểm").font(.system(size: 30, weight: .bold)).foregroundStyle(.white)
                Text("≈ \(Fmt.vnd((a?.points ?? 0) * (a?.pointValue ?? 1000)))").font(.subheadline).foregroundStyle(.white.opacity(0.85))
                if let n = a?.nextTier, (a?.toNext ?? 0) > 0 {
                    Text("Còn \(Fmt.vnd(a?.toNext)) để lên \(n.name ?? "")").font(.caption).foregroundStyle(.white.opacity(0.85))
                }
            } else {
                Text("Xác minh tài khoản tại shop").font(.headline).foregroundStyle(.white)
                Text("Đưa mã xác minh cho nhân viên lần tới mua hàng để xem điểm và đổi quà")
                    .font(.caption).foregroundStyle(.white.opacity(0.85))
            }
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(LinearGradient(colors: [Theme.accent, Color(hex: 0xE0457B)], startPoint: .topLeading, endPoint: .bottomTrailing),
                    in: RoundedRectangle(cornerRadius: 22))
        .onTapGesture { if state.account?.isLinked == false { state.push(.verify) } else { state.tab = .member } }
    }
}

@MainActor
struct QuickTile: View {
    let icon: String
    let title: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(spacing: 6) {
                Image(systemName: icon).font(.title3).foregroundStyle(Theme.accent)
                    .frame(width: 46, height: 46).background(Theme.accentSoft, in: RoundedRectangle(cornerRadius: 14))
                Text(title).font(.caption).foregroundStyle(Theme.ink).lineLimit(1)
            }.frame(maxWidth: .infinity)
        }.buttonStyle(.plain)
    }
}

/// Ô hàng giảm giá (trang chủ)
@MainActor
struct DealTile: View {
    let deal: DealItem
    var body: some View {
        NavigationLink(value: Route.product(deal.productId)) {
            VStack(alignment: .leading, spacing: 4) {
                ZStack(alignment: .topLeading) {
                    ProductArt(name: deal.name, imageUrl: deal.imageUrl).frame(width: 150, height: 150)
                    DealBadge(percent: deal.percentOff ?? 0).padding(6)
                }
                Text(deal.productTitle).font(.subheadline).lineLimit(2).foregroundStyle(Theme.ink)
                HStack(spacing: 6) {
                    Text(Fmt.vnd(deal.dealPrice)).font(.subheadline.bold()).foregroundStyle(Theme.danger)
                    Text(Fmt.vnd(deal.salePrice)).font(.caption).strikethrough().foregroundStyle(Theme.muted)
                }
                if let r = deal.remaining { Text("Còn \(r) suất").font(.caption2).foregroundStyle(Theme.warning) }
            }.frame(width: 150, alignment: .leading)
        }.buttonStyle(.plain)
    }
}

/// Thẻ Ưu đãi: hàng khuyến mại / giảm giá / thanh lý, khuyến mại tích điểm, tin từ shop
@MainActor
struct OffersView: View {
    static let kinds: [(String?, String)] = [(nil, "Tất cả"), ("SALE", "Khuyến mại"), ("DISCOUNT", "Giảm giá"), ("CLEARANCE", "Thanh lý")]
    @State private var kind: String? = nil
    @State private var deals: [DealItem] = []
    @State private var promos: [PromotionItem] = []
    @State private var posts: [PostItem] = []
    @State private var expanded: Set<Int> = []

    private func load() async {
        deals = (try? await Repo.deals(kind: kind)) ?? []
        let now = Fmt.nowMs
        promos = ((try? await Repo.promotions()) ?? []).filter { now <= ($0.endAt ?? 0) }
        posts = ((try? await Repo.posts()) ?? []).filter { $0.kind != "BANNER" || ($0.personal ?? false) }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack {
                        ForEach(OffersView.kinds, id: \.1) { k, label in
                            Button { kind = k; Task { await load() } } label: {
                                Text(label).padding(.horizontal, 14).padding(.vertical, 8)
                                    .background(kind == k ? Theme.accentSoft : Color.white, in: Capsule())
                                    .overlay(Capsule().stroke(kind == k ? Theme.accent : Theme.line))
                                    .foregroundStyle(kind == k ? Theme.accent : Theme.ink)
                            }
                        }
                    }
                }
                if deals.isEmpty { EmptyBox(text: "Chưa có ưu đãi nào") }
                ForEach(deals) { d in
                    NavigationLink(value: Route.product(d.productId)) {
                        LineCard {
                            HStack(spacing: 12) {
                                ProductArt(name: d.name, imageUrl: d.imageUrl, corner: 12).frame(width: 84, height: 84)
                                VStack(alignment: .leading, spacing: 4) {
                                    HStack { StatusTag(text: dealKindLabel(d.kind)); DealBadge(percent: d.percentOff ?? 0) }
                                    Text(d.productTitle).font(.subheadline.weight(.semibold)).lineLimit(2).foregroundStyle(Theme.ink)
                                    if let t = d.title, !t.isEmpty { Text(t).font(.caption).foregroundStyle(Theme.danger) }
                                    HStack(spacing: 6) {
                                        Text(Fmt.vnd(d.dealPrice)).font(.subheadline.bold()).foregroundStyle(Theme.danger)
                                        Text(Fmt.vnd(d.salePrice)).font(.caption).strikethrough().foregroundStyle(Theme.muted)
                                    }
                                    Text((d.remaining.map { "Còn \($0) / \(d.quantityLimit ?? $0) suất ưu đãi • " } ?? "") + "đến \(Fmt.date(d.endAt))")
                                        .font(.caption2).foregroundStyle(Theme.muted)
                                }
                            }
                        }
                    }.buttonStyle(.plain)
                }
                if !promos.isEmpty {
                    SectionHeader(title: "Khuyến mại tích điểm")
                    ForEach(promos) { p in
                        LineCard {
                            Text(p.name ?? "").font(.subheadline.bold()).foregroundStyle(Theme.ink)
                            Text(promoText(p)).font(.caption).foregroundStyle(Theme.muted)
                        }
                    }
                }
                if !posts.isEmpty {
                    SectionHeader(title: "Tin từ shop")
                    ForEach(posts) { post in
                        LineCard {
                            HStack {
                                Text(Fmt.date(post.createdAt)).font(.caption).foregroundStyle(Theme.muted)
                                Spacer()
                                if post.personal == true { StatusTag(text: "Dành riêng cho bạn") }
                            }
                            Text(post.title ?? "").font(.subheadline.bold()).foregroundStyle(Theme.ink)
                            Text(post.body ?? "").font(.subheadline).foregroundStyle(Theme.muted)
                                .lineLimit(expanded.contains(post.id) ? nil : 3)
                        }
                        .onTapGesture { if expanded.contains(post.id) { expanded.remove(post.id) } else { expanded.insert(post.id) } }
                    }
                }
            }
            .padding(16)
        }
        .screenBackground()
        .navigationTitle("Ưu đãi")
        .refreshable { await load() }
        .task { await load() }
    }
}

/// Ô sản phẩm ngang ở trang chủ; rank: thứ hạng bán chạy (#1, #2...)
@MainActor
struct HomeTile: View {
    let p: CatalogItem
    let rank: Int?
    var body: some View {
        NavigationLink(value: Route.product(p.id)) {
            VStack(alignment: .leading, spacing: 4) {
                ZStack(alignment: .bottomLeading) {
                    ProductArt(name: p.name, imageUrl: p.imageUrl).frame(width: 150, height: 150)
                    DealBadge(percent: p.percentOff).padding(6).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                    if let rank {
                        Text("#\(rank)").font(.caption.bold()).foregroundStyle(.white).padding(.horizontal, 7).padding(.vertical, 2)
                            .background(rank <= 3 ? Theme.accent : Theme.ink.opacity(0.75), in: RoundedRectangle(cornerRadius: 8)).padding(8)
                    }
                }
                .frame(width: 150, height: 150)
                Text(p.title).font(.subheadline).lineLimit(2).foregroundStyle(Theme.ink)
                HStack(spacing: 4) {
                    Text(Fmt.vnd(p.price)).font(.subheadline.bold()).foregroundStyle(p.onDeal ? Theme.danger : Theme.accent)
                    if p.onDeal { Text(Fmt.vnd(p.sale)).font(.caption2).strikethrough().foregroundStyle(Theme.muted) }
                }
            }
            .frame(width: 150, alignment: .leading)
        }
        .buttonStyle(.plain)
    }
}


/// Mini game Tiến lên mở ngay trong app; gửi kèm mã đăng nhập (#app_token=...) để tự đăng nhập đúng tài khoản app
struct GameScreenView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var url: URL?
    var body: some View {
        NavigationStack {
            Group {
                if let url { GameWeb(url: url).ignoresSafeArea(edges: .bottom) } else { ProgressView() }
            }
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

private struct GameWeb: UIViewRepresentable {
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
