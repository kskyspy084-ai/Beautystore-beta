import SwiftUI
import UniformTypeIdentifiers

let PERMISSION_PRESETS: [(String, [String])] = [
    ("Thu ngân", ["discount", "reservations"]),
    ("Thu ngân + kho", ["discount", "reservations", "receipts", "stock"]),
    ("Quản lý cửa hàng", ["products", "cost", "receipts", "stock", "orders_cancel", "discount", "reservations", "loyalty", "deals", "posts", "customers_app", "reports"])
]

/// Nhân viên & phân quyền (chỉ quản trị viên)
@MainActor
struct StaffView: View {
    @EnvironmentObject var state: AppState
    @State private var items: [StaffUser] = []
    @State private var editing: StaffUser?
    @State private var creating = false
    @State private var resetting: StaffUser?
    private func load() async { items = (try? await Repo.staffList()) ?? [] }
    private func preset(_ perms: [String]) -> String? { PERMISSION_PRESETS.first { Set($0.1) == Set(perms) }?.0 }
    var body: some View {
        List {
            Text("Quản trị viên có mọi quyền. Nhân viên luôn được bán hàng, xem đơn hàng, sản phẩm, khách hàng; quyền khác bật theo từng người. Máy chủ kiểm tra lại quyền ở mọi thao tác.")
                .font(.caption).foregroundStyle(Theme.muted)
            ForEach(items) { u in
                let me = u.authId == state.user?.authId
                Button { editing = u } label: {
                    VStack(alignment: .leading, spacing: 3) {
                        HStack {
                            Text(u.name + (me ? " (bạn)" : "")).font(.subheadline.bold()).foregroundStyle(Theme.ink)
                            Spacer()
                            StatusTag(text: (u.active ?? false) ? "Hoạt động" : "Chờ duyệt / khóa", fg: (u.active ?? false) ? Theme.success : Theme.warning, bg: (u.active ?? false) ? Theme.successBg : Theme.warningBg)
                        }
                        Text("@\(u.username ?? "") • " + (u.isAdmin ? "Quản trị viên" : (preset(u.permissions ?? []) ?? "Nhân viên"))).font(.caption).foregroundStyle(Theme.muted)
                        if !u.isAdmin && !(u.permissions ?? []).isEmpty {
                            Text((u.permissions ?? []).compactMap { k in PERMISSIONS.first { $0.key == k }?.label }.joined(separator: ", ")).font(.caption2).foregroundStyle(Theme.muted)
                        }
                    }
                }
                .swipeActions {
                    if !me {
                        Button("Xóa", role: .destructive) { Task { do { try await Repo.rpcVoid("admin_remove_staff", ["p_user_id": u.id]); await load() } catch { state.show(error.localizedDescription) } } }
                        Button((u.active ?? false) ? "Khóa" : "Kích hoạt") {
                            Task { do { try await Repo.rpcVoid("admin_save_staff", ["p": ["id": u.id, "role": u.role ?? "STAFF", "permissions": u.permissions ?? [], "active": !(u.active ?? false)] as [String: Any]]); await load() }
                                   catch { state.show(error.localizedDescription) } }
                        }.tint(Theme.warning)
                    }
                    Button("Mật khẩu") { resetting = u }.tint(Theme.accent)
                }
            }
        }
        .navigationTitle("Nhân viên")
        .toolbar { ToolbarItem(placement: .navigationBarTrailing) { Button { creating = true } label: { Image(systemName: "person.badge.plus") } } }
        .task { await load() }
        .refreshable { await load() }
        .sheet(item: $editing) { u in StaffFormSheet(user: u) { Task { await load() } } }
        .sheet(isPresented: $creating) { StaffFormSheet(user: nil) { Task { await load() } } }
        .sheet(item: $resetting) { u in
            PromptSheet(title: "Đặt lại mật khẩu", placeholder: "Mật khẩu mới (ít nhất 6 ký tự)", message: "\(u.name): các thiết bị đang đăng nhập sẽ phải đăng nhập lại.", confirm: "Đặt lại") { pw in
                guard pw.count >= 6 else { state.show("Mật khẩu cần ít nhất 6 ký tự"); return }
                Task { do { try await Repo.rpcVoid("admin_reset_password", ["p_user_id": u.id, "p_password": pw]); state.show("Đã đặt lại mật khẩu") } catch { state.show(error.localizedDescription) } }
            }
        }
    }
}

