import SwiftUI

/// Các thẻ chính ở thanh dưới
enum MainTab: Hashable { case dashboard, pos, products, orders, more }

/// Màn con đẩy vào ngăn điều hướng
enum Route: Hashable {
    case checkout, bill(Int), comingSoon(String)
    case productDetail(Int), productEdit(Int?), categories
    case receipts, receiptDetail(Int), receiptNew
    case suppliers, supplierDetail(Int), expiry
    case orderDetail(Int)
    case customers, customerDetail(Int), appAccounts
    case reservations, reservationDetail(Int), appCodes, deals, loyalty, posts
    case reports, taxBook, importExcel, staff, settings, backup, miniGame
}

/// Trạng thái dùng chung: nhân viên đăng nhập, quyền, cài đặt cửa hàng, giỏ hàng, điều hướng
@MainActor
final class AppState: ObservableObject {
    enum Phase { case loading, login, pending, noProfile, ready }

    @Published var phase: Phase = Api.hasStoredSession ? .loading : .login
    @Published var user: StaffUser?
    @Published var settings = StoreSettings()
    @Published var tab: MainTab = .dashboard
    @Published var dashboardPath = NavigationPath()
    @Published var posPath = NavigationPath()
    @Published var productsPath = NavigationPath()
    @Published var ordersPath = NavigationPath()
    @Published var morePath = NavigationPath()
    @Published var toast: String?

    // Giỏ hàng (giữ khi chuyển thẻ) + dữ liệu bán hàng dùng chung giữa Bán hàng và Thanh toán
    @Published var cart: [CartLine] = []
    @Published var cartCustomer: Customer?
    @Published var stockMap: [Int: SellableStock] = [:]
    @Published var deals: [Deal] = []
    // Đơn tạm đang tiếp tục (nil: đơn mới), thông tin thanh toán đã lưu, số đơn tạm
    @Published var draft: DraftRef?
    @Published var draftExtras: DraftExtras?
    @Published var draftCount = 0

    var isAdmin: Bool { user?.isAdmin ?? false }
    /// Quyền chi tiết (quản trị viên có mọi quyền). Máy chủ luôn kiểm tra lại.
    func can(_ perm: String) -> Bool { isAdmin || (user?.permissions ?? []).contains(perm) }

    func push(_ r: Route) {
        switch tab {
        case .dashboard: dashboardPath.append(r)
        case .pos: posPath.append(r)
        case .products: productsPath.append(r)
        case .orders: ordersPath.append(r)
        case .more: morePath.append(r)
        }
    }

    func show(_ message: String) {
        toast = message
        Task { try? await Task.sleep(nanoseconds: 2_800_000_000); if toast == message { toast = nil } }
    }

    /// Mở app / sau khi đăng nhập: nạp hồ sơ nhân viên + cài đặt cửa hàng
    func boot() async {
        guard let uid = await Api.shared.userId else { phase = .login; return }
        do {
            guard let u = try await Repo.me(authId: uid) else { phase = .noProfile; return }
            user = u
            if !(u.active ?? false) { phase = .pending; return }
            if let s = try? await Repo.settings() { settings = s }
            phase = .ready
        } catch {
            let m = error.localizedDescription
            if m.contains("hết hạn") { await logout() } else { show(m); phase = .login }
        }
    }

    func reloadSettings() async { if let s = try? await Repo.settings() { settings = s } }

    func logout() async {
        await Api.shared.signOut()
        user = nil
        cart = []; cartCustomer = nil; draft = nil; draftExtras = nil; draftCount = 0
        dashboardPath = NavigationPath(); posPath = NavigationPath(); productsPath = NavigationPath(); ordersPath = NavigationPath(); morePath = NavigationPath()
        tab = .dashboard
        phase = .login
    }
}
