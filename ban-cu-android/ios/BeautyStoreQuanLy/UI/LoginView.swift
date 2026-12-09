import SwiftUI

/// Đăng nhập nhân viên bằng tên đăng nhập (giống Android / web); đăng ký -> chờ quản trị viên duyệt
@MainActor
struct LoginView: View {
    @EnvironmentObject var state: AppState
    @AppStorage("last_login") private var lastLogin = ""
    @State private var register = false
    @State private var fullName = ""
    @State private var login = ""
    @State private var password = ""
    @State private var confirm = ""
    @State private var busy = false
    @State private var error: String?

    private func submit() {
        let u = login.trimmingCharacters(in: .whitespaces).lowercased()
        if register {
            if fullName.trimmingCharacters(in: .whitespaces).isEmpty { error = "Vui lòng nhập họ tên"; return }
            if u.range(of: "^[a-z0-9._]{3,30}$", options: .regularExpression) == nil {
                error = "Tên đăng nhập 3-30 ký tự: chữ không dấu, số, dấu chấm, gạch dưới"; return
            }
            if password != confirm { error = "Mật khẩu nhập lại không khớp"; return }
        }
        if u.isEmpty { error = "Vui lòng nhập tên đăng nhập"; return }
        if password.count < 6 { error = "Mật khẩu cần tối thiểu 6 ký tự"; return }
        error = nil; busy = true
        Task {
            do {
                if register { try await Api.shared.signUp(username: u, fullName: fullName, password: password) }
                else { try await Api.shared.signIn(login: u, password: password) }
                lastLogin = u
                state.phase = .loading
                await state.boot()
            } catch { self.error = error.localizedDescription }
            busy = false
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                VStack(spacing: 6) {
                    Text("🌸").font(.system(size: 56))
                    Text("BeautyStore").font(.largeTitle.bold()).foregroundStyle(Theme.ink)
                    Text("Quản lý bán hàng mỹ phẩm").foregroundStyle(Theme.muted)
                }
                .frame(maxWidth: .infinity).padding(.top, 40).padding(.bottom, 10)
                if register {
                    TextField("Họ tên", text: $fullName).textInputAutocapitalization(.words).modifier(FieldStyle())
                }
                TextField("Tên đăng nhập", text: $login).textInputAutocapitalization(.never).autocorrectionDisabled().modifier(FieldStyle())
                SecureField("Mật khẩu", text: $password).modifier(FieldStyle())
                if register { SecureField("Nhập lại mật khẩu", text: $confirm).modifier(FieldStyle()) }
                if let error { Text(error).foregroundStyle(Theme.danger).font(.subheadline) }
                PrimaryButton(title: register ? "Đăng ký" : "Đăng nhập", busy: busy, action: submit)
                Button(register ? "Đã có tài khoản? Đăng nhập" : "Chưa có tài khoản? Đăng ký") { register.toggle(); error = nil }
                    .frame(maxWidth: .infinity)
                Text(register ? "Người đăng ký đầu tiên của cửa hàng là quản trị viên. Người sau cần quản trị viên duyệt."
                              : "Quên mật khẩu? Nhờ quản trị viên đặt lại ở mục Nhân viên.")
                    .font(.caption).foregroundStyle(Theme.muted).frame(maxWidth: .infinity).multilineTextAlignment(.center)
            }
            .padding(20)
        }
        .screenBackground()
        .scrollDismissesKeyboard(.interactively)
        .onAppear { if login.isEmpty { login = lastLogin } }
    }
}

@MainActor
struct FieldStyle: ViewModifier {
    func body(content: Content) -> some View {
        content.padding(14).background(Color.white, in: RoundedRectangle(cornerRadius: 14))
            .overlay(RoundedRectangle(cornerRadius: 14).stroke(Theme.line))
    }
}
