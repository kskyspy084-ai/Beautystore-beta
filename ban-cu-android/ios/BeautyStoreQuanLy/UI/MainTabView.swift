import SwiftUI

/// 5 thẻ chính (giống app Android): Tổng quan, Bán hàng, Sản phẩm, Đơn hàng, Thêm
@MainActor
struct MainTabView: View {
    @EnvironmentObject var state: AppState

    var body: some View {
        TabView(selection: $state.tab) {
            NavigationStack(path: $state.dashboardPath) { DashboardView().withRoutes() }
                .tabItem { Label("Tổng quan", systemImage: "chart.bar") }.tag(MainTab.dashboard)
            NavigationStack(path: $state.posPath) { PosView().withRoutes() }
                .tabItem { Label("Bán hàng", systemImage: "cart") }.tag(MainTab.pos)
                .badge(state.cart.reduce(0) { $0 + $1.quantity })
            NavigationStack(path: $state.productsPath) { ProductsListView().withRoutes() }
                .tabItem { Label("Sản phẩm", systemImage: "shippingbox") }.tag(MainTab.products)
            NavigationStack(path: $state.ordersPath) { OrdersView().withRoutes() }
                .tabItem { Label("Đơn hàng", systemImage: "doc.text") }.tag(MainTab.orders)
            NavigationStack(path: $state.morePath) { MoreView().withRoutes() }
                .tabItem { Label("Thêm", systemImage: "ellipsis.circle") }.tag(MainTab.more)
        }
    }
}

@MainActor
struct RoutesModifier: ViewModifier {
    func body(content: Content) -> some View {
        content.navigationDestination(for: Route.self) { r in
            switch r {
            case .checkout: CheckoutView()
            case .bill(let id): BillScreen(orderId: id, justPaid: false)
            case .comingSoon(let title): ComingSoonView(title: title, phase: 0, features: [])
            case .productDetail(let id): ProductDetailView(productId: id)
            case .productEdit(let id): ProductEditView(productId: id)
            case .categories: CategoriesView()
            case .receipts: ReceiptsView()
            case .receiptDetail(let id): ReceiptDetailView(receiptId: id)
            case .receiptNew: ReceiptNewView()
            case .suppliers: SuppliersView()
            case .supplierDetail(let id): SupplierDetailView(supplierId: id)
            case .expiry: ExpiryView()
            case .orderDetail(let id): OrderDetailView(orderId: id)
            case .customers: CustomersView()
            case .customerDetail(let id): CustomerDetailView(customerId: id)
            case .appAccounts: AppAccountsView()
            case .reservations: ReservationsView()
            case .reservationDetail(let id): ReservationDetailView(reservationId: id)
            case .appCodes: AppCodesView()
            case .deals: DealsView()
            case .loyalty: LoyaltyView()
            case .posts: PostsView()
            case .reports: ReportsView()
            case .taxBook: TaxBookView()
            case .importExcel: ImportView()
            case .staff: StaffView()
            case .settings: SettingsView()
            case .backup: BackupView()
            case .miniGame: GameAdminView()
            }
        }
    }
}

extension View {
    @MainActor func withRoutes() -> some View { modifier(RoutesModifier()) }
}

/// Chức năng đang được chuyển sang iOS ở đợt sau
@MainActor
struct ComingSoonView: View {
    let title: String
    let phase: Int
    let features: [String]
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                LineCard {
                    Label("Đang chuyển sang iOS" + (phase > 0 ? " (đợt \(phase))" : ""), systemImage: "hammer").font(.headline).foregroundStyle(Theme.accent)
                    Text("Trong lúc chờ, dùng chức năng này trên app quản lý Android hoặc bản web: dữ liệu dùng chung.")
                        .font(.subheadline).foregroundStyle(Theme.muted)
                }
                if !features.isEmpty {
                    LineCard {
                        Text("Sẽ có").font(.subheadline.bold())
                        ForEach(features, id: \.self) { f in Label(f, systemImage: "checkmark.circle").font(.subheadline).foregroundStyle(Theme.ink) }
                    }
                }
            }
            .padding(16)
        }
        .screenBackground()
        .navigationTitle(title)
    }
}