@MainActor
struct StaffFormSheet: View {
    @EnvironmentObject var state: AppState
    @Environment(\.dismiss) private var dismiss
    let user: StaffUser?
    let onSaved: () -> Void
    @State private var fullName = ""
    @State private var username = ""
    @State private var password = ""
    @State private var role = "STAFF"
    @State private var active = true
    @State private var perms: Set<String> = []
    @State private var busy = false
    private var me: Bool { user?.authId == state.user?.authId }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Họ tên", text: $fullName)
                    if user == nil {
                        TextField("Tên đăng nhập (vd: lan.thungan)", text: $username).textInputAutocapitalization(.never).autocorrectionDisabled()
                        TextField("Mật khẩu ban đầu (ít nhất 6 ký tự)", text: $password).textInputAutocapitalization(.never).autocorrectionDisabled()
                    } else { KV(k: "Tên đăng nhập", v: "@\(user?.username ?? "")") }
                    Picker("Vai trò", selection: $role) { Text("Nhân viên").tag("STAFF"); Text("Quản trị viên").tag("ADMIN") }.pickerStyle(.segmented).disabled(me)
                    Toggle("Đang hoạt động", isOn: $active).disabled(me)
                }
                if role == "STAFF" {
                    Section {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack { ForEach(PERMISSION_PRESETS, id: \.0) { p in Chip(title: p.0, on: Set(p.1) == perms) { perms = Set(p.1) } }
                                Chip(title: "Bỏ hết", on: perms.isEmpty) { perms = [] } }
                        }
                        ForEach(PERMISSIONS, id: \.key) { p in
                            Toggle(isOn: Binding(get: { perms.contains(p.key) }, set: { if $0 { perms.insert(p.key) } else { perms.remove(p.key) } })) {
                                VStack(alignment: .leading) { Text(p.label); Text(p.desc).font(.caption2).foregroundStyle(Theme.muted) }
                            }
                        }
                    } header: { Text("Quyền") } footer: { Text("Mọi nhân viên luôn được: bán hàng, xem đơn hàng, sản phẩm, khách hàng, hạn sử dụng, xác minh tài khoản app khách, giao quà.") }
                }
            }
            .navigationTitle(user == nil ? "Thêm nhân viên" : "Sửa nhân viên").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Hủy") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button(busy ? "Đang lưu..." : (user == nil ? "Tạo" : "Lưu")) { save() }.disabled(busy) }
            }
            .onAppear {
                if let u = user { fullName = u.fullName ?? ""; role = u.role ?? "STAFF"; active = u.active ?? true; perms = Set(u.permissions ?? []) }
            }
        }
    }

    private func save() {
        guard !fullName.trimmingCharacters(in: .whitespaces).isEmpty else { state.show("Vui lòng nhập họ tên"); return }
        busy = true
        Task {
            do {
                var id = user?.id
                if user == nil {
                    let u = username.trimmingCharacters(in: .whitespaces).lowercased()
                    guard u.range(of: "^[a-z0-9._]{3,30}$", options: .regularExpression) != nil else { throw ApiError(message: "Tên đăng nhập 3-30 ký tự: chữ không dấu, số, dấu chấm, gạch dưới") }
                    guard password.count >= 6 else { throw ApiError(message: "Mật khẩu cần ít nhất 6 ký tự") }
                    let authId = try await Api.shared.signUpDetached(email: Config.email(of: u), password: password, meta: ["username": u, "full_name": fullName.trimmingCharacters(in: .whitespaces)])
                    guard let created = try await Repo.staffByAuth(authId) else { throw ApiError(message: "Đã tạo tài khoản nhưng chưa thấy hồ sơ. Tải lại danh sách rồi sửa quyền.") }
                    id = created.id
                }
                try await Repo.rpcVoid("admin_save_staff", ["p": ["id": id ?? 0, "full_name": fullName.trimmingCharacters(in: .whitespaces), "role": role, "active": active,
                                                                  "permissions": role == "ADMIN" ? [String]() : Array(perms)] as [String: Any]])
                state.show(user == nil ? "Đã tạo tài khoản" : "Đã lưu"); onSaved(); dismiss()
            } catch {
                let m = error.localizedDescription
                state.show(m.contains("đã được dùng") || m.lowercased().contains("already") ? "Tên đăng nhập đã có người dùng" : m)
            }
            busy = false
        }
    }
}

