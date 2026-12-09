import SwiftUI
import CoreImage.CIFilterBuiltins

/// Màu sắc giống bản Android
enum Theme {
    static let ink = Color(hex: 0x2B1D24)
    static let muted = Color(hex: 0x6B5B63)
    static let line = Color(hex: 0xEEE3E7)
    static let bg = Color(hex: 0xFBF6F7)
    static let accent = Color(hex: 0xB5174F)
    static let accentSoft = Color(hex: 0xFCE7EF)
    static let goldBg = Color(hex: 0xF4E3BF)
    static let goldInk = Color(hex: 0x6B4A0E)
    static let placeholder = Color(hex: 0xF3E6EC)
    static let success = Color(hex: 0x166534)
    static let successBg = Color(hex: 0xE7F6EC)
    static let danger = Color(hex: 0x9F1239)
    static let warning = Color(hex: 0x9A3412)
    static let warningBg = Color(hex: 0xFFF1E0)
}

extension Color {
    init(hex: UInt32) {
        self.init(.sRGB, red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255, blue: Double(hex & 0xFF) / 255, opacity: 1)
    }
    /// "#D4A017" -> màu (màu hạng thành viên do shop đặt)
    init(hexString: String?, fallback: Color = Theme.accent) {
        let s = (hexString ?? "").trimmingCharacters(in: CharacterSet(charactersIn: "# "))
        if let v = UInt32(s, radix: 16), s.count == 6 { self.init(hex: v) } else { self = fallback }
    }
}

/// Thẻ nền trắng bo góc
struct LineCard<Content: View>: View {
    var padding: CGFloat = 14
    @ViewBuilder var content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 8) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(padding)
            .background(Color.white, in: RoundedRectangle(cornerRadius: 18))
            .overlay(RoundedRectangle(cornerRadius: 18).stroke(Theme.line))
    }
}

/// Nhãn trạng thái nhỏ
@MainActor
struct StatusTag: View {
    let text: String
    var fg: Color = Theme.accent
    var bg: Color = Theme.accentSoft
    var body: some View {
        Text(text).font(.caption.weight(.semibold)).foregroundStyle(fg)
            .padding(.horizontal, 8).padding(.vertical, 3)
            .background(bg, in: Capsule())
    }
}

/// Nhãn giảm giá "-30%"
@MainActor
struct DealBadge: View {
    let percent: Int
    var label: String? = nil
    var body: some View {
        if percent > 0 {
            Text((label.map { $0 + " " } ?? "") + "-\(percent)%")
                .font(.caption2.weight(.bold)).foregroundStyle(.white)
                .padding(.horizontal, 7).padding(.vertical, 3)
                .background(Theme.danger, in: Capsule())
        }
    }
}

/// Ô ảnh sản phẩm: nền + chữ viết tắt; có đường dẫn ảnh thì ảnh phủ lên
@MainActor
struct ProductArt: View {
    let name: String?
    var imageUrl: String? = nil
    var corner: CGFloat = 14
    var initials: String {
        (name ?? "").split(separator: " ").prefix(2).compactMap { $0.first.map { String($0).uppercased() } }.joined()
    }
    var body: some View {
        ZStack {
            Theme.placeholder
            Text(initials).font(.system(size: 22, weight: .heavy)).foregroundStyle(Theme.accent.opacity(0.55))
            if let s = imageUrl, !s.isEmpty, let url = URL(string: s) {
                AsyncImage(url: url) { phase in
                    if let img = phase.image { img.resizable().scaledToFill() } else { Color.clear }
                }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: corner))
    }
}

/// Mã QR (thẻ thành viên BSC:, xác minh BSK:, phiếu quà QT-, đơn giữ hàng GH-)
@MainActor
struct QRCodeView: View {
    let text: String
    var body: some View {
        if let img = QRCodeView.make(text) {
            Image(uiImage: img).interpolation(.none).resizable().scaledToFit()
                .accessibilityLabel("Mã QR")
        }
    }
    static func make(_ text: String) -> UIImage? {
        let f = CIFilter.qrCodeGenerator()
        f.message = Data(text.utf8)
        f.correctionLevel = "M"
        guard let out = f.outputImage?.transformed(by: CGAffineTransform(scaleX: 10, y: 10)),
              let cg = CIContext().createCGImage(out, from: out.extent) else { return nil }
        return UIImage(cgImage: cg)
    }
}

/// Nút chính màu hồng
@MainActor
struct PrimaryButton: View {
    let title: String
    var busy = false
    var enabled = true
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack { if busy { ProgressView().tint(.white) }; Text(title).fontWeight(.semibold) }
                .frame(maxWidth: .infinity).padding(.vertical, 14)
                .background((enabled && !busy) ? Theme.accent : Theme.accent.opacity(0.4), in: RoundedRectangle(cornerRadius: 14))
                .foregroundStyle(.white)
        }
        .disabled(!enabled || busy)
    }
}

/// Tiêu đề khu + nút "Xem tất cả"
@MainActor
struct SectionHeader: View {
    let title: String
    var action: (() -> Void)? = nil
    var body: some View {
        HStack {
            Text(title).font(.headline).foregroundStyle(Theme.ink)
            Spacer()
            if let action { Button("Xem tất cả", action: action).font(.subheadline) }
        }
    }
}

/// Khung trống / lỗi
@MainActor
struct EmptyBox: View {
    let text: String
    var body: some View {
        Text(text).foregroundStyle(Theme.muted).frame(maxWidth: .infinity).padding(.vertical, 30).multilineTextAlignment(.center)
    }
}

/// Thông báo ngắn ở cuối màn hình
@MainActor
struct ToastOverlay: ViewModifier {
    @EnvironmentObject var state: AppState
    func body(content: Content) -> some View {
        content.overlay(alignment: .bottom) {
            if let t = state.toast {
                Text(t).font(.subheadline).foregroundStyle(.white)
                    .padding(.horizontal, 16).padding(.vertical, 10)
                    .background(Theme.ink.opacity(0.9), in: Capsule())
                    .padding(.bottom, 90).padding(.horizontal, 20)
                    .transition(.opacity)
            }
        }
        .animation(.easeInOut, value: state.toast)
    }
}

extension View {
    @MainActor func toastOverlay() -> some View { modifier(ToastOverlay()) }
    /// Nền chung của các màn
    func screenBackground() -> some View { background(Theme.bg.ignoresSafeArea()) }
}
