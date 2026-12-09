import SwiftUI
import UniformTypeIdentifiers

/// Thêm > Sao lưu & khôi phục (chỉ quản trị viên).
/// Sao lưu toàn bộ dữ liệu máy chủ thành file .json.gz, gửi về máy tính / Google Drive / Tệp; khôi phục từ file.
@MainActor
struct BackupView: View {
    @EnvironmentObject var state: AppState
    @State private var busy = false
    @State private var progressText = ""
    @State private var progressValue = 0.0
    @State private var files: [URL] = []
    @State private var sharing: URL?
    @State private var picking = false
    @State private var file: Backup.File?
    @State private var compare: [String: Int] = [:]
    @State private var word = ""
    @State private var result: [String: Int]?
    @State private var error: String?

    var body: some View {
        List {
            if !state.isAdmin {
                Text("Chỉ quản trị viên được sao lưu và khôi phục dữ liệu.").foregroundStyle(Theme.muted)
            } else {
                Section {
                    Text("Tải toàn bộ dữ liệu trên máy chủ (sản phẩm, lô, tồn kho, hóa đơn, khách hàng, điểm, nhà cung cấp, khuyến mại, cài đặt) thành một file .json.gz. Sau khi tạo, chọn nơi lưu: Tệp, Google Drive, gửi Zalo / email về máy tính. Ảnh sản phẩm không nằm trong file.")
                        .font(.caption).foregroundStyle(Theme.muted)
                    PrimaryButton(title: "Sao lưu ngay", busy: busy) { doExport() }
                        .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                } header: { Text("Sao lưu") }

                if !files.isEmpty {
                    Section {
                        ForEach(files, id: \.self) { u in
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(u.lastPathComponent).font(.subheadline)
                                    Text("\(Backup.mdate(u).map { Fmt.dateTime(Int($0.timeIntervalSince1970 * 1000)) } ?? "") • \(Fmt.num(Backup.size(u) / 1024)) KB")
                                        .font(.caption).foregroundStyle(Theme.muted)
                                }
                                Spacer()
                                Button { sharing = u } label: { Image(systemName: "square.and.arrow.up") }.buttonStyle(.borderless)
                            }
                            .swipeActions {
                                Button(role: .destructive) { try? FileManager.default.removeItem(at: u); reloadFiles() } label: { Label("Xóa", systemImage: "trash") }
                            }
                        }
                    } header: { Text("Bản sao lưu trong máy") } footer: {
                        Text("Chạm biểu tượng chia sẻ để lưu ra Tệp / Google Drive hoặc gửi về máy tính. Vuốt sang trái để xóa.")
                    }
                }

                Section {
                    Text("Thay TOÀN BỘ dữ liệu trên máy chủ bằng dữ liệu trong file. Tài khoản đăng nhập của nhân viên và khách giữ nguyên. Trước khi khôi phục, app tự sao lưu dữ liệu hiện tại vào máy. Nên khôi phục khi cửa hàng tạm ngừng bán.")
                        .font(.caption).foregroundStyle(Theme.muted)
                    Button { picking = true } label: { Label("Chọn file sao lưu...", systemImage: "folder") }.disabled(busy)
                } header: { Text("Khôi phục") }

                if let f = file {
                    Section {
                        Text(f.name).font(.subheadline.bold())
                        Text("Tạo lúc \(Fmt.dateTime(f.createdAt))\(f.createdBy.isEmpty ? "" : " bởi " + f.createdBy) từ \(sourceName(f.source))")
                            .font(.caption).foregroundStyle(Theme.muted)
                        ForEach(Backup.restoreTables + Backup.referenceTables, id: \.self) { t in
                            if let n = f.counts[t] {
                                HStack {
                                    Text(Backup.label(t)).font(.caption)
                                    Spacer()
                                    Text(Fmt.num(n)).font(.caption.monospacedDigit())
                                    if let c = compare[t] { Text("(hiện \(Fmt.num(c)))").font(.caption).foregroundStyle(Theme.muted) }
                                }
                            }
                        }
                        TextField("Gõ \(Backup.confirmWord) để xác nhận", text: $word)
                            .textInputAutocapitalization(.characters).autocorrectionDisabled()
                        Button(role: .destructive) { doRestore(f) } label: {
                            Label("Khôi phục và thay toàn bộ dữ liệu", systemImage: "arrow.counterclockwise")
                        }
                        .disabled(busy || word.trimmingCharacters(in: .whitespaces).uppercased() != Backup.confirmWord)
                        Button("Hủy") { file = nil; word = "" }.disabled(busy)
                    } header: { Text("File đã chọn") }
                }

                if busy {
                    Section {
                        ProgressView(value: progressValue) { Text(progressText).font(.caption) }
                        Text("Giữ app mở cho tới khi xong.").font(.caption).foregroundStyle(Theme.muted)
                    }
                }
                if let error { Section { Text(error).foregroundStyle(Theme.danger) } }
                if let result {
                    Section {
                        Label("Khôi phục xong", systemImage: "checkmark.circle").foregroundStyle(Theme.success)
                        ForEach(Backup.restoreTables, id: \.self) { t in
                            HStack { Text(Backup.label(t)).font(.caption); Spacer(); Text(Fmt.num(result[t] ?? 0)).font(.caption.monospacedDigit()) }
                        }
                    }
                }
            }
        }
        .navigationTitle("Sao lưu & khôi phục")
        .onAppear { reloadFiles() }
        .interactiveDismissDisabled(busy)
        .navigationBarBackButtonHidden(busy)
        .sheet(isPresented: Binding(get: { sharing != nil }, set: { if !$0 { sharing = nil } })) { if let u = sharing { ActivityView(items: [u]) } }
        .fileImporter(isPresented: $picking, allowedContentTypes: [UTType(filenameExtension: "gz") ?? .data, .json, .data]) { r in
            guard case .success(let url) = r else { return }
            let ok = url.startAccessingSecurityScopedResource()
            defer { if ok { url.stopAccessingSecurityScopedResource() } }
            error = nil; result = nil; word = ""; compare = [:]
            do {
                let f = try Backup.read(url: url)
                file = f
                Task { compare = await Backup.currentCounts() }
            } catch { self.error = error.localizedDescription; file = nil }
        }
    }

    private func sourceName(_ s: String) -> String { s == "android" ? "app Android" : s == "ios" ? "app iPhone" : "bản web" }

    private func reloadFiles() { files = Backup.localFiles() }

    private func setProgress(_ t: String, _ v: Double) {
        Task { @MainActor in progressText = t; progressValue = min(max(v, 0), 1) }
    }

    private func doExport() {
        busy = true; error = nil; result = nil
        UIApplication.shared.isIdleTimerDisabled = true
        Task {
            do {
                let url = try await Backup.export(username: state.user?.username ?? "") { t, v in setProgress(t, v) }
                reloadFiles()
                sharing = url
            } catch { self.error = "Sao lưu không thành công: \(error.localizedDescription)" }
            busy = false
            UIApplication.shared.isIdleTimerDisabled = false
        }
    }

    private func doRestore(_ f: Backup.File) {
        busy = true; error = nil; result = nil
        UIApplication.shared.isIdleTimerDisabled = true
        Task {
            do {
                // 1. Luôn sao lưu dữ liệu hiện tại trước, phòng khi chọn nhầm file
                _ = try await Backup.export(prefix: "beautystore-truoc-khoi-phuc", username: state.user?.username ?? "") { t, v in setProgress("Bước 1/2: " + t, v) }
                reloadFiles()
                // 2. Thay toàn bộ dữ liệu
                result = try await Backup.restore(f) { t, v in setProgress("Bước 2/2: " + t, v) }
                file = nil; word = ""
                await state.reloadSettings()
                state.show("Khôi phục xong")
            } catch {
                self.error = "Khôi phục bị dừng: \(error.localizedDescription). Dữ liệu trên máy chủ có thể chưa đầy đủ. Hãy chọn lại file và khôi phục lần nữa (an toàn khi làm lại), hoặc khôi phục bản \"beautystore-truoc-khoi-phuc\" trong danh sách bản sao lưu."
                reloadFiles()
            }
            busy = false
            UIApplication.shared.isIdleTimerDisabled = false
        }
    }
}