/// Cài đặt cửa hàng (quyền settings)
@MainActor
struct SettingsView: View {
    @EnvironmentObject var state: AppState
    @State private var s = StoreSettings()
    @State private var vatText = ""
    @State private var pitText = ""
    @State private var serverStatus = ""
    @State private var busy = false
    var body: some View {
        Form {
            Section("Thông tin hộ kinh doanh (in trên bill, sổ thuế)") {
                TextField("Tên cửa hàng / hộ kinh doanh", text: $s.storeName)
                TextField("Địa chỉ", text: $s.address)
                TextField("Mã số thuế", text: $s.taxCode)
                TextField("Địa điểm kinh doanh (sổ S2a)", text: $s.location)
                TextField("Người đại diện (ký sổ S2a)", text: $s.representative)
            }
            Section("Hóa đơn") {
                TextField("Số điện thoại in trên bill", text: $s.billPhone).keyboardType(.phonePad)
                TextField("Lời cảm ơn cuối bill", text: $s.billFooter)
            }
            Section("Thuế (sổ S2a)") {
                HStack { Text("Thuế GTGT (%)"); TextField("1,5", text: $vatText).keyboardType(.decimalPad).multilineTextAlignment(.trailing) }
                HStack { Text("Thuế TNCN (%)"); TextField("0,5", text: $pitText).keyboardType(.decimalPad).multilineTextAlignment(.trailing) }
                MoneyField(title: "Ngưỡng doanh thu năm", value: $s.threshold)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack { ForEach(PAYMENT_METHODS, id: \.self) { m in Chip(title: m, on: s.taxMethods.contains(m)) { if s.taxMethods.contains(m) { s.taxMethods.removeAll { $0 == m } } else { s.taxMethods.append(m) } } } }
                }
                Text("Hình thức thanh toán mặc định tính vào sổ thuế").font(.caption).foregroundStyle(Theme.muted)
            }
            Section("Hạn sử dụng") { Stepper("Cảnh báo cận date trước \(s.expiryWarningDays) ngày", value: $s.expiryWarningDays, in: 7...365, step: 7) }
            Section("Máy chủ ảnh riêng (Cloudflare R2)") {
                TextField("https://beautystore-anh.<tên>.workers.dev", text: $s.imageServer).textInputAutocapitalization(.never).autocorrectionDisabled().keyboardType(.URL)
                Button("Kiểm tra kết nối") { testServer() }
                if !serverStatus.isEmpty { Text(serverStatus).font(.caption) }
                Text("Để trống: ảnh lưu ở kho ảnh Supabase. Chuyển ảnh cũ sang R2: dùng bản web > Cài đặt.").font(.caption).foregroundStyle(Theme.muted)
            }
            Section { PrimaryButton(title: "Lưu cài đặt", busy: busy) { save() }.listRowInsets(EdgeInsets()).listRowBackground(Color.clear) }
        }
        .navigationTitle("Cài đặt cửa hàng")
        .onAppear {
            s = state.settings
            vatText = String(format: "%g", s.vat).replacingOccurrences(of: ".", with: ",")
            pitText = String(format: "%g", s.pit).replacingOccurrences(of: ".", with: ",")
        }
    }
    private func testServer() {
        let u = s.imageServer.trimmingCharacters(in: CharacterSet(charactersIn: " /"))
        guard u.lowercased().hasPrefix("https://"), let url = URL(string: u + "/health") else { serverStatus = "❌ Địa chỉ phải bắt đầu bằng https://"; return }
        serverStatus = "Đang kiểm tra..."
        Task {
            do {
                let (d, _) = try await URLSession.shared.data(from: url)
                let o = try JSONSerialization.jsonObject(with: d) as? [String: Any]
                serverStatus = (o?["ok"] as? Bool) == true ? "✅ Kết nối được máy chủ ảnh (phiên bản \(o?["version"] ?? ""))" : "❌ " + ((o?["error"] as? String) ?? "Không phải máy chủ ảnh BeautyStore")
            } catch { serverStatus = "❌ Không kết nối được máy chủ ảnh" }
        }
    }
    private func save() {
        guard let vat = Double(vatText.replacingOccurrences(of: ",", with: ".")), let pit = Double(pitText.replacingOccurrences(of: ",", with: ".")), vat >= 0, pit >= 0 else {
            state.show("Thuế suất không hợp lệ"); return
        }
        busy = true
        Task {
            do {
                try await Repo.saveSetting("store_info", ["name": s.storeName.trimmingCharacters(in: .whitespaces), "address": s.address.trimmingCharacters(in: .whitespaces),
                                                         "taxCode": s.taxCode.trimmingCharacters(in: .whitespaces), "location": s.location.trimmingCharacters(in: .whitespaces),
                                                         "representative": s.representative.trimmingCharacters(in: .whitespaces)])
                try await Repo.saveSetting("bill", ["phone": s.billPhone.trimmingCharacters(in: .whitespaces), "footer": s.billFooter.trimmingCharacters(in: .whitespaces)])
                try await Repo.saveSetting("tax", ["vat": vat, "pit": pit, "threshold": s.threshold, "methods": s.taxMethods] as [String: Any])
                try await Repo.saveSetting("expiry_warning_days", String(s.expiryWarningDays))
                try await Repo.saveSetting("image_server", s.imageServer.trimmingCharacters(in: CharacterSet(charactersIn: " /")))
                await state.reloadSettings(); state.show("Đã lưu cài đặt")
            } catch { state.show(error.localizedDescription) }
            busy = false
        }
    }
}

