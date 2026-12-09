import SwiftUI
import PhotosUI

/// Danh sách sản phẩm: tìm, lọc tình trạng / danh mục
@MainActor
struct ProductsListView: View {
    @EnvironmentObject var state: AppState
    @State private var products: [Product] = []
    @State private var categories: [Category] = []
    @State private var catGroup: Int?
    @State private var catChild: Int?
    @State private var search = "
    @State private var filter = "all"
    @State private var loading = false

    private func load() async {
        loading = true
        async let p = Repo.allProducts(); async let c = Repo.categories()
        products = (try? await p) ?? products; categories = (try? await c) ?? []
        if let s = try? await Repo.sellableStock() { state.stockMap = s }
        loading = false
    }

    private var shown: [Product] {
        let t = search.trimmingCharacters(in: .whitespaces)
        let warn = state.settings.expiryWarningDays
        let tree = CatTree(categories)
        return products.filter { p in
            if !t.isEmpty && ![p.name, p.sku, p.barcode, p.brand, p.variant].contains(where: { ($0 ?? "").localizedStandardContains(t) }) { return false }
            if !tree.matches(group: catGroup, child: catChild, p.categoryId) { return false }
            switch filter {
            case "low": return (p.active ?? true) && (p.stock ?? 0) <= (p.minStock ?? 0) && (p.stock ?? 0) > 0
            case "out": return (p.active ?? true) && (p.stock ?? 0) <= 0
            case "expiry": return (Fmt.daysLeft(state.stockMap[p.id]?.nearestExpiry).map { $0 <= warn }) ?? false
            case "inactive": return !(p.active ?? true)
            case "all": return p.active ?? true
            default: return true
            }
        }
    }

    var body: some View {
        List {
            Section {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack {
                        Chip(title: "Đang bán", on: filter == "all") { filter = "all" }
                        Chip(title: "⏰ Cận date", on: filter == "expiry") { filter = "expiry" }
                        Chip(title: "Sắp hết", on: filter == "low") { filter = "low" }
                        Chip(title: "Hết hàng", on: filter == "out") { filter = "out" }
                        Chip(title: "Ngừng bán", on: filter == "inactive") { filter = "inactive" }
                    }
                }
                if !categories.isEmpty {
                    CategoryTreeChips(tree: CatTree(categories), categoryIds: products.filter { $0.active ?? true }.map(\.categoryId), group: $catGroup, child: $catChild)
                        .padding(.horizontal, -16)
                }
                Text(loading && products.isEmpty ? "Đang tải..." : "\(shown.count) sản phẩm").font(.caption).foregroundStyle(Theme.muted)
            }
            ForEach(shown.prefix(500)) { p in
                NavigationLink(value: Route.productDetail(p.id)) { ProductRow(p: p, exp: state.stockMap[p.id]?.nearestExpiry, warn: state.settings.expiryWarningDays, path: CatTree(categories).path(p.categoryId)) }
            }
        }
        .navigationTitle("Sản phẩm")
        .searchable(text: $search, prompt: "Tên, SKU, mã vạch, thương hiệu")
        .toolbar {
            if state.can("products") {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Menu {
                        Button { state.push(.productEdit(nil)) } label: { Label("Thêm sản phẩm", systemImage: "plus") }
                        Button { state.push(.categories) } label: { Label("Danh mục", systemImage: "folder") }
                    } label: { Image(systemName: "plus.circle") }
                }
            }
        }
        .refreshable { await load() }
        .task { if products.isEmpty { await load() } }
        .onAppear { if !products.isEmpty { Task { await load() } } }
    }
}

