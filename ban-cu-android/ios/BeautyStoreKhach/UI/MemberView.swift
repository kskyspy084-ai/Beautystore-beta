import SwiftUI

/// Thẻ Thành viên: thẻ QR, điểm, hạng, menu, thông tin cá nhân, đổi mật khẩu, xóa tài khoản, đăng xuất
@MainActor
struct MemberView: View {
    @EnvironmentObject var state: AppState
    @State private var tiers: [TierItem] = []
    @State private var editingProfile = false
    @State private var changingPassword = false
    @State private var confirmLogout = false
    @State private var confirmDelete = false
    @State private var deleting = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if let a = state.account {
                    card(a)
                    if a.isLinked {
                        if !tiers.isEmpty { TierJourney(account: a, tiers: tiers) }
                    } else {
                        LineCard {
                            Text("Xác minh tài khoản tại shop").font(.headline).foregroundStyle(Theme.ink)
                            Text("Đưa mã xác minh cho nhân viên khi mua hàng để xem điểm, tích điểm và đổi quà.")
                                .font(.subheadline).foregroundStyle(Theme.muted)
                            PrimaryButton(title: "Mở mã xác minh") { state.push(.verify) }
                        }
                    }
                    LineCard {
                        HStack {
                            VStack(alignment: .leading, spacing: 4) {
                                Text("Thông tin cá nhân").font(.subheadline.bold()).foregroundStyle(Theme.ink)
                                Text([Birthday.format(a.birthday).isEmpty ? "Chưa có ngày sinh" : "Sinh nhật \(Birthday.format(a.birthday))",
                                      genderLabel(a.gender).isEmpty ? "Chưa có giới tính" : genderLabel(a.gender)].joined(separator: " • "))
                                    .font(.caption).foregroundStyle(Theme.muted)
                            }
                            Spacer()
                            Button("Cập nhật") { editingProfile = true }
                        }
                    }
                } else {
                    ProgressView().frame(maxWidth: .infinity).padding(30)
                }
                LineCard(padding: 4) {
                    menu("bag", "Đơn giữ hàng của tôi") { state.push(.reservations) }
                    Divider()
                    menu("gift", "Đổi quà") { state.push(.gifts) }
                    Divider()
                    menu("ticket", "Quà của tôi") { state.push(.vouchers) }
                    Divider()
                    menu("receipt", "Đơn hàng đã mua") { state.push(.orders) }
                    Divider()
                    menu("clock.arrow.circlepath", "Lịch sử điểm") { state.push(.points) }
                }
                LineCard(padding: 4) {
                    menu("key", "Đổi mật khẩu") { changingPassword = true }
                    Divider()
                    menu("rectangle.portrait.and.arrow.right", "Đăng xuất") { confirmLogout = true }
                    Divider()
                    menu("trash", "Xóa tài khoản", tint: Theme.danger) { confirmDelete = true }
                }
                if !state.store.name.isEmpty {
                    Text("\(state.store.name)\(state.store.address.isEmpty ? "" : " • " + state.store.address)")
                        .font(.caption).foregroundStyle(Theme.muted).frame(maxWidth: .infinity)
                }
            }
            .padding(16)
        }
        .screenBackground()
        .navigationTitle("Thành viên")
        .refreshable { _ = try? await state.refreshAccount() }
        .task {
            _ = try? await state.refreshAccount()
            if tiers.isEmpty { tiers = (try? await Repo.tiers()) ?? [] }
        }
        .sheet(isPresented: $editingProfile) { if let a = state.account { ProfileSheet(account: a) } }
        .sheet(isPresented: $changingPassword) { PasswordSheet() }
        .confirmationDialog("Đăng xuất?", isPresented: $confirmLogout, titleVisibility: .visible) {
            Button("Đăng xuất", role: .destructive) { Task { await state.logout() } }
        } message: { Text("Bạn cần đăng nhập lại bằng số điện thoại và mật khẩu.") }
        .alert("Xóa tài khoản?", isPresented: $confirmDelete) {
            Button("Xóa tài khoản", role: .destructive) { deleteAccount() }
            Button("Hủy", role: .cancel) {}
        } message: {
            Text("Tài khoản app sẽ bị xóa vĩnh viễn và bạn không đăng nhập được nữa. Đơn giữ hàng đang mở sẽ bị hủy. Điểm và lịch sử mua hàng tại shop vẫn được shop lưu theo số điện thoại.")
        }
        .overlay { if deleting { ProgressView("Đang xóa...").padding().background(.regularMaterial, in: RoundedRectangle(cornerRadius: 12)) } }
    }

    private func deleteAccount() {
        deleting = true
        Task {
            do {
                try await Repo.deleteMyAccount()
                await Api.shared.clearSession()
                await state.logout()
            } catch {
                state.show(error.localizedDescription)
            }
            deleting = false
        }
    }

    private func card(_ a: Account) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(a.displayName).font(.title3.bold()).foregroundStyle(.white)
                    Text(a.memberPhone).font(.subheadline).foregroundStyle(.white.opacity(0.85))
                    if Birthday.isToday(a.birthday) { Text("🎂 Chúc mừng sinh nhật!").font(.subheadline.bold()).foregroundStyle(.white) }
                    if a.isLinked, let t = a.tier {
                        Text(t.name ?? "").font(.caption.bold()).padding(.horizontal, 10).padding(.vertical, 4)
                            .background(Color(hexString: t.color, fallback: Theme.goldBg), in: Capsule()).foregroundStyle(.white)
                    }
                }
                Spacer()
                if a.isLinked {
                    QRCodeView(text: "BSC:" + a.memberPhone).frame(width: 112, height: 112)
                        .padding(6).background(Color.white, in: RoundedRectangle(cornerRadius: 12))
                }
            }
            if a.isLinked {
                Text("Đưa mã này cho nhân viên khi thanh toán để tích điểm").font(.caption).foregroundStyle(.white.opacity(0.85))
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading) {
                        Text("Điểm hiện có").font(.caption).foregroundStyle(.white.opacity(0.85))
                        Text(Fmt.num(a.points)).font(.system(size: 32, weight: .bold)).foregroundStyle(.white)
                    }
                    Spacer()
                    Button("Đổi quà ngay") { state.push(.gifts) }
                        .padding(.horizontal, 14).padding(.vertical, 8).background(Color.white, in: Capsule()).foregroundStyle(Theme.accent)
                }
            }
        }
        .padding(18)
        .background(LinearGradient(colors: [Theme.accent, Color(hex: 0xE0457B)], startPoint: .topLeading, endPoint: .bottomTrailing),
                    in: RoundedRectangle(cornerRadius: 22))
    }

    private func menu(_ icon: String, _ title: String, tint: Color = Theme.ink, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon).frame(width: 24).foregroundStyle(tint == Theme.ink ? Theme.accent : tint)
                Text(title).foregroundStyle(tint)
                Spacer()
                Image(systemName: "chevron.right").font(.caption).foregroundStyle(Theme.muted)
            }
            .padding(.horizontal, 12).padding(.vertical, 12).contentShape(Rectangle())
        }.buttonStyle(.plain)
    }
}

