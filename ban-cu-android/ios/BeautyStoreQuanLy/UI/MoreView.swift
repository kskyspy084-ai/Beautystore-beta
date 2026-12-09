import SwiftUI

/// Thẻ Thêm: mọi chức năng còn lại (theo quyền), đổi mật khẩu, đăng xuất
@MainActor
struct MoreView: View {
    @EnvironmentObject var state: AppState
    @State private var changingPassword = false
    @State private var confirmLogout = false

    /// (tên, biểu tượng, quyền cần - "" = mọi nhân viên, "admin" = quản trị viên, màn hình)
    private let items: [(String, String, String, Route)] = [
        ("Khách hàng", "person.2", "", .customers), ("Tài khoản app khách", "iphone", "customers_app", .appAccounts),
        ("Nhập kho", "shippingbox.and.arrow.backward", "", .receipts), ("Nhà cung cấp", "building.2", "", .suppliers),
        ("Hạn sử dụng", "calendar.badge.exclamationmark", "", .expiry), ("Đơn giữ hàng", "bag", "", .reservations),
        ("Mã app khách", "qrcode.viewfinder", "", .appCodes), ("Khuyến mại & thanh lý", "tag", "deals", .deals),
        ("Tích điểm & quà tặng", "gift", "", .loyalty), ("Bài đăng & banner", "megaphone", "posts", .posts),
        ("Báo cáo kinh doanh", "chart.pie", "reports", .reports), ("Sổ thuế S2a", "doc.plaintext", "reports", .taxBook),
        ("Nhập Excel", "square.and.arrow.down", "import", .importExcel), ("Danh mục sản phẩm", "folder", "products", .categories),
        ("Nhân viên & phân quyền", "person.badge.key", "admin", .staff), ("Cài đặt cửa hàng", "gearshape", "settings", .settings),
        ("Sao lưu & khôi phục", "externaldrive.badge.timemachine", "admin", .backup),
        ("Mini game Tiến lên", "gamecontroller", "", .miniGame)
    ]

    private func allowed(_ perm: String) -> Bool { perm.isEmpty || (perm == "admin" ? state.isAdmin : state.can(perm)) }

    var body: some View {
        List {
            Section {
                HStack(spacing: 12) {
                    Text((state.user?.name ?? "?").initials).font(.headline).foregroundStyle(.white)
                        .frame(width: 46, height: 46).background(Theme.accent, in: Circle())
                    VStack(alignment: .leading, spacing: 2) {
                        Text(state.user?.name ?? "").font(.headline)
                        Text("@\(state.user?.username ?? "") • \(state.isAdmin ? "Quản trị viên" : "Nhân viên")").font(.caption).foregroundStyle(Theme.muted)
                    }
                }
            }
            Section("Chức năng") {
                ForEach(items.filter { allowed($0.2) }, id: \.0) { it in
                    NavigationLink(value: it.3) { Label(it.0, systemImage: it.1) }
                }
            }
            Section("Tài khoản") {
                Button { changingPassword = true } label: { Label("Đổi mật khẩu", systemImage: "key") }
                Button(role: .destructive) { confirmLogout = true } label: { Label("Đăng xuất", systemImage: "rectangle.portrait.and.arrow.right") }
            }
            Section {
                Text("\(state.settings.storeName.isEmpty ? "BeautyStore" : state.settings.storeName) • dữ liệu trực tiếp trên máy chủ, dùng chung với app Android và web")
                    .font(.caption).foregroundStyle(Theme.muted)
            }
        }
        .navigationTitle("Thêm")
        .refreshable { await state.reloadSettings() }
        .sheet(isPresented: $changingPassword) { StaffPasswordSheet() }
        .confirmationDialog("Đăng xuất?", isPresented: $confirmLogout, titleVisibility: .visible) {
            Button("Đăng xuất", role: .destructive) { Task { await state.logout() } }
        }
    }
}

@MainActor
struct StaffPasswordSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    @State private var pw = ""
    @State private var confirm = ""
    @State private var busy = false
    @State private var error: String?
    var body: some View {
        NavigationStack {
            Form {
                SecureField("Mật khẩu mới (ít nhất 6 ký tự)", text: $pw)
                SecureField("Nhập lại", text: $confirm)
                if let error { Text(error).foregroundStyle(Theme.danger) }
            }
            .navigationTitle("Đổi mật khẩu").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Lưu") {
                        if pw.count < 6 { error = "Mật khẩu cần tối thiểu 6 ký tự"; return }
                        if pw != confirm { error = "Mật khẩu nhập lại không khớp"; return }
                        busy = true
                        Task {
                            do { try await Api.shared.changePassword(pw); state.show("Đã đổi mật khẩu"); dismiss() }
                            catch { self.error = error.localizedDescription }
                            busy = false
                        }
                    }.disabled(busy)
                }
            }
        }
    }
}
