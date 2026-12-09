import SwiftUI
import UIKit

/// Thẻ Sản phẩm: tìm kiếm, lọc theo danh mục
@MainActor
struct CatalogView: View {
    @EnvironmentObject var state: AppState
    @State private var query = ""
    @State private var group: Int? = nil
    @State private var child: Int? = nil
    @State private var categories: [CategoryItem] = []
    @State private var items: [CatalogItem] = []
    @State private var total: Int?
    @State private var loading = false
    @State private var reachedEnd = false
    @State private var error: String?
    /// Tăng mỗi lần đổi bộ lọc: kết quả của lần tải cũ bị bỏ
    @State private var gen = 0
    @State private var searchTask: Task<Void, Never>?
    /// Mặc định chỉ hiện hàng còn bán (gần một nửa sản phẩm đang hết hàng)
    @State private var inStockOnly = true
    @State private var brand: String? = nil
    @State private var sort: Repo.CatalogSort = .relevant
    @State private var brands: [BrandItem] = []

    private let columns = [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)]

    /// Đổi bộ lọc / tìm kiếm: tải lại từ đầu
    private func load() async {
        gen += 1
        items = []; total = nil; reachedEnd = false; error = nil; loading = false
        await loadMore(gen)
    }

    /// Tải thêm 40 sản phẩm (cuộn gần cuối danh sách)
    private func loadMore(_ g: Int) async {
        guard !loading, !reachedEnd, g == gen else { return }
        loading = true
        let tree = CategoryTree(categories)
        do {
            let (page, t) = try await Repo.catalogPage(categoryIds: group.map { tree.ids(group: $0, child: child) }, withUncategorized: tree.isOther(group),
                                                       query: query, offset: items.count,
                                                       inStockOnly: inStockOnly, brand: brand, sort: sort)
            guard g == gen else { loading = false; return }
            let have = Set(items.map(\.id))
            items += page.filter { !have.contains($0.id) }
            if let t { total = t }
            if page.count < 40 { reachedEnd = true }
            error = nil
        } catch { if g == gen { self.error = error.localizedDescription } }
        loading = false
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                if query.trimmingCharacters(in: .whitespaces).isEmpty {
                    let tree = CategoryTree(categories)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            chip("Tất cả", icon: "", selected: group == nil) { group = nil; child = nil }
                            ForEach(tree.groups) { g in chip(g.name ?? "", icon: g.icon ?? "", selected: group == g.id) { group = g.id; child = nil } }
                        }
                    }
                    let kids = group.flatMap { tree.children[$0] } ?? []
                    if kids.count > 1 {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: 6) {
                                subChip("Tất cả", selected: child == nil) { child = nil }
                                ForEach(kids) { k in subChip(k.name ?? "", selected: child == k.id) { child = k.id } }
                            }
                        }
                        .transition(.move(edge: .top).combined(with: .opacity))
                    }
                }
                // Bộ lọc: còn hàng, thương hiệu, sắp xếp
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        filterChip(inStockOnly ? "✓ Còn hàng" : "Còn hàng", on: inStockOnly) { inStockOnly.toggle() }
                        Menu {
                            Button("Tất cả thương hiệu") { brand = nil }
                            ForEach(brands) { b in Button("\(b.brand) (\(b.productCount ?? 0))") { brand = b.brand } }
                        } label: { filterLabel(brand ?? "Thương hiệu", on: brand != nil) }
                        Menu {
                            ForEach(Repo.CatalogSort.allCases) { s in Button(s.rawValue) { sort = s } }
                        } label: { filterLabel(sort == .relevant ? "Sắp xếp" : sort.rawValue, on: sort != .relevant) }
                    }
                }
                Text(items.isEmpty && loading ? "Đang tải..." : "\(Fmt.num(total ?? items.count)) sản phẩm").font(.caption).foregroundStyle(Theme.muted)
                LazyVGrid(columns: columns, spacing: 12) {
                    ForEach(Array(items.enumerated()), id: \.element.id) { i, p in
                        NavigationLink(value: Route.product(p.id)) { ProductCard(p: p) }.buttonStyle(.plain)
                            .onAppear { if i >= items.count - 8 { Task { await loadMore(gen) } } }
                    }
                }
                Group {
                    if loading { ProgressView().frame(maxWidth: .infinity).padding(.vertical, 12) }
                    else if let error { Button("Tải lại") { Task { await loadMore(gen) } }.frame(maxWidth: .infinity); Text(error).font(.caption).foregroundStyle(Theme.danger) }
                    else if reachedEnd && !items.isEmpty { Text("Đã xem hết \(Fmt.num(items.count)) sản phẩm").font(.caption).foregroundStyle(Theme.muted).frame(maxWidth: .infinity).padding(.vertical, 8) }
                }
                if !loading && items.isEmpty && error == nil && reachedEnd { EmptyBox(text: "Không tìm thấy sản phẩm") }
            }
            .padding(16)
        }
        .screenBackground()
        .navigationTitle("Sản phẩm")
        .searchable(text: $query, prompt: "Tìm tên, thương hiệu...")
        .onChange(of: query) { _ in
            searchTask?.cancel()
            searchTask = Task { try? await Task.sleep(nanoseconds: 400_000_000); if !Task.isCancelled { await load() } }
        }
        .onChange(of: group) { _ in Task { await load() } }
        .onChange(of: child) { _ in Task { await load() } }
        .onChange(of: inStockOnly) { _ in Task { await load() } }
        .onChange(of: brand) { _ in Task { await load() } }
        .onChange(of: sort) { _ in Task { await load() } }
        .animation(.easeInOut(duration: 0.2), value: group)
        .onAppear { if let g = state.catalogGroup { group = g; child = nil; state.catalogGroup = nil } }
        .onChange(of: state.catalogGroup) { g in if let g { group = g; child = nil; state.catalogGroup = nil } }
        .toolbar { ToolbarItem(placement: .navigationBarTrailing) { HoldCartButton() } }
        .refreshable { await load() }
        .task {
            if categories.isEmpty { categories = (try? await Repo.categories()) ?? [] }
            if brands.isEmpty { brands = await Repo.brands() }
            if items.isEmpty { await load() }
        }
    }

    /// Chip nhóm lớn: biểu tượng + tên, đang chọn thì nền đậm
    private func chip(_ title: String, icon: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                if !icon.isEmpty { Text(icon) }
                Text(title).fontWeight(.semibold)
            }
            .font(.subheadline).padding(.horizontal, 14).padding(.vertical, 9)
            .background(selected ? Theme.ink : Color.white, in: Capsule())
            .overlay(Capsule().stroke(selected ? Theme.ink : Theme.line))
            .foregroundStyle(selected ? Color.white : Theme.ink)
        }
    }

    /// Nút lọc (còn hàng / thương hiệu / sắp xếp)
    private func filterLabel(_ title: String, on: Bool) -> some View {
        HStack(spacing: 4) { Text(title).lineLimit(1); Image(systemName: "chevron.down").font(.caption2) }
            .font(.caption.weight(.semibold)).padding(.horizontal, 12).padding(.vertical, 7)
            .background(on ? Theme.accentSoft : Color.white, in: Capsule())
            .overlay(Capsule().stroke(on ? Theme.accent : Theme.line))
            .foregroundStyle(on ? Theme.accent : Theme.ink)
    }
    private func filterChip(_ title: String, on: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(.caption.weight(.semibold)).padding(.horizontal, 12).padding(.vertical, 7)
                .background(on ? Theme.accentSoft : Color.white, in: Capsule())
                .overlay(Capsule().stroke(on ? Theme.accent : Theme.line))
                .foregroundStyle(on ? Theme.accent : Theme.ink)
        }
    }

    /// Chip danh mục con: nhỏ, nền hồng nhạt khi chọn
    private func subChip(_ title: String, selected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(.caption.weight(selected ? .semibold : .regular)).padding(.horizontal, 12).padding(.vertical, 6)
                .background(selected ? Theme.accentSoft : Color.clear, in: Capsule())
                .overlay(Capsule().stroke(selected ? Theme.accent : Theme.line))
                .foregroundStyle(selected ? Theme.accent : Theme.ink)
        }
    }
}