/// Hành trình hạng: các mốc chi tiêu, hạng hiện tại, còn bao nhiêu để lên hạng
@MainActor
struct TierJourney: View {
    let account: Account
    let tiers: [TierItem]
    var body: some View {
        LineCard {
            Text("Hành trình hạng").font(.headline).foregroundStyle(Theme.ink)
            Text("Chi tiêu \(Fmt.vnd(account.spend))").font(.subheadline).foregroundStyle(Theme.muted)
            HStack(spacing: 4) {
                ForEach(Array(tiers.enumerated()), id: \.offset) { _, t in
                    let reached = (account.spend ?? 0) >= (t.minSpend ?? 0)
                    VStack(spacing: 4) {
                        Capsule().fill(reached ? Color(hexString: t.color) : Theme.line).frame(height: 6)
                        Text(t.name ?? "").font(.caption2.bold()).foregroundStyle(reached ? Theme.ink : Theme.muted)
                        Text(Fmt.short(t.minSpend)).font(.caption2).foregroundStyle(Theme.muted)
                        Text("x\(Fmt.mult(t.multiplier))").font(.caption2).foregroundStyle(Theme.muted)
                    }.frame(maxWidth: .infinity)
                }
            }
            if let n = account.nextTier, (account.toNext ?? 0) > 0 {
                Text("Mua thêm \(Fmt.vnd(account.toNext)) để lên hạng \(n.name ?? "") (nhân điểm x\(Fmt.mult(n.multiplier)))")
                    .font(.caption).foregroundStyle(Theme.accent)
            }
        }
    }
}

/// Cập nhật ngày sinh / giới tính
@MainActor
struct ProfileSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let account: Account
    @State private var birthday = ""
    @State private var gender = ""
    @State private var busy = false
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                Section("Ngày sinh") {
                    TextField("14/03/1995 hoặc 14/03", text: Birthday.binding($birthday)).keyboardType(.numberPad)
                    Text(Birthday.parse(birthday) == nil ? "Ngày sinh không hợp lệ" : "Không muốn ghi năm thì chỉ nhập ngày/tháng")
                        .font(.caption).foregroundStyle(Birthday.parse(birthday) == nil ? Theme.danger : Theme.muted)
                }
                Section("Giới tính") {
                    Picker("Giới tính", selection: $gender) {
                        Text("Không rõ").tag("")
                        ForEach(GENDERS, id: \.code) { g in Text(g.label).tag(g.code) }
                    }.pickerStyle(.segmented)
                }
                if let error { Text(error).foregroundStyle(Theme.danger) }
            }
            .navigationTitle("Thông tin cá nhân")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Lưu") { save() }.disabled(busy || Birthday.parse(birthday) == nil)
                }
            }
            .onAppear { birthday = Birthday.format(account.birthday); gender = account.gender ?? "" }
        }
    }

    private func save() {
        guard let b = Birthday.parse(birthday) else { return }
        busy = true
        Task {
            do {
                try await Repo.updateProfile(birthday: b, gender: gender)
                _ = try? await state.refreshAccount()
                state.show("Đã cập nhật thông tin")
                dismiss()
            } catch { self.error = error.localizedDescription }
            busy = false
        }
    }
}

