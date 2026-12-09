import SwiftUI

/// Bán hàng: lưới sản phẩm, tìm kiếm, quét mã vạch, lọc, giỏ hàng; nhận mã từ app khách (BSC / QT / BSK / GH)
@MainActor
struct PosView: View {
    @EnvironmentObject var state: AppState
    @State private var products: [Product] = []
    @State private var categories: [Category] = []
    @State private var catGroup: Int?
    @State private var catChild: Int?
    @State private var search = ""
    @State private var filter = "all"           // all | deal | expiry | cat:<id>
    @State private var scanning = false
    @State private var loading = false
    @State private var error: String?
    @State private var showDrafts = false
    private let refresh = Timer.publish(every: 30, on: .main, in: .common).autoconnect()

    private func loadAll() async {
        loading = true
        do {
            async let p = Repo.activeProducts()
            async let c = Repo.categories()
            products = try await p
            categories = (try? await c) ?? []
            await loadLive()
            error = nil
        } catch { self.error = error.localizedDescription }
        loading = false
    }

    /// Tồn kho bán được + ưu đãi (máy khác bán làm thay đổi)
    private func loadLive() async {
        if let s = try? await Repo.sellableStock() { state.stockMap = s }
        if let d = try? await Repo.activeDeals() { state.deals = d }
    }

    private var filtered: [Product] {
        let s = search.trimmingCharacters(in: .whitespaces)
        let warn = state.settings.expiryWarningDays
        let tree = CatTree(categories)
        return products.filter { p in
            if !s.isEmpty && ![p.name, p.sku, p.barcode, p.brand, p.variant].contains(where: { ($0 ?? "").localizedStandardContains(s) }) { return false }
            // Có chữ tìm kiếm: tìm trên toàn bộ; không có: lọc theo cây danh mục
            if s.isEmpty && !tree.matches(group: catGroup, child: catChild, p.categoryId) { return false }
            switch filter {
            case "deal": return state.dealFor(p) != nil
            case "expiry": return (Fmt.daysLeft(state.stockMap[p.id]?.nearestExpiry).map { $0 <= warn }) ?? false
            default:
                return true
            }
        }
    }

    /// Mã từ máy quét / ô tìm kiếm: sản phẩm (mã vạch, SKU) hoặc mã app khách
    private func handleCode(_ raw: String) {
        let code = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !code.isEmpty else { return }
        let up = code.uppercased()
        if up.hasPrefix("BSC:") {
            let phone = Config.normalizePhone(String(code.dropFirst(4)))
            Task {
                if let c = try? await Repo.customer(phone: phone) { state.cartCustomer = c; state.show("Đã chọn khách \(c.name ?? "") (\(c.points ?? 0) điểm)") }
                else { state.show("Không tìm thấy khách có số \(phone)") }
            }
            return
        }
        if up.hasPrefix("QT-") {
            Task {
                do { let r = try await Repo.confirmRedemption(code); state.show("Giao quà: \(r.quantity ?? 0) × \(r.giftName ?? "") cho \(r.customerName ?? "")") }
                catch { state.show(error.localizedDescription) }
            }
            return
        }
        if up.hasPrefix("BSK:") {
            Task {
                do { let r = try await Repo.linkCustomerAccount(code); state.show("Đã xác minh tài khoản app cho \(r.name ?? "") (\(r.phone ?? ""))") }
                catch { state.show(error.localizedDescription) }
            }
            return
        }
        if up.hasPrefix("GH-") {
            Task { if let id = try? await Repo.reservationId(code: up) { state.push(.reservationDetail(id)) } else { state.show("Không tìm thấy đơn giữ hàng \(up)") } }
            return
        }
        if let p = products.first(where: { $0.barcode == code || ($0.sku ?? "").caseInsensitiveCompare(code) == .orderedSame }) {
            state.addToCart(p); search = ""
        } else if filtered.count == 1 {
            state.addToCart(filtered[0]); search = ""
        } else {
            state.show("Không tìm thấy sản phẩm có mã \(code)")
        }
    }