@MainActor
struct ProductCard: View {
    let p: CatalogItem
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            ZStack(alignment: .topLeading) {
                ProductArt(name: p.name, imageUrl: p.imageUrl, corner: 12).aspectRatio(1, contentMode: .fit)
                DealBadge(percent: p.percentOff, label: p.onDeal ? dealKindLabel(p.dealKind) : nil).padding(6)
            }
            Text(p.title).font(.subheadline).lineLimit(2).foregroundStyle(Theme.ink).frame(height: 38, alignment: .top)
            HStack(spacing: 6) {
                Text(Fmt.vnd(p.price)).font(.subheadline.bold()).foregroundStyle(p.onDeal ? Theme.danger : Theme.accent)
                if p.onDeal { Text(Fmt.vnd(p.sale)).font(.caption2).strikethrough().foregroundStyle(Theme.muted) }
            }
            Text(p.stockText).font(.caption2).foregroundStyle(!p.available || p.hint <= 3 ? Theme.warning : Theme.success)
        }
        .padding(10)
        .background(Color.white, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Theme.line))
    }
}

/// Chi tiết sản phẩm: giá ưu đãi, số suất, điểm được cộng, thêm vào giỏ giữ hàng
@MainActor
struct ProductView: View {
    @EnvironmentObject var state: AppState
    let productId: Int
    @State private var p: CatalogItem?
    @State private var loaded = false
    @State private var similar: [CatalogItem] = []
    @Environment(\.openURL) private var openURL

