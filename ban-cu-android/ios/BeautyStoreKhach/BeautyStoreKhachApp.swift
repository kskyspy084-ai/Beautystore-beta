import SwiftUI

/// Điểm khởi động app khách hàng BeautyStore (iOS)
@main
struct BeautyStoreKhachApp: App {
    @StateObject private var state = AppState()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(state)
                .tint(Theme.accent)
        }
    }
}

/// Chưa đăng nhập -> màn đăng nhập; đã đăng nhập -> các thẻ chính
@MainActor
struct RootView: View {
    @EnvironmentObject var state: AppState

    var body: some View {
        Group {
            if state.loggedIn { MainTabView() } else { LoginView() }
        }
        .animation(.default, value: state.loggedIn)
    }
}