@MainActor
struct ProductRow: View {
    let p: Product
    let exp: Int?
    let warn: Int
    var path: String = ""
    var body: some View {
        HStack(spacing: 10) {
            ProductArt(name: p.name, imageUrl: p.imageUrl, corner: 10).frame(width: 52, height: 52)
            VStack(alignment: .leading, spacing: 2) {
                Text(p.displayName).font(.subheadline).lineLimit(2)
                Text("\(p.sku ?? "")\(p.brand.map { " • \($0)" } ?? "")").font(.caption).foregroundStyle(Theme.muted).lineLimit(1)
                if !path.isEmpty { Text(path).font(.caption2).foregroundStyle(Theme.accent).padding(.horizontal, 6).padding(.vertical, 1).background(Theme.accentSoft, in: Capsule()) }
                HStack(spacing: 6) {
                    Text(Fmt.vnd(p.price)).font(.caption.bold()).foregroundStyle(Theme.accent)
                    Text("Tồn \(p.stock ?? 0)").font(.caption).foregroundStyle((p.stock ?? 0) <= (p.minStock ?? 0) ? Theme.warning : Theme.muted)
                    if let d = Fmt.daysLeft(exp), d <= warn {
                        Text(d < 0 ? "Có lô hết hạn" : "HSD \(d) ngày").font(.caption2.bold()).foregroundStyle(.white).padding(.horizontal, 5)
                            .background(d <= 30 ? Theme.danger : Theme.warning, in: Capsule())
                    }
                    if !(p.active ?? true) { Text("Ngừng bán").font(.caption2).foregroundStyle(Theme.muted) }
                }
            }
        }
    }
}

/// Chi tiết sản phẩm: thông tin, tồn, lô, lịch sử nhập, doanh số, khuyến mại nhanh, kiểm kê
@MainActor
struct ProductDetailView: View {
    @EnvironmentObject var state: AppState
    let productId: Int
    @State private var p: Product?
    @State private var categoryName = ""
    @State private var lots: [BatchFull] = []
    @State private var history: [ReceiptItem] = []
    @State private var sales: ProductSales?
    @State private var deals: [Deal] = []
    @State private var adjustingLot: BatchFull?
    @State private var countingStock = false
    @State private var dealForm: DealDraft?

    private func load() async {
        p = try? await Repo.product(productId)
        async let l = Repo.batches(productId: productId); async let h = Repo.purchaseHistory(productId: productId)
        async let s = Repo.productSales(productId); async let d = Repo.productDeals(productId)
        lots = (try? await l) ?? []; history = (try? await h) ?? []; sales = try? await s
        deals = ((try? await d) ?? []).filter { ($0.active ?? false) && ($0.endAt ?? 0) >= Fmt.nowMs }
        categoryName = CatTree((try? await Repo.categories()) ?? []).path(p?.categoryId)
    }

