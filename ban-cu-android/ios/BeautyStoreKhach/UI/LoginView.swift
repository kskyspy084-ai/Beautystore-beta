import SwiftUI

/// Đăng nhập / đăng ký bằng số điện thoại
@MainActor
struct LoginView: View {
    @EnvironmentObject var state: AppState
    @State private var register = false
    @State private var name = ""
    @State private var phone = ""
    @State private var password = ""
    @State private var confirm = ""
    @State private var birthday = ""
    @State private var gender = ""
    @State private var busy = false
    @State private var error: String?

    private var phoneNorm: String { Config.normalizePhone(phone) }

    private func validate() -> String? {
        if register && name.trimmingCharacters(in: .whitespaces).isEmpty { return "Vui lòng nhập họ tên" }
        if !(10...11).contains(phoneNorm.count) { return "Số điện thoại không hợp lệ" }
        if password.count < 6 { return "Mật khẩu cần tối thiểu 6 ký tự" }
        if register && password != confirm { return "Mật khẩu nhập lại không khớp" }
        if register && Birthday.parse(birthday) == nil { return "Ngày sinh không hợp lệ (VD: 14/03/1995 hoặc 14/03)" }
        return nil
    }

    private func submit() {
        if let e = validate() { error = e; return }
        error = nil; busy = true
        Task {
            do {
                if register {
                    try await Api.shared.signUp(phone: phone, fullName: name, password: password,
                                                birthday: Birthday.parse(birthday) ?? "", gender: gender)
                } else {
                    try await Api.shared.signIn(phone: phone, password: password)
                }
                // Tài khoản nhân viên không dùng app khách
                do { try await state.refreshAccount() } catch {
                    let m = error.localizedDescription
                    if m.contains("khách hàng") { await Api.shared.signOut(); throw error }
                }
                state.loggedIn = true
            } catch {
                self.error = error.localizedDescription
            }
            busy = false
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                VStack(spacing: 6) {
                    Text("🌸").font(.system(size: 56))
                    Text("BeautyStore").font(.largeTitle.bold()).foregroundStyle(Theme.ink)
                    Text(register ? "Tạo tài khoản thành viên" : "Đăng nhập thành viên").foregroundStyle(Theme.muted)
                }
                .frame(maxWidth: .infinity).padding(.top, 40).padding(.bottom, 10)

                if register { field("Họ tên", text: $name) }
                field("Số điện thoại", text: $phone, keyboard: .phonePad)
                SecureField("Mật khẩu", text: $password).modifier(FieldStyle())
                if register {
                    SecureField("Nhập lại mật khẩu", text: $confirm).modifier(FieldStyle())
                    VStack(alignment: .leading, spacing: 4) {
                        field("Ngày sinh (không bắt buộc): 14/03/1995 hoặc 14/03", text: Birthday.binding($birthday), keyboard: .numberPad)
                        Text("Để shop gửi ưu đãi sinh nhật cho bạn").font(.caption).foregroundStyle(Theme.muted)
                    }
                    HStack {
                        ForEach(GENDERS, id: \.code) { g in
                            Button { gender = gender == g.code ? "" : g.code } label: {
                                Text(g.label).padding(.horizontal, 14).padding(.vertical, 8)
                                    .background(gender == g.code ? Theme.accentSoft : Color.white, in: Capsule())
                                    .overlay(Capsule().stroke(gender == g.code ? Theme.accent : Theme.line))
                                    .foregroundStyle(gender == g.code ? Theme.accent : Theme.ink)
                            }
                        }
                    }
                }
                if let error { Text(error).foregroundStyle(Theme.danger).font(.subheadline) }
                PrimaryButton(title: register ? "Đăng ký" : "Đăng nhập", busy: busy, action: submit)
                Button(register ? "Đã có tài khoản? Đăng nhập" : "Chưa có tài khoản? Đăng ký") {
                    register.toggle(); error = nil
                }
                .frame(maxWidth: .infinity)
                if !register {
                    Text("Quên mật khẩu? Liên hệ shop để được hỗ trợ đặt lại.")
                        .font(.caption).foregroundStyle(Theme.muted).frame(maxWidth: .infinity)
                }
            }
            .padding(20)
        }
        .screenBackground()
        .scrollDismissesKeyboard(.interactively)
    }

    private func field(_ title: String, text: Binding<String>, keyboard: UIKeyboardType = .default) -> some View {
        TextField(title, text: text).keyboardType(keyboard).textInputAutocapitalization(keyboard == .default ? .words : .never)
            .autocorrectionDisabled().modifier(FieldStyle())
    }
}

/// Ô nhập bo góc
@MainActor
struct FieldStyle: ViewModifier {
    func body(content: Content) -> some View {
        content.padding(14).background(Color.white, in: RoundedRectangle(cornerRadius: 14))
            .overlay(RoundedRectangle(cornerRadius: 14).stroke(Theme.line))
    }
}