/// Đổi mật khẩu
@MainActor
struct PasswordSheet: View {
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
            .navigationTitle("Đổi mật khẩu")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Lưu") { save() }.disabled(busy) }
            }
        }
    }

    private func save() {
        if pw.count < 6 { error = "Mật khẩu cần tối thiểu 6 ký tự"; return }
        if pw != confirm { error = "Mật khẩu nhập lại không khớp"; return }
        busy = true
        Task {
            do { try await Api.shared.changePassword(pw); state.show("Đã đổi mật khẩu"); dismiss() }
            catch { self.error = error.localizedDescription }
            busy = false
        }
    }
}

/// Mã xác minh tài khoản: nhân viên quét để gắn tài khoản với hồ sơ khách tại shop
@MainActor
struct VerifyView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    @State private var code: LinkCode?
    @State private var now = Fmt.nowMs
    @State private var error: String?
    private let tick = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    private var secondsLeft: Int { max(0, ((code?.expiresAt ?? 0) - now) / 1000) }

    private func newCode() async {
        do { code = try await Repo.linkCode(); error = nil } catch { self.error = error.localizedDescription }
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                Text("Đưa mã này cho nhân viên").font(.title3.bold()).foregroundStyle(Theme.ink)
                Text("Nhân viên quét mã để gắn tài khoản với hồ sơ khách tại shop. Sau đó bạn xem được điểm và đổi quà.")
                    .font(.subheadline).foregroundStyle(Theme.muted).multilineTextAlignment(.center)
                if let c = code {
                    QRCodeView(text: c.qr ?? ("BSK:" + (c.code ?? ""))).frame(width: 220, height: 220)
                        .padding(12).background(Color.white, in: RoundedRectangle(cornerRadius: 16))
                        .opacity(secondsLeft > 0 ? 1 : 0.25)
                    Text(c.code ?? "").font(.system(size: 30, weight: .bold, design: .monospaced)).foregroundStyle(Theme.ink)
                    if secondsLeft > 0 {
                        Text(String(format: "Mã còn hiệu lực %d:%02d", secondsLeft / 60, secondsLeft % 60)).foregroundStyle(Theme.muted)
                    } else {
                        Text("Mã đã hết hạn").foregroundStyle(Theme.danger)
                    }
                } else if let error {
                    Text(error).foregroundStyle(Theme.danger)
                } else {
                    ProgressView().padding(40)
                }
                PrimaryButton(title: "Tạo mã mới") { Task { await newCode() } }
            }
            .padding(20)
        }
        .screenBackground()
        .navigationTitle("Xác minh tài khoản")
        .navigationBarTitleDisplayMode(.inline)
        .task { await newCode() }
        .onReceive(tick) { _ in
            now = Fmt.nowMs
            // Mỗi 3 giây hỏi máy chủ: nhân viên đã quét chưa -> báo thành công, quay lại
            if now / 1000 % 3 == 0 {
                Task {
                    if let a = try? await state.refreshAccount(), a.isLinked {
                        state.show("Xác minh thành công! Bạn đã xem được điểm và đổi quà.")
                        dismiss()
                    }
                }
            }
        }
    }
}

/// Lịch sử cộng / trừ điểm
@MainActor
struct PointsHistoryView: View {
    @State private var items: [PointTx] = []
    @State private var loaded = false
    var body: some View {
        List {
            if loaded && items.isEmpty { Text("Chưa có giao dịch điểm").foregroundStyle(Theme.muted) }
            ForEach(items) { t in
                HStack {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(t.label).font(.subheadline.weight(.semibold))
                        if let n = t.note, !n.isEmpty { Text(n).font(.caption).foregroundStyle(Theme.muted) }
                        Text(Fmt.dateTime(t.createdAt)).font(.caption2).foregroundStyle(Theme.muted)
                    }
                    Spacer()
                    VStack(alignment: .trailing) {
                        Text(((t.points ?? 0) >= 0 ? "+" : "") + "\(t.points ?? 0)").font(.headline)
                            .foregroundStyle((t.points ?? 0) >= 0 ? Theme.success : Theme.danger)
                        Text("Còn \(t.balanceAfter ?? 0)").font(.caption2).foregroundStyle(Theme.muted)
                    }
                }
            }
        }
        .navigationTitle("Lịch sử điểm")
        .refreshable { items = (try? await Repo.pointsHistory()) ?? [] }
        .task { items = (try? await Repo.pointsHistory()) ?? []; loaded = true }
    }
}