    var body: some View {
        List {
            if let p {
                Section {
                    HStack(alignment: .top, spacing: 12) {
                        ProductArt(name: p.name, imageUrl: p.imageUrl, corner: 12).frame(width: 96, height: 96)
                        VStack(alignment: .leading, spacing: 4) {
                            Text(p.displayName).font(.headline)
                            Text(Fmt.vnd(p.price)).font(.title3.bold()).foregroundStyle(Theme.accent)
                            if state.can("cost") { Text("Giá vốn \(Fmt.vnd(p.costPrice))").font(.caption).foregroundStyle(Theme.muted) }
                            Text("Tồn \(p.stock ?? 0) \(p.unit ?? "") • tối thiểu \(p.minStock ?? 0)").font(.caption)
                            if !(p.active ?? true) { StatusTag(text: "Ngừng kinh doanh", fg: Theme.muted, bg: Theme.line) }
                        }
                    }
                    KV(k: "Mã SKU", v: p.sku ?? "")
                    if let b = p.barcode, !b.isEmpty { KV(k: "Mã vạch", v: b) }
                    if let b = p.brand, !b.isEmpty { KV(k: "Thương hiệu", v: b) }
                    if let o = p.origin, !o.isEmpty { KV(k: "Xuất xứ", v: o) }
                    if !categoryName.isEmpty { KV(k: "Danh mục", v: categoryName) }
                    KV(k: "Quản lý HSD", v: p.tracksExpiry ? "Có" : "Không")
                    if let d = p.description, !d.isEmpty { Text(d).font(.caption).foregroundStyle(Theme.muted) }
                }
                if let s = sales {
                    Section("Đã bán (toàn thời gian)") {
                        KV(k: "Số lượng", v: Fmt.num(s.qty?.value))
                        KV(k: "Doanh thu", v: Fmt.vnd((s.revenue?.value ?? 0) - (s.discount?.value ?? 0)))
                        if state.can("cost") { KV(k: "Lãi gộp", v: Fmt.vnd((s.revenue?.value ?? 0) - (s.discount?.value ?? 0) - (s.cost?.value ?? 0)), color: Theme.success) }
                    }
                }
                if state.can("deals") {
                    Section("Khuyến mại & thanh lý") {
                        if deals.isEmpty {
                            Text("Đang bán giá thường").font(.caption).foregroundStyle(Theme.muted)
                            HStack {
                                Button("🏷️ Khuyến mại") { dealForm = .quick(p, kind: "SALE", lots: lots) }.buttonStyle(.borderedProminent)
                                Button("🔻 Thanh lý") { dealForm = .quick(p, kind: "CLEARANCE", lots: lots) }.buttonStyle(.bordered)
                            }
                        }
                        ForEach(deals) { d in
                            Button { dealForm = DealDraft(deal: d) } label: {
                                VStack(alignment: .leading, spacing: 2) {
                                    HStack { StatusTag(text: dealKindLabel(d.kind), fg: .white, bg: Theme.danger); Text(Fmt.vnd(d.dealPrice)).bold().foregroundStyle(Theme.danger) }
                                    Text("\(Fmt.date(d.startAt)) → \(Fmt.date(d.endAt))" + (d.quantityLimit.map { " • còn \(d.remaining ?? 0)/\($0) suất" } ?? ""))
                                        .font(.caption).foregroundStyle(Theme.muted)
                                    if let t = d.title, !t.isEmpty { Text(t).font(.caption) }
                                }
                            }
                        }
                    }
                }
                Section("Lô hàng (\(lots.filter { $0.quantity > 0 }.count) lô còn hàng)") {
                    if lots.isEmpty { Text("Chưa có lô nào").foregroundStyle(Theme.muted) }
                    ForEach(lots) { b in
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(b.expiryDate.map { "HSD \(Fmt.date($0))" } ?? "Không có HSD").font(.subheadline.bold())
                                    .foregroundStyle(Fmt.daysLeft(b.expiryDate).map { $0 < 0 ? Theme.danger : ($0 <= state.settings.expiryWarningDays ? Theme.warning : Theme.ink) } ?? Theme.ink)
                                Text([b.lotNumber.flatMap { $0.isEmpty ? nil : "Lô \($0)" }, "Nhập \(Fmt.date(b.createdAt))", b.supplierName, b.receiptCode].compactMap { $0 }.joined(separator: " • "))
                                    .font(.caption).foregroundStyle(Theme.muted)
                                if state.can("cost") { Text("Giá vốn \(Fmt.vnd(b.costPrice))").font(.caption2).foregroundStyle(Theme.muted) }
                            }
                            Spacer()
                            Text("\(b.quantity)").font(.headline).foregroundStyle(b.quantity > 0 ? Theme.ink : Theme.muted)
                        }
                        .swipeActions { if state.can("stock") { Button("Điều chỉnh") { adjustingLot = b }.tint(Theme.accent) } }
                    }
                    if state.can("stock") && !p.tracksExpiry { Button("Kiểm kê tồn kho") { countingStock = true } }
                    if state.can("stock") && p.tracksExpiry && !lots.isEmpty { Text("Vuốt sang trái trên một lô để điều chỉnh số lượng").font(.caption2).foregroundStyle(Theme.muted) }
                }
                if !history.isEmpty {
                    Section("Lịch sử nhập") {
                        ForEach(history) { h in
                            HStack {
                                VStack(alignment: .leading) {
                                    Text("\(h.quantity) \(p.unit ?? "")" + ((h.lotNumber ?? "").isEmpty ? "" : " • lô \(h.lotNumber!)")).font(.subheadline)
                                    Text(h.expiryDate.map { "HSD \(Fmt.date($0))" } ?? "").font(.caption).foregroundStyle(Theme.muted)
                                }
                                Spacer()
                                if state.can("cost") { Text(Fmt.vnd(h.unitCost)).font(.caption) }
                                if let rid = h.receiptId { NavigationLink("", value: Route.receiptDetail(rid)).frame(width: 20) }
                            }
                        }
                    }
                }
            } else { ProgressView() }
        }
        .navigationTitle("Sản phẩm").navigationBarTitleDisplayMode(.inline)
        .toolbar { if state.can("products") { ToolbarItem(placement: .navigationBarTrailing) { Button("Sửa") { state.push(.productEdit(productId)) } } } }
        .refreshable { await load() }
        .task { await load() }
        .sheet(item: $adjustingLot) { b in
            PromptSheet(title: "Điều chỉnh lô", placeholder: "Số lượng thực tế", message: "Lô \(b.lotNumber ?? "-") • HSD \(Fmt.date(b.expiryDate)) • đang ghi \(b.quantity)",
                        keyboard: .numberPad, confirm: "Lưu") { v in
                guard let n = Int(v.filter(\.isNumber)) else { return }
                Task { do { try await Repo.adjustBatch(batchId: b.id, actual: n); state.show("Đã điều chỉnh lô"); await load() } catch { state.show(error.localizedDescription) } }
            }
        }
        .sheet(isPresented: $countingStock) {
            PromptSheet(title: "Kiểm kê tồn kho", placeholder: "Số lượng thực tế", message: "Đang ghi \(p?.stock ?? 0)", keyboard: .numberPad, confirm: "Lưu") { v in
                guard let n = Int(v.filter(\.isNumber)) else { return }
                Task { do { try await Repo.adjustStock(productId: productId, actual: n); state.show("Đã cập nhật tồn kho"); await load() } catch { state.show(error.localizedDescription) } }
            }
        }
        .sheet(item: $dealForm) { d in DealFormSheet(draft: d, products: p.map { [$0] } ?? [], lockProduct: true) { Task { await load() } } }
    }
}