    var body: some View {
        ScrollView {
            if let p {
                VStack(alignment: .leading, spacing: 12) {
                    ProductArt(name: p.name, imageUrl: p.imageUrl, corner: 0).frame(height: 300).frame(maxWidth: .infinity)
                    VStack(alignment: .leading, spacing: 10) {
                        if p.onDeal {
                            HStack { StatusTag(text: dealKindLabel(p.dealKind), fg: .white, bg: Theme.danger); DealBadge(percent: p.percentOff) }
                        }
                        if let b = p.brand, !b.isEmpty { Text(b.uppercased()).font(.caption.bold()).foregroundStyle(Theme.muted) }
                        Text(p.title).font(.title3.bold()).foregroundStyle(Theme.ink)
                        HStack(alignment: .firstTextBaseline, spacing: 8) {
                            Text(Fmt.vnd(p.price)).font(.title2.bold()).foregroundStyle(p.onDeal ? Theme.danger : Theme.accent)
                            if p.onDeal { Text(Fmt.vnd(p.sale)).strikethrough().foregroundStyle(Theme.muted) }
                        }
                        if p.onDeal {
                            if let t = p.dealTitle, !t.isEmpty { Text(t).font(.subheadline).foregroundStyle(Theme.danger) }
                            Text((p.dealRemaining.map { "Còn \($0) suất ưu đãi • " } ?? "") + "đến \(Fmt.date(p.dealEndAt))")
                                .font(.caption).foregroundStyle(Theme.warning)
                        }
                        HStack {
                            Text(p.stockText).font(.subheadline.weight(.semibold))
                                .foregroundStyle(!p.available || p.hint <= 3 ? Theme.warning : Theme.success)
                            if let a = state.account, a.isLinked, a.loyaltyEnabled ?? true, (a.earnStep ?? 0) > 0 {
                                let pts = Int(floor(Double(p.price) * (a.tier?.multiplier ?? 1) / Double(a.earnStep ?? 100_000)))
                                if pts > 0 { StatusTag(text: "+\(pts) điểm", fg: Theme.goldInk, bg: Theme.goldBg) }
                            }
                        }
                        if let v = p.variant, !v.isEmpty { Text("Phân loại: \(v)").font(.subheadline).foregroundStyle(Theme.muted) }
                        if let o = p.origin, !o.isEmpty { Text("Xuất xứ: \(o)").font(.subheadline).foregroundStyle(Theme.muted) }
                        if let e = p.nearestExpiry, p.available {
                            Label("Hạn sử dụng lô đang bán: \(Fmt.date(e))", systemImage: "calendar").font(.subheadline).foregroundStyle(Theme.muted)
                        }
                        if let d = p.description, !d.isEmpty {
                            Text("Mô tả").font(.headline).padding(.top, 6)
                            Text(d).font(.subheadline).foregroundStyle(Theme.ink)
                        }
                        // Hỏi shop về đúng sản phẩm này: chép sẵn tên sản phẩm, mở Zalo của shop
                        let phone = state.store.phone.filter(\.isNumber)
                        if !phone.isEmpty {
                            Button {
                                UIPasteboard.general.string = "Shop ơi, tư vấn giúp mình sản phẩm: \(p.title)"
                                state.show("Đã chép tên sản phẩm, dán vào tin nhắn Zalo")
                                if let u = URL(string: "https://zalo.me/\(phone)") { openURL(u) }
                            } label: {
                                Label("Hỏi shop về sản phẩm này", systemImage: "bubble.left.and.bubble.right")
                                    .frame(maxWidth: .infinity).padding(.vertical, 11)
                                    .overlay(RoundedRectangle(cornerRadius: 14).stroke(Theme.accent))
                            }
                            .padding(.top, 4)
                        }
                    }
                    .padding(.horizontal, 16)
                    if !similar.isEmpty {
                        Text("Sản phẩm cùng loại").font(.headline).foregroundStyle(Theme.ink).padding(.horizontal, 16).padding(.top, 8)
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(alignment: .top, spacing: 12) { ForEach(similar) { s in HomeTile(p: s, rank: nil) } }.padding(.horizontal, 16)
                        }
                    }
                }
                .padding(.bottom, 100)
            } else if loaded {
                EmptyBox(text: "Sản phẩm không còn bán")
            } else {
                ProgressView().padding(40)
            }
        }
        .screenBackground()
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .navigationBarTrailing) { HoldCartButton() } }
        .safeAreaInset(edge: .bottom) {
            if let p, p.available {
                PrimaryButton(title: "Thêm vào giỏ giữ hàng") { addToHold(p) }
                    .padding(.horizontal, 16).padding(.vertical, 8).background(.ultraThinMaterial)
            }
        }
        .task {
            p = try? await Repo.product(productId)
            loaded = true
            if let p { similar = await Repo.similar(to: p) }
        }
    }

    private func addToHold(_ p: CatalogItem) {
        let maxQty = p.onDeal && p.dealRemaining != nil ? min(p.hint, p.dealRemaining ?? 0) : p.hint
        let ok = state.addToHold(HoldItem(productId: p.id, name: p.title, price: p.price, originalPrice: p.sale,
                                          dealId: p.onDeal ? p.dealId : nil, quantity: 1, max: max(0, maxQty), imageUrl: p.imageUrl))
        state.show(ok ? "Đã thêm vào giỏ giữ hàng" : "Đã đạt số lượng tối đa có thể giữ")
    }
}

