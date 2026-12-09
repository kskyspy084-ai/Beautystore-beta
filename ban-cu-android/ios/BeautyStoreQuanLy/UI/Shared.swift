import SwiftUI
import UIKit

/// Chọn khoảng thời gian (Hôm nay / 7 ngày / Tháng này / Tháng trước / Năm nay)
@MainActor
struct RangeChips: View {
    @Binding var range: DateRange
    var options: [DateRange] = [.today, .week, .month, .lastMonth]
    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack { ForEach(options) { r in Chip(title: r.rawValue, on: range == r) { range = r } } }
        }
    }
}

@MainActor
struct Chip: View {
    let title: String
    let on: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(title).font(.subheadline).padding(.horizontal, 12).padding(.vertical, 7)
                .background(on ? Theme.accentSoft : Color.white, in: Capsule())
                .overlay(Capsule().stroke(on ? Theme.accent : Theme.line))
                .foregroundStyle(on ? Theme.accent : Theme.ink)
        }
    }
}

/// Ô nhập tiền: hiện 1.250.000, lưu số
@MainActor
struct MoneyField: View {
    let title: String
    @Binding var value: Int
    @State private var text = ""
    var body: some View {
        HStack {
            Text(title)
            TextField("0", text: $text).keyboardType(.numberPad).multilineTextAlignment(.trailing)
                .onValueChange(of: text) { v in let n = Fmt.parseMoney(v); value = n; let f = n > 0 ? Fmt.num(n) : ""; if f != v { text = f } }
            Text("đ").foregroundStyle(Theme.muted)
        }
        .onAppear { text = value > 0 ? Fmt.num(value) : "" }
    }
}

/// Ô số nguyên
@MainActor
struct IntField: View {
    let title: String
    @Binding var value: Int
    @State private var text = ""
    var body: some View {
        HStack {
            Text(title)
            TextField("0", text: $text).keyboardType(.numberPad).multilineTextAlignment(.trailing)
                .onValueChange(of: text) { v in value = Int(v.filter(\.isNumber).prefix(9)) ?? 0 }
        }
        .onAppear { text = value != 0 ? String(value) : "" }
    }
}

/// Chọn ngày có thể để trống (mili-giây đầu ngày)
@MainActor
struct OptionalDateField: View {
    let title: String
    @Binding var value: Int?
    var body: some View {
        Toggle(title, isOn: Binding(get: { value != nil }, set: { value = $0 ? (value ?? Fmt.dayStart()) : nil }))
        if let v = value {
            DatePicker("Ngày", selection: Binding(get: { Date(timeIntervalSince1970: Double(v) / 1000) },
                                                   set: { value = Fmt.dayStart($0) }), displayedComponents: .date)
                .environment(\.locale, Locale(identifier: "vi_VN"))
        }
    }
}

/// Chụp ảnh bằng camera của iPhone
struct CameraPicker: UIViewControllerRepresentable {
    let onImage: (UIImage) -> Void
    @Environment(\.dismiss) private var dismiss
    func makeCoordinator() -> Coordinator { Coordinator(self) }
    func makeUIViewController(context: Context) -> UIImagePickerController {
        let p = UIImagePickerController()
        p.sourceType = UIImagePickerController.isSourceTypeAvailable(.camera) ? .camera : .photoLibrary
        p.delegate = context.coordinator
        return p
    }
    func updateUIViewController(_ vc: UIImagePickerController, context: Context) {}
    final class Coordinator: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        let parent: CameraPicker
        init(_ p: CameraPicker) { parent = p }
        func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
            if let img = info[.originalImage] as? UIImage { parent.onImage(img) }
            parent.dismiss()
        }
        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) { parent.dismiss() }
    }
}

/// Chọn sản phẩm: tìm theo tên / SKU / mã vạch hoặc quét mã
@MainActor
struct ProductPickerSheet: View {
    @Environment(\.dismiss) private var dismiss
    let title: String
    let onPick: (Product) -> Void
    @State private var all: [Product] = []
    @State private var term = ""
    @State private var scanning = false
    @State private var loading = true

    private var found: [Product] {
        let t = term.trimmingCharacters(in: .whitespaces)
        guard !t.isEmpty else { return Array(all.prefix(50)) }
        return Array(all.filter { [$0.name, $0.sku, $0.barcode, $0.brand].contains { ($0 ?? "").localizedStandardContains(t) } }.prefix(80))
    }

    var body: some View {
        NavigationStack {
            List {
                if loading { ProgressView() }
                ForEach(found) { p in
                    Button { onPick(p); dismiss() } label: {
                        HStack(spacing: 10) {
                            ProductArt(name: p.name, imageUrl: p.imageUrl, corner: 8).frame(width: 40, height: 40)
                            VStack(alignment: .leading) {
                                Text(p.displayName).foregroundStyle(Theme.ink).lineLimit(2)
                                Text("\(p.sku ?? "") • tồn \(p.stock ?? 0) • \(Fmt.vnd(p.price))").font(.caption).foregroundStyle(Theme.muted)
                            }
                        }
                    }
                }
            }
            .searchable(text: $term, placement: .navigationBarDrawer(displayMode: .always), prompt: "Tên, SKU, mã vạch")
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Đóng") { dismiss() } }
                ToolbarItem(placement: .navigationBarTrailing) { Button { scanning = true } label: { Image(systemName: "barcode.viewfinder") } }
            }
            .sheet(isPresented: $scanning) {
                ScannerSheet(title: "Quét mã sản phẩm") { code in
                    if let p = all.first(where: { $0.barcode == code || ($0.sku ?? "").caseInsensitiveCompare(code) == .orderedSame }) { onPick(p); dismiss() }
                    else { term = code }
                }
            }
            .task { all = (try? await Repo.allProducts()) ?? []; loading = false }
        }
    }
}