/// Thêm / sửa sản phẩm (ảnh chụp hoặc chọn từ thư viện -> kho ảnh)
@MainActor
struct ProductEditView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let productId: Int?
    @State private var loaded = false
    @State private var categories: [Category] = []
    @State private var sku = ""
    @State private var barcode = ""
    @State private var name = ""
    @State private var brand = ""
    @State private var origin = ""
    @State private var variant = ""
    @State private var unit = "Chai"
    @State private var categoryId: Int?
    @State private var costPrice = 0
    @State private var salePrice = 0
    @State private var minStock = 3
    @State private var trackExpiry = true
    @State private var active = true
    @State private var description = ""
    @State private var imageUrl = ""
    @State private var openingStock = 0
    @State private var photoItem: PhotosPickerItem?
    @State private var camera = false
    @State private var scanning = false
    @State private var uploading = false
    @State private var busy = false

    private func load() async {
        categories = (try? await Repo.categories()) ?? []
        if let id = productId, let p = try? await Repo.product(id) {
            sku = p.sku ?? ""; barcode = p.barcode ?? ""; name = p.name ?? ""; brand = p.brand ?? ""; origin = p.origin ?? ""; variant = p.variant ?? ""
            unit = p.unit ?? "Chai"; categoryId = p.categoryId; costPrice = p.costPrice ?? 0; salePrice = p.price; minStock = p.minStock ?? 3
            trackExpiry = p.tracksExpiry; active = p.active ?? true; description = p.description ?? ""; imageUrl = p.imageUrl ?? ""
        }
        loaded = true
    }

    private func upload(_ img: UIImage) {
        uploading = true
        Task {
            do { imageUrl = try await Repo.uploadProductImage(img, name: sku.isEmpty ? name : sku, imageServer: state.settings.imageServer); state.show("Đã tải ảnh lên") }
            catch { state.show(error.localizedDescription) }
            uploading = false
        }
    }

    private func save() {
        if name.trimmingCharacters(in: .whitespaces).isEmpty { state.show("Vui lòng nhập tên sản phẩm"); return }
        if sku.trimmingCharacters(in: .whitespaces).isEmpty { state.show("Vui lòng nhập mã SKU"); return }
        if !imageUrl.isEmpty && !imageUrl.lowercased().hasPrefix("http") { state.show("Đường dẫn ảnh phải bắt đầu bằng http(s)://"); return }
        busy = true
        var row: [String: Any] = ["sku": sku.trimmingCharacters(in: .whitespaces).uppercased(), "barcode": barcode.trimmingCharacters(in: .whitespaces),
                                  "name": name.trimmingCharacters(in: .whitespaces), "brand": brand, "origin": origin, "variant": variant, "unit": unit,
                                  "sale_price": salePrice, "min_stock": minStock, "track_expiry": trackExpiry, "active": active,
                                  "description": description, "image_url": imageUrl.trimmingCharacters(in: .whitespaces)]
        row["category_id"] = categoryId.map { $0 as Any } ?? NSNull()
        Task {
            do {
                if let id = productId {
                    try await Repo.update("products", id: id, row)
                } else {
                    row["cost_price"] = costPrice
                    let created: Product = try await Repo.insert("products", row)
                    if openingStock > 0 && !trackExpiry { try await Repo.adjustStock(productId: created.id, actual: openingStock) }
                }
                state.show("Đã lưu sản phẩm"); dismiss()
            } catch { state.show(error.localizedDescription) }
            busy = false
        }
    }

    var body: some View {
        Form {
            Section("Ảnh sản phẩm") {
                HStack(spacing: 12) {
                    ProductArt(name: name, imageUrl: imageUrl, corner: 12).frame(width: 96, height: 96)
                    VStack(alignment: .leading, spacing: 8) {
                        PhotosPicker(selection: $photoItem, matching: .images) { Label("Chọn ảnh", systemImage: "photo") }
                        Button { camera = true } label: { Label("Chụp ảnh", systemImage: "camera") }
                        if !imageUrl.isEmpty { Button("Bỏ ảnh", role: .destructive) { imageUrl = "" } }
                        if uploading { ProgressView("Đang tải ảnh...") }
                    }
                }
                TextField("Đường dẫn ảnh (tự điền khi chọn / chụp)", text: $imageUrl).textInputAutocapitalization(.never).autocorrectionDisabled().font(.caption)
            }
            Section("Thông tin") {
                TextField("Tên sản phẩm *", text: $name)
                HStack {
                    TextField("Mã SKU *", text: $sku).textInputAutocapitalization(.characters)
                    Button("Tạo mã") { sku = "SP" + String(Fmt.nowMs % 100_000_000) }.font(.caption)
                }
                HStack {
                    TextField("Mã vạch", text: $barcode).keyboardType(.numbersAndPunctuation)
                    Button { scanning = true } label: { Image(systemName: "barcode.viewfinder") }
                    if !barcode.isEmpty && sku.isEmpty { Button("= SKU") { sku = barcode }.font(.caption) }
                }
                TextField("Thương hiệu", text: $brand)
                TextField("Xuất xứ", text: $origin)
                TextField("Dung tích / màu", text: $variant)
                Picker("Đơn vị", selection: $unit) { ForEach(Array(Set(UNITS + [unit])).sorted(), id: \.self) { Text($0).tag($0) } }
                Picker("Danh mục", selection: $categoryId) {
                    Text(CatTree.otherName + " (chưa phân loại)").tag(Int?.none)
                    let tree = CatTree(categories)
                    ForEach(tree.groups) { g in
                        if (tree.children[g.id] ?? []).isEmpty {
                            Text(((g.icon ?? "").isEmpty ? "" : (g.icon ?? "") + " ") + (g.name ?? "")).tag(Int?.some(g.id))
                        } else {
                            Section(((g.icon ?? "").isEmpty ? "" : (g.icon ?? "") + " ") + (g.name ?? "")) {
                                ForEach(tree.children[g.id] ?? []) { c in Text(tree.path(c.id)).tag(Int?.some(c.id)) }
                            }
                        }
                    }
                }
                .pickerStyle(.navigationLink)
            }
            Section("Giá & tồn kho") {
                MoneyField(title: "Giá bán", value: $salePrice)
                if productId == nil && state.can("cost") { MoneyField(title: "Giá vốn", value: $costPrice) }
                IntField(title: "Tồn tối thiểu", value: $minStock)
                Toggle("Quản lý hạn sử dụng", isOn: $trackExpiry)
                if productId == nil && !trackExpiry { IntField(title: "Tồn kho ban đầu", value: $openingStock) }
                if productId == nil && trackExpiry { Text("Hàng có HSD: nhập tồn kho qua Nhập kho (theo lô, có HSD)").font(.caption).foregroundStyle(Theme.muted) }
                Toggle("Đang kinh doanh", isOn: $active)
            }
            Section("Mô tả") { TextField("Mô tả", text: $description, axis: .vertical) }
            Section { PrimaryButton(title: "Lưu sản phẩm", busy: busy, enabled: loaded && !uploading) { save() }.listRowInsets(EdgeInsets()).listRowBackground(Color.clear) }
        }
        .navigationTitle(productId == nil ? "Thêm sản phẩm" : "Sửa sản phẩm").navigationBarTitleDisplayMode(.inline)
        .task { await load() }
        .onValueChange(of: photoItem) { item in
            guard let item else { return }
            Task { if let d = try? await item.loadTransferable(type: Data.self), let img = UIImage(data: d) { upload(img) }; photoItem = nil }
        }
        .fullScreenCover(isPresented: $camera) { CameraPicker { upload($0) }.ignoresSafeArea() }
        .sheet(isPresented: $scanning) { ScannerSheet(title: "Quét mã vạch") { barcode = $0; if sku.isEmpty { sku = $0 } } }
    }
}