/// Thẻ Chat: chat trong app sẽ có sau; hiện nhắn Zalo / gọi shop
@MainActor
struct ChatView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.openURL) private var openURL

    var body: some View {
        VStack(spacing: 16) {
            Spacer()
            Image(systemName: "bubble.left.and.bubble.right").font(.system(size: 54)).foregroundStyle(Theme.accent)
            Text("Hỏi shop").font(.title2.bold()).foregroundStyle(Theme.ink)
            Text("Hỏi shop về sản phẩm, giữ hàng, tư vấn chăm sóc da").foregroundStyle(Theme.muted).multilineTextAlignment(.center)
            let phone = state.store.phone.filter(\.isNumber)
            if phone.isEmpty {
                Text("Shop chưa cài số điện thoại liên hệ").font(.caption).foregroundStyle(Theme.muted)
            } else {
                PrimaryButton(title: "Nhắn Zalo cho shop") { if let u = URL(string: "https://zalo.me/\(phone)") { openURL(u) } }
                Button { if let u = URL(string: "tel:\(phone)") { openURL(u) } } label: {
                    Label("Gọi \(state.store.phone)", systemImage: "phone").frame(maxWidth: .infinity).padding(.vertical, 12)
                        .overlay(RoundedRectangle(cornerRadius: 14).stroke(Theme.accent))
                }
            }
            if !state.store.address.isEmpty {
                Text(state.store.address).font(.caption).foregroundStyle(Theme.muted).multilineTextAlignment(.center)
            }
            Spacer()
        }
        .padding(24)
        .screenBackground()
        .navigationTitle("Chat")
    }
}