    var body: some View {
        VStack(spacing: 0) {
            if let d = state.draft {
                HStack {
                    Image(systemName: "doc.text")
                    Text("Đang tiếp tục đơn tạm \(d.code)" + (d.owner.map { " của \($0)" } ?? "")).font(.subheadline.bold())
                    Spacer()
                }
                .foregroundStyle(Theme.accent).padding(.horizontal, 16).padding(.vertical, 8).background(Theme.accentSoft)
            }
            ScrollView(.horizontal, showsIndicators: false) {
                HStack {
                    chip("Tất cả", "all"); chip("🏷️ Ưu đãi", "deal"); chip("⏰ Cận date", "expiry")
                }.padding(.horizontal, 16).padding(.top, 8)
            }
            if search.trimmingCharacters(in: .whitespaces).isEmpty && !categories.isEmpty {
                CategoryTreeChips(tree: CatTree(categories), categoryIds: products.map(\.categoryId), group: $catGroup, child: $catChild)
                    .padding(.vertical, 6)
            }
            ScrollView {
                if let error { Text(error).foregroundStyle(Theme.danger).padding() }
                if loading && products.isEmpty { ProgressView("Đang tải sản phẩm...").padding(40) }
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                    ForEach(filtered.prefix(300)) { p in
                        PosTile(product: p).onTapGesture { state.addToCart(p) }
                    }
                }
                .padding(.horizontal, 16).padding(.bottom, 100)
                if !loading && filtered.isEmpty && !products.isEmpty { EmptyBox(text: "Không có sản phẩm phù hợp") }
                if filtered.count > 300 { Text("Hiển thị 300 / \(filtered.count) sản phẩm - hãy tìm theo tên hoặc quét mã").font(.caption).foregroundStyle(Theme.muted).padding(.bottom, 90) }
            }
        }
        .screenBackground()
        .navigationTitle("Bán hàng")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Tìm tên, SKU, mã vạch, mã app khách")
        .onSubmit(of: .search) { handleCode(search) }
        .toolbar {
            ToolbarItem(placement: .navigationBarLeading) {
                Button { showDrafts = true } label: {
                    Label(state.draftCount > 0 ? "Đơn tạm (\(state.draftCount))" : "Đơn tạm", systemImage: "doc.text").labelStyle(.titleAndIcon)
                }
            }
            ToolbarItem(placement: .navigationBarTrailing) {
                Button { scanning = true } label: { Image(systemName: "barcode.viewfinder") }.accessibilityLabel("Quét mã")
            }
        }
        .safeAreaInset(edge: .bottom) { if !state.cart.isEmpty { cartBar } }
        .sheet(isPresented: $scanning) { ScannerSheet(title: "Quét mã sản phẩm / mã app khách") { handleCode($0) } }
        .sheet(isPresented: $showDrafts) { DraftListSheet { state.push(.checkout) } }
        .refreshable { await loadAll() }
        .task { if products.isEmpty { await loadAll() }; await state.reloadDraftCount() }
        .onReceive(refresh) { _ in Task { await loadLive() } }
    }

    private var cartBar: some View {
        let count = state.cart.reduce(0) { $0 + $1.quantity }
        let total = state.cart.reduce(0) { $0 + $1.price * $1.quantity }
        return Button { state.push(.checkout) } label: {
            HStack {
                Image(systemName: "cart.fill")
                Text("\(count) sản phẩm").fontWeight(.semibold)
                if let c = state.cartCustomer { Text("• \(c.name ?? "")").lineLimit(1) }
                Spacer()
                Text(Fmt.vnd(total)).fontWeight(.bold)
                Image(systemName: "chevron.right")
            }
            .foregroundStyle(.white).padding(16)
            .background(Theme.accent, in: RoundedRectangle(cornerRadius: 16))
            .padding(.horizontal, 16).padding(.bottom, 8)
        }
    }

    private func chip(_ title: String, _ key: String) -> some View {
        Button { filter = key } label: {
            Text(title).font(.subheadline).padding(.horizontal, 12).padding(.vertical, 7)
                .background(filter == key ? Theme.accentSoft : Color.white, in: Capsule())
                .overlay(Capsule().stroke(filter == key ? Theme.accent : Theme.line))
                .foregroundStyle(filter == key ? Theme.accent : Theme.ink)
        }
    }
}

/// Ô sản phẩm ở quầy: ảnh, giá (ưu đãi), tồn còn hạn, HSD gần nhất, số đang trong giỏ
@MainActor
struct PosTile: View {
    @EnvironmentObject var state: AppState
    let product: Product
    var body: some View {
        let p = product
        let left = state.available(p) - state.inCart(p.id)
        let deal = state.dealFor(p)
        let exp = state.stockMap[p.id]?.nearestExpiry
        let days = Fmt.daysLeft(exp)
        let inCart = state.inCart(p.id)
        VStack(alignment: .leading, spacing: 4) {
            ZStack(alignment: .topLeading) {
                ProductArt(name: p.name, imageUrl: p.imageUrl, corner: 12).aspectRatio(1.4, contentMode: .fit)
                if let d = deal { DealBadge(percent: Int((Double(p.price - (d.dealPrice ?? p.price)) * 100 / Double(max(1, p.price))).rounded()), label: dealKindLabel(d.kind)).padding(6) }
                if inCart > 0 {
                    HStack { Spacer(); Text("\(inCart)").font(.caption.bold()).foregroundStyle(.white).frame(minWidth: 24, minHeight: 24).background(Theme.accent, in: Circle()).padding(6) }
                }
            }
            Text(p.displayName).font(.subheadline).lineLimit(2).foregroundStyle(Theme.ink).frame(height: 38, alignment: .top)
            if let d = deal {
                HStack(spacing: 4) {
                    Text(Fmt.vnd(d.dealPrice)).font(.subheadline.bold()).foregroundStyle(Theme.danger)
                    Text(Fmt.vnd(p.price)).font(.caption2).strikethrough().foregroundStyle(Theme.muted)
                }
            } else {
                Text(Fmt.vnd(p.price)).font(.subheadline.bold()).foregroundStyle(Theme.accent)
            }
            HStack(spacing: 4) {
                Text("Còn \(max(0, left))").font(.caption2).foregroundStyle(left <= 0 ? Theme.danger : Theme.muted)
                if let days, days <= state.settings.expiryWarningDays {
                    Text("HSD \(days) ngày").font(.caption2.bold()).foregroundStyle(.white).padding(.horizontal, 5).padding(.vertical, 1)
                        .background(days <= 30 ? Theme.danger : Theme.warning, in: Capsule())
                }
                if let d = deal, let r = d.remaining { Text("\(max(0, r - state.dealQtyInCart(d.id))) suất").font(.caption2).foregroundStyle(Theme.warning) }
            }
        }
        .padding(8)
        .background(Color.white, in: RoundedRectangle(cornerRadius: 14))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(inCart > 0 ? Theme.accent : Theme.line))
        .opacity(left <= 0 && inCart == 0 ? 0.45 : 1)
    }
}
