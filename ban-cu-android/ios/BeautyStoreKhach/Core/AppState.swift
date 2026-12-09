import SwiftUI

/// Các thẻ chính ở thanh dưới
/// (Thẻ Chat cũ đã gộp thành nút "Hỏi shop"; vị trí đó nay là Giỏ giữ hàng)
enum MainTab: Hashable { case home, catalog, offers, cart, member }

/// Các màn hình con (đẩy vào ngăn điều hướng của thẻ đang mở)
enum Route: Hashable {
    case product(Int), gifts, vouchers, voucher(Int), orders, verify, hold, reservations, reservation(Int), points, chat
}

/// Trạng thái dùng chung: đăng nhập, hồ sơ khách, thông tin shop, giỏ giữ hàng, điều hướng
@MainActor
final class AppState: ObservableObject {
    @Published var loggedIn = Api.hasStoredSession
    @Published var account: Account?
    @Published var store = StoreInfo()
    @Published var holdCart: [HoldItem] = []
    @Published var tab: MainTab = .home
    @Published var homePath = NavigationPath()
    @Published var catalogPath = NavigationPath()
    @Published var offersPath = NavigationPath()
    @Published var memberPath = NavigationPath()
    @Published var cartPath = NavigationPath()
    @Published var toast: String?
    /// Nhóm danh mục cần mở sẵn khi chuyển sang thẻ Sản phẩm (bấm từ trang chủ)
    @Published var catalogGroup: Int?

    var holdCount: Int { holdCart.reduce(0) { $0 + $1.quantity } }

    /// Mở màn con trong thẻ đang chọn
    func push(_ r: Route) {
        switch tab {
        case .home: homePath.append(r)
        case .catalog: catalogPath.append(r)
        case .offers: offersPath.append(r)
        case .cart: cartPath.append(r)
        case .member: memberPath.append(r)
        }
    }

    func show(_ message: String) {
        toast = message
        Task { try? await Task.sleep(nanoseconds: 2_500_000_000); if toast == message { toast = nil } }
    }

    /// Thêm vào giỏ giữ hàng (cùng sản phẩm + cùng ưu đãi thì cộng dồn, không vượt max)
    @discardableResult
    func addToHold(_ item: HoldItem) -> Bool {
        if let i = holdCart.firstIndex(where: { $0.productId == item.productId && $0.dealId == item.dealId }) {
            if holdCart[i].quantity >= holdCart[i].max { return false }
            holdCart[i].quantity = min(holdCart[i].max, holdCart[i].quantity + item.quantity)
        } else {
            guard item.max > 0 else { return false }
            var it = item; it.quantity = min(max(1, item.quantity), item.max)
            holdCart.append(it)
        }
        return true
    }

    @discardableResult
    func refreshAccount() async throws -> Account {
        let a = try await Repo.account()
        account = a
        return a
    }

    /// Vào app: tải thông tin shop + hồ sơ; tài khoản không phải khách / phiên hết hạn -> đăng xuất
    func bootstrap() async {
        if let s = try? await Repo.storeInfo() { store = s }
        do { try await refreshAccount() } catch {
            let m = error.localizedDescription
            if m.contains("khách hàng") || m.contains("hết hạn") { await logout() }
        }
    }

    func logout() async {
        await Api.shared.signOut()
        account = nil
        holdCart = []
        homePath = NavigationPath(); catalogPath = NavigationPath(); offersPath = NavigationPath(); memberPath = NavigationPath(); cartPath = NavigationPath()
        tab = .home
        loggedIn = false
    }
}