/// Quản lý cây danh mục: nhóm lớn (biểu tượng, thứ tự) -> danh mục con
@MainActor
struct CategoriesView: View {
    @EnvironmentObject var state: AppState
    @State private var items: [Category] = []
    @State private var counts: [Int: Int] = [:]
    @State private var form: CategoryDraft?
    @State private var deleting: Category?

    private func load() async {
        items = (try? await Repo.categories()) ?? []
        let ps = (try? await Repo.allProducts()) ?? []
        counts = Dictionary(ps.compactMap { $0.categoryId }.map { ($0, 1) }, uniquingKeysWith: +)
    }
    private func run(_ f: @escaping () async throws -> Void) { Task { do { try await f(); await load() } catch { state.show(error.localizedDescription) } } }
    /// Đổi chỗ trong cùng cấp rồi đánh lại thứ tự 1..n
    private func move(_ list: [Category], _ i: Int, _ d: Int) {
        let j = i + d; guard list.indices.contains(j) else { return }
        var arr = list; arr.swapAt(i, j)
        run { for (k, c) in arr.enumerated() where (c.sortOrder ?? 0) != k + 1 { try await Repo.update("categories", id: c.id, ["sort_order": k + 1]) } }
    }

    var body: some View {
        let tree = CatTree(items)
        List {
            Text("Nhóm lớn hiện ở hàng trên (bán hàng, app khách); danh mục con hiện khi bấm vào nhóm. Sản phẩm chưa có danh mục tự vào nhóm \"Sản phẩm khác\".")
                .font(.caption).foregroundStyle(Theme.muted)
            ForEach(Array(tree.groups.enumerated()), id: \.element.id) { gi, g in
                let kids = tree.children[g.id] ?? []
                Section {
                    ForEach(Array(kids.enumerated()), id: \.element.id) { ci, k in
                        HStack {
                            Text(k.name ?? "")
                            Spacer()
                            Text("\(counts[k.id] ?? 0)").font(.caption).foregroundStyle(Theme.muted)
                            Menu {
                                Button { form = CategoryDraft(category: k) } label: { Label("Sửa / chuyển nhóm", systemImage: "pencil") }
                                if ci > 0 { Button { move(kids, ci, -1) } label: { Label("Lên", systemImage: "arrow.up") } }
                                if ci < kids.count - 1 { Button { move(kids, ci, 1) } label: { Label("Xuống", systemImage: "arrow.down") } }
                                Button(role: .destructive) { deleting = k } label: { Label("Xóa", systemImage: "trash") }
                            } label: { Image(systemName: "ellipsis.circle").foregroundStyle(Theme.muted) }
                        }
                    }
                } header: {
                    HStack(spacing: 8) {
                        Text((g.icon ?? "").isEmpty ? "•" : (g.icon ?? "")).font(.title3)
                            .frame(width: 36, height: 36).background(Theme.accentSoft, in: Circle())
                        VStack(alignment: .leading, spacing: 1) {
                            Text(g.name ?? "").font(.subheadline.bold()).foregroundStyle(Theme.ink).textCase(nil)
                            Text("\((counts[g.id] ?? 0) + kids.reduce(0) { $0 + (counts[$1.id] ?? 0) }) sản phẩm" + (kids.isEmpty ? "" : " • \(kids.count) danh mục con"))
                                .font(.caption2).foregroundStyle(Theme.muted).textCase(nil)
                        }
                        Spacer()
                        Menu {
                            Button { form = CategoryDraft(category: g) } label: { Label("Sửa tên / biểu tượng", systemImage: "pencil") }
                            Button { form = CategoryDraft(parentId: g.id, sortOrder: kids.count + 1) } label: { Label("Thêm danh mục con", systemImage: "plus") }
                            if gi > 0 { Button { move(tree.groups, gi, -1) } label: { Label("Lên", systemImage: "arrow.up") } }
                            if gi < tree.groups.count - 1 { Button { move(tree.groups, gi, 1) } label: { Label("Xuống", systemImage: "arrow.down") } }
                            Button(role: .destructive) { deleting = g } label: { Label("Xóa nhóm", systemImage: "trash") }
                        } label: { Image(systemName: "ellipsis.circle").font(.title3) }
                    }
                    .padding(.vertical, 4)
                }
            }
        }
        .navigationTitle("Danh mục")
        .toolbar { ToolbarItem(placement: .navigationBarTrailing) { Button { form = CategoryDraft(icon: "🛍️", sortOrder: tree.groups.count + 1) } label: { Label("Thêm nhóm", systemImage: "plus") } } }
        .task { await load() }
        .refreshable { await load() }
        .sheet(item: $form) { d in CategoryFormSheet(draft: d, groups: tree.groups, hasChildren: d.categoryId.map { !(tree.children[$0] ?? []).isEmpty } ?? false) { Task { await load() } } }
        .alert("Xóa danh mục?", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } })) {
            Button("Xóa", role: .destructive) { if let c = deleting { run { try await Repo.delete("categories", id: c.id) } } }
            Button("Hủy", role: .cancel) {}
        } message: {
            let kids = deleting.map { tree.children[$0.id]?.count ?? 0 } ?? 0
            Text("Sản phẩm trong \"\(deleting?.name ?? "")\" chuyển sang \"Sản phẩm khác\"." + (kids > 0 ? " \(kids) danh mục con sẽ thành nhóm lớn riêng." : ""))
        }
    }
}