/// Nhập Excel từ ứng dụng Tệp (.xlsx / .csv)
@MainActor
struct ImportView: View {
    @EnvironmentObject var state: AppState
    @State private var kind: ImportKind = .products
    @State private var picking = false
    @State private var fileName = ""
    @State private var rows: [[String: String]] = []
    @State private var plan: ImportPlan?
    @State private var historyMode = true
    @State private var awardPoints = false
    @State private var busy = false
    @State private var progress = ""
    @State private var result = ""
    @State private var error = ""

    private func replan() {
        guard !rows.isEmpty else { return }
        busy = true; error = ""; result = ""
        Task {
            do { plan = try await Importer.plan(kind, rows: rows, fileName: fileName, historyMode: historyMode, awardPoints: awardPoints) }
            catch { self.error = error.localizedDescription; plan = nil }
            busy = false
        }
    }

    var body: some View {
        Form {
            Section {
                Picker("Loại dữ liệu", selection: $kind) { ForEach(ImportKind.allCases) { Text($0.rawValue).tag($0) } }
                Text("Thứ tự nên nhập: Nhà cung cấp → Khách hàng → Hàng hóa → Đơn hàng.").font(.caption).foregroundStyle(Theme.muted)
                Text("Cột bắt buộc: " + (Importer.columns[kind] ?? []).filter(\.2).map(\.1).joined(separator: ", ")).font(.caption)
                Button { picking = true } label: { Label(fileName.isEmpty ? "Chọn file Excel (.xlsx) / CSV" : fileName, systemImage: "doc.badge.plus") }
            }
            if kind == .orders {
                Section("Chế độ nhập đơn hàng") {
                    Picker("", selection: $historyMode) { Text("Chỉ lưu lịch sử").tag(true); Text("Trừ kho như bán thật").tag(false) }.pickerStyle(.segmented)
                    Text(historyMode ? "Không trừ kho, không tích điểm: dùng cho đơn đã bán trước khi nhập tồn kho (VD từ KiotViet)." : "Trừ kho theo lô như bán tại quầy.").font(.caption).foregroundStyle(Theme.muted)
                    if !historyMode { Toggle("Cộng điểm cho khách", isOn: $awardPoints) }
                }
            }
            if !error.isEmpty { Section { Text(error).foregroundStyle(Theme.danger) } }
            if busy { Section { ProgressView(progress.isEmpty ? "Đang kiểm tra..." : progress) } }
            if let p = plan, !busy {
                Section("Kiểm tra (\(rows.count) dòng)") {
                    ForEach(p.summary, id: \.0) { KV(k: $0.0, v: $0.1) }
                    if !p.issues.isEmpty {
                        DisclosureGroup("Cần xem lại (\(p.issues.count))") { ForEach(Array(p.issues.prefix(200).enumerated()), id: \.offset) { Text($0.element).font(.caption) } }
                    }
                    PrimaryButton(title: "Nhập vào hệ thống", enabled: state.can("import")) { apply(p) }.listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
                }
            }
            if !result.isEmpty { Section { Text(result).foregroundStyle(Theme.success) } }
        }
        .navigationTitle("Nhập Excel")
        .onValueChange(of: kind) { _ in rows = []; plan = nil; fileName = ""; result = "" }
        .onValueChange(of: historyMode) { _ in replan() }
        .onValueChange(of: awardPoints) { _ in replan() }
        .fileImporter(isPresented: $picking, allowedContentTypes: [UTType(filenameExtension: "xlsx") ?? .data, .commaSeparatedText, .spreadsheet]) { r in
            guard case .success(let url) = r else { return }
            let ok = url.startAccessingSecurityScopedResource()
            defer { if ok { url.stopAccessingSecurityScopedResource() } }
            do { rows = try Importer.map(try SheetReader.read(url: url), kind); fileName = url.lastPathComponent; replan() }
            catch { self.error = error.localizedDescription; plan = nil }
        }
    }

    private func apply(_ p: ImportPlan) {
        busy = true; progress = "Đang nhập..."
        Task {
            do { result = try await p.apply { msg in Task { @MainActor in progress = msg } }; plan = nil; rows = [] }
            catch { self.error = "Dừng do lỗi: \(error.localizedDescription). Phần đã ghi được giữ nguyên; sửa file rồi nhập lại (bản ghi đã có sẽ được cập nhật, không tạo trùng)." }
            busy = false; progress = ""
        }
    }
}