/// Chọn nhà cung cấp
@MainActor
struct SupplierPicker: View {
    @Binding var supplierId: Int?
    let suppliers: [Supplier]
    var body: some View {
        Picker("Nhà cung cấp", selection: $supplierId) {
            Text("Không chọn").tag(Int?.none)
            ForEach(suppliers) { s in Text(s.name ?? "").tag(Int?.some(s.id)) }
        }
    }
}

/// Dòng "nhãn: giá trị"
@MainActor
struct KV: View {
    let k: String
    let v: String
    var color: Color = Theme.ink
    var body: some View { HStack { Text(k).foregroundStyle(Theme.muted); Spacer(); Text(v).foregroundStyle(color).multilineTextAlignment(.trailing) }.font(.subheadline) }
}

/// Hộp nhập chữ nhanh (lý do, mật khẩu...)
@MainActor
struct PromptSheet: View {
    @Environment(\.dismiss) private var dismiss
    let title: String
    let placeholder: String
    var message: String = ""
    var keyboard: UIKeyboardType = .default
    var confirm = "Xác nhận"
    let onSubmit: (String) -> Void
    @State private var text = ""
    var body: some View {
        NavigationStack {
            Form {
                if !message.isEmpty { Text(message).font(.subheadline).foregroundStyle(Theme.muted) }
                TextField(placeholder, text: $text).keyboardType(keyboard)
            }
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(confirm) { onSubmit(text); dismiss() } }
            }
        }
        .presentationDetents([.medium])
    }
}

extension View {
    /// Theo dõi giá trị thay đổi: iOS 17+ dùng cách viết mới, iOS 16 dùng cách cũ (không còn cảnh báo "deprecated")
    @ViewBuilder func onValueChange<V: Equatable>(of value: V, perform action: @escaping (V) -> Void) -> some View {
        if #available(iOS 17.0, *) {
            self.onChange(of: value) { _, newValue in action(newValue) }
        } else {
            self.onChange(of: value, perform: action)
        }
    }
}

/// Lọc theo cây danh mục: hàng nhóm lớn (biểu tượng + số sản phẩm), bấm nhóm thì hiện hàng danh mục con
@MainActor
struct CategoryTreeChips: View {
    let tree: CatTree
    let categoryIds: [Int?]
    @Binding var group: Int?
    @Binding var child: Int?
    var body: some View {
        let gCount = Dictionary(categoryIds.map { (tree.groupOf($0), 1) }, uniquingKeysWith: +)
        let cCount = Dictionary(categoryIds.compactMap { $0 }.map { ($0, 1) }, uniquingKeysWith: +)
        let groups = tree.groups.filter { (gCount[$0.id] ?? 0) > 0 }
        let kids = (group.flatMap { tree.children[$0] } ?? []).filter { (cCount[$0.id] ?? 0) > 0 }
        VStack(alignment: .leading, spacing: 6) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    pill("Tất cả", icon: "", count: categoryIds.count, on: group == nil) { group = nil; child = nil }
                    ForEach(groups) { g in pill(g.name ?? "", icon: g.icon ?? "", count: gCount[g.id] ?? 0, on: group == g.id) { group = g.id; child = nil } }
                    if tree.otherId == CatTree.virtualOther, let n = gCount[CatTree.virtualOther], n > 0 {
                        pill(CatTree.otherName, icon: "📦", count: n, on: group == CatTree.virtualOther) { group = CatTree.virtualOther; child = nil }
                    }
                }.padding(.horizontal, 16)
            }
            if kids.count > 1 {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        sub("Tất cả", count: nil, on: child == nil) { child = nil }
                        ForEach(kids) { k in sub(k.name ?? "", count: cCount[k.id] ?? 0, on: child == k.id) { child = k.id } }
                    }.padding(.horizontal, 16)
                }
                .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .animation(.easeInOut(duration: 0.2), value: group)
    }
    private func pill(_ title: String, icon: String, count: Int, on: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 5) {
                if !icon.isEmpty { Text(icon) }
                Text(title).fontWeight(on ? .semibold : .regular)
                Text("\(count)").font(.caption2).foregroundStyle(on ? Theme.accent.opacity(0.8) : Theme.muted)
            }
            .font(.subheadline).padding(.horizontal, 12).padding(.vertical, 7)
            .background(on ? Theme.accentSoft : Color.white, in: Capsule())
            .overlay(Capsule().stroke(on ? Theme.accent : Theme.line))
            .foregroundStyle(on ? Theme.accent : Theme.ink)
        }
    }
    private func sub(_ title: String, count: Int?, on: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 4) {
                Text(title)
                if let count { Text("\(count)").foregroundStyle(Theme.muted) }
            }
            .font(.caption.weight(on ? .semibold : .regular)).padding(.horizontal, 11).padding(.vertical, 5)
            .background(on ? Theme.accent : Color.clear, in: Capsule())
            .overlay(Capsule().stroke(on ? Theme.accent : Theme.line))
            .foregroundStyle(on ? Color.white : Theme.ink)
        }
    }
}
