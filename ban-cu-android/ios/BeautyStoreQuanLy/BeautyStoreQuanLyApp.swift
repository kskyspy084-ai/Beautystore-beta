import SwiftUI

/// App quản lý bán hàng BeautyStore (iOS) - kết nối thẳng máy chủ Supabase như bản web
@main
struct BeautyStoreQuanLyApp: App {
    @StateObject private var state = AppState()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(state)
                .tint(Theme.accent)
        }
    }
}

@MainActor
struct RootView: View {
    @EnvironmentObject var state: AppState

    var body: some View {
        Group {
            switch state.phase {
            case .loading: ProgressView("Đang tải...").frame(maxWidth: .infinity, maxHeight: .infinity).screenBackground()
            case .login: LoginView()
            case .pending: PendingView(title: "Tài khoản đang chờ duyệt",
                                       message: "Quản trị viên cần kích hoạt tài khoản của bạn (web hoặc app quản lý > Nhân viên). Sau đó mở lại app.")
            case .noProfile: PendingView(title: "Không tìm thấy hồ sơ nhân viên",
                                         message: "Tài khoản này không phải tài khoản nhân viên cửa hàng (có thể là tài khoản app khách).")
            case .ready: MainTabView()
            }
        }
        .toastOverlay()
        .task { if state.phase == .loading { await state.boot() } }
    }
}

@MainActor
struct PendingView: View {
    @EnvironmentObject var state: AppState
    let title: String
    let message: String
    var body: some View {
        VStack(spacing: 16) {
            Image(systemName: "hourglass").font(.system(size: 50)).foregroundStyle(Theme.accent)
            Text(title).font(.title3.bold()).foregroundStyle(Theme.ink)
            Text(message).multilineTextAlignment(.center).foregroundStyle(Theme.muted)
            PrimaryButton(title: "Kiểm tra lại") { Task { state.phase = .loading; await state.boot() } }
            Button("Đăng xuất") { Task { await state.logout() } }
        }
        .padding(30)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .screenBackground()
    }
}