struct CategoryDraft: Identifiable {
    let id = UUID()
    var categoryId: Int?
    var name = ""
    var parentId: Int?
    var icon = ""
    var sortOrder = 0
    init(category c: Category) { categoryId = c.id; name = c.name ?? ""; parentId = c.parentId; icon = c.icon ?? ""; sortOrder = c.sortOrder ?? 0 }
    init(parentId: Int? = nil, icon: String = "", sortOrder: Int = 0) { self.parentId = parentId; self.icon = icon; self.sortOrder = sortOrder }
}

@MainActor
struct CategoryFormSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    @State var draft: CategoryDraft
    let groups: [Category]
    let hasChildren: Bool
    let onSaved: () -> Void
    private let icons = ["💄", "🫧", "✨", "🌸", "🧴", "🎀", "🍯", "🏠", "📦", "👶", "💅", "🧖"]

    var body: some View {
        NavigationStack {
            Form {
                TextField("Tên", text: $draft.name)
                Picker("Thuộc nhóm", selection: $draft.parentId) {
                    Text("(Là nhóm lớn)").tag(Int?.none)
                    ForEach(groups.filter { $0.id != draft.categoryId }) { g in Text(((g.icon ?? "").isEmpty ? "" : (g.icon ?? "") + " ") + (g.name ?? "")).tag(Int?.some(g.id)) }
                }
                .disabled(hasChildren)
                if hasChildren { Text("Nhóm đang có danh mục con nên không chuyển vào nhóm khác được.").font(.caption).foregroundStyle(Theme.muted) }
                if draft.parentId == nil {
                    Section("Biểu tượng") {
                        TextField("Emoji", text: $draft.icon)
                        LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 6), spacing: 8) {
                            ForEach(icons, id: \.self) { e in
                                Button { draft.icon = e } label: {
                                    Text(e).font(.title2).frame(width: 40, height: 40)
                                        .background(draft.icon == e ? Theme.accentSoft : Color.clear, in: Circle())
                                }.buttonStyle(.plain)
                            }
                        }
                    }
                }
            }
            .navigationTitle(draft.categoryId == nil ? (draft.parentId == nil ? "Thêm nhóm lớn" : "Thêm danh mục con") : "Sửa danh mục")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Lưu") { save() }.disabled(draft.name.trimmingCharacters(in: .whitespaces).isEmpty) }
            }
        }
    }

    private func save() {
        var row: [String: Any] = ["name": draft.name.trimmingCharacters(in: .whitespaces), "sort_order": draft.sortOrder,
                                  "icon": draft.parentId == nil ? draft.icon.trimmingCharacters(in: .whitespaces) : ""]
        row["parent_id"] = draft.parentId.map { $0 as Any } ?? NSNull()
        Task {
            do {
                if let id = draft.categoryId { try await Repo.update("categories", id: id, row) } else { let _: Category = try await Repo.insert("categories", row) }
                state.show("Đã lưu"); onSaved(); dismiss()
            } catch { state.show(error.localizedDescription) }
        }
    }
}
