import SwiftUI

/// 5 thẻ chính (giống bản Android); mỗi thẻ có ngăn điều hướng riêng
@MainActor
struct MainTabView: View {
    @EnvironmentObject var state: AppState

    var body: some View {
        TabView(selection: $state.tab) {
            NavigationStack(path: $state.homePath) { HomeView().withRoutes() }
                .tabItem { Label("Trang chủ", systemImage: "house") }.tag(MainTab.home)
            NavigationStack(path: $state.catalogPath) { CatalogView().withRoutes() }
                .tabItem { Label("Sản phẩm", systemImage: "square.grid.2x2") }.tag(MainTab.catalog)
            NavigationStack(path: $state.offersPath) { OffersView().withRoutes() }
                .tabItem { Label("Ưu đãi", systemImage: "tag") }.tag(MainTab.offers)
            NavigationStack(path: $state.cartPath) { HoldCartView().withRoutes() }
                .tabItem { Label("Giỏ hàng", systemImage: "bag") }.tag(MainTab.cart)
                .badge(state.holdCount)
            NavigationStack(path: $state.memberPath) { MemberView().withRoutes() }
                .tabItem { Label("Thành viên", systemImage: "person") }.tag(MainTab.member)
        }
        .toastOverlay()
        .task { await state.bootstrap() }
    }
}

/// Gắn các màn con cho một ngăn điều hướng
@MainActor
struct RoutesModifier: ViewModifier {
    func body(content: Content) -> some View {
        content.navigationDestination(for: Route.self) { r in
            switch r {
            case .product(let id): ProductView(productId: id)
            case .gifts: GiftsView()
            case .vouchers: VouchersView()
            case .voucher(let id): VoucherView(redemptionId: id)
            case .orders: OrdersView()
            case .verify: VerifyView()
            case .hold: HoldCartView()
            case .reservations: MyReservationsView()
            case .reservation(let id): ReservationDetailView(reservationId: id)
            case .points: PointsHistoryView()
            case .chat: ChatView()
            }
        }
    }
}

extension View {
    @MainActor func withRoutes() -> some View { modifier(RoutesModifier()) }
}
