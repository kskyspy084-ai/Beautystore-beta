import SwiftUI
import UIKit

/// Màn hóa đơn: xem bill, gửi cho khách (ảnh + nội dung), lưu PDF, in AirPrint
@MainActor
struct BillScreen: View {
    @EnvironmentObject var state: AppState
    let orderId: Int
    let justPaid: Bool
    @State private var order: Order?
    @State private var items: [OrderItem] = []
    @State private var error: String?
    @State private var sharing: [Any]?

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                if let o = order {
                    if justPaid {
                        VStack(spacing: 4) {
                            Image(systemName: "checkmark.circle.fill").font(.system(size: 50)).foregroundStyle(Theme.success)
                            Text("Thanh toán thành công").font(.headline)
                            Text(Fmt.vnd(o.total)).font(.largeTitle.bold()).foregroundStyle(Theme.accent)
                            if o.paymentMethod == "Tiền mặt", (o.amountPaid ?? 0) > (o.total ?? 0) {
                                Text("Tiền thừa trả khách: \(Fmt.vnd((o.amountPaid ?? 0) - (o.total ?? 0)))").font(.headline).foregroundStyle(Theme.success)
                            }
                        }
                    }
                    BillView(order: o, items: items, settings: state.settings)
                        .background(Color.white).clipShape(RoundedRectangle(cornerRadius: 12))
                        .shadow(color: .black.opacity(0.08), radius: 6, y: 2)
                    HStack(spacing: 10) {
                        actionButton("Gửi khách", "square.and.arrow.up") { share(o) }
                        actionButton("Lưu PDF", "doc.richtext") { sharePDF(o) }
                        actionButton("In", "printer") { printBill(o) }
                    }
                } else if let error {
                    Text(error).foregroundStyle(Theme.danger)
                } else { ProgressView().padding(40) }
            }
            .padding(16)
        }
        .screenBackground()
        .navigationTitle(order?.code ?? "Hóa đơn")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            do { let r = try await Repo.order(orderId); order = r.0; items = r.1 } catch { self.error = error.localizedDescription }
        }
        .sheet(isPresented: Binding(get: { sharing != nil }, set: { if !$0 { sharing = nil } })) {
            ActivityView(items: sharing ?? [])
        }
    }

    private func actionButton(_ title: String, _ icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 4) { Image(systemName: icon).font(.title3); Text(title).font(.caption) }
                .frame(maxWidth: .infinity).padding(.vertical, 10)
                .background(Color.white, in: RoundedRectangle(cornerRadius: 12))
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(Theme.line))
        }
    }

    private func renderImage(_ o: Order) -> UIImage? {
        let r = ImageRenderer(content: BillView(order: o, items: items, settings: state.settings).frame(width: 380).background(Color.white))
        r.scale = 3
        return r.uiImage
    }

    private func share(_ o: Order) {
        var list: [Any] = [BillView.text(order: o, items: items, settings: state.settings)]
        if let img = renderImage(o) { list.insert(img, at: 0) }
        sharing = list
    }

    private func sharePDF(_ o: Order) {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("HoaDon-\(o.code ?? String(o.id)).pdf")
        let r = ImageRenderer(content: BillView(order: o, items: items, settings: state.settings).frame(width: 380).background(Color.white))
        r.render { size, draw in
            var box = CGRect(origin: .zero, size: size)
            guard let ctx = CGContext(url as CFURL, mediaBox: &box, nil) else { return }
            ctx.beginPDFPage(nil); draw(ctx); ctx.endPDFPage(); ctx.closePDF()
        }
        sharing = [url]
    }

    private func printBill(_ o: Order) {
        guard let img = renderImage(o) else { return }
        let info = UIPrintInfo(dictionary: nil)
        info.outputType = .grayscale
        info.jobName = "Hóa đơn \(o.code ?? "")"
        let pc = UIPrintInteractionController.shared
        pc.printInfo = info
        pc.printingItem = img
        pc.present(animated: true)
    }
}

/// Mẫu bill (giống bản in của web / Android)
struct BillView: View {
    let order: Order
    let items: [OrderItem]
    let settings: StoreSettings

    struct Merged: Hashable { let name: String; var quantity: Int; let price: Int }
    static func merge(_ items: [OrderItem]) -> [Merged] {
        var out: [Merged] = []
        for it in items {
            if let i = out.firstIndex(where: { $0.name == (it.productName ?? "") && $0.price == it.unitPrice }) { out[i].quantity += it.quantity }
            else { out.append(Merged(name: it.productName ?? "", quantity: it.quantity, price: it.unitPrice)) }
        }
        return out
    }

    var body: some View {
        let o = order
        VStack(alignment: .leading, spacing: 4) {
            Group {
                Text(settings.storeName.isEmpty ? "BeautyStore" : settings.storeName).font(.headline)
                if !settings.address.isEmpty { Text(settings.address).font(.caption) }
                if !settings.billPhone.isEmpty { Text("ĐT: \(settings.billPhone)").font(.caption) }
                if !settings.taxCode.isEmpty { Text("MST: \(settings.taxCode)").font(.caption) }
            }.frame(maxWidth: .infinity)
            Divider()
            Text("HÓA ĐƠN BÁN HÀNG").font(.subheadline.bold()).frame(maxWidth: .infinity)
            pair("Số: \(o.code ?? "")", Fmt.dateTime(o.createdAt))
            Text("Thu ngân: \(o.userName ?? "")").font(.caption)
            Text("Khách hàng: \((o.customerPhone ?? "").isEmpty ? (o.customerName ?? "Khách lẻ") : "\(o.customerName ?? "") - \(o.customerPhone!)")").font(.caption)
            Divider()
            ForEach(BillView.merge(items), id: \.self) { l in
                VStack(alignment: .leading, spacing: 1) {
                    Text(l.name).font(.caption.bold())
                    pair("  \(l.quantity) x \(Fmt.num(l.price))", Fmt.num(l.quantity * l.price))
                }
            }
            Divider()
            pair("Tạm tính", Fmt.num(o.subtotal))
            if (o.discount ?? 0) > 0 { pair("Giảm giá", "-" + Fmt.num(o.discount)) }
            if (o.pointsUsed ?? 0) > 0 { pair("Dùng \(o.pointsUsed!) điểm", "-" + Fmt.num(o.pointMoney)) }
            HStack { Text("TỔNG CỘNG").bold(); Spacer(); Text(Fmt.vnd(o.total)).bold() }.font(.subheadline)
            pair("Thanh toán", o.paymentMethod ?? "")
            if o.paymentMethod == "Tiền mặt", (o.amountPaid ?? 0) > (o.total ?? 0) {
                pair("Khách đưa", Fmt.num(o.amountPaid)); pair("Tiền thừa", Fmt.num((o.amountPaid ?? 0) - (o.total ?? 0)))
            }
            if (o.pointsEarned ?? 0) > 0 { pair("Điểm tích lũy", "+\(o.pointsEarned!)") }
            if o.cancelled { Text("*** HÓA ĐƠN ĐÃ HỦY ***").font(.caption.bold()).frame(maxWidth: .infinity) }
            Divider()
            Text(settings.billFooter.isEmpty ? "Cảm ơn quý khách và hẹn gặp lại!" : settings.billFooter).font(.caption.italic()).frame(maxWidth: .infinity)
        }
        .foregroundStyle(.black)
        .padding(16)
    }

    private func pair(_ l: String, _ r: String) -> some View { HStack { Text(l); Spacer(); Text(r) }.font(.caption) }

    /// Nội dung chữ để dán Zalo / Messenger
    static func text(order o: Order, items: [OrderItem], settings s: StoreSettings) -> String {
        let lines = merge(items).map { "\($0.name)\n  \($0.quantity) x \(Fmt.vnd($0.price)) = \(Fmt.vnd($0.quantity * $0.price))" }.joined(separator: "\n")
        var parts = ["\((s.storeName.isEmpty ? "BeautyStore" : s.storeName).uppercased()) - HÓA ĐƠN BÁN HÀNG", "Mã HĐ: \(o.code ?? "")",
                     "Ngày: \(Fmt.dateTime(o.createdAt))", "--------------------------------", lines, "--------------------------------"]
        if (o.discount ?? 0) > 0 { parts.append("Giảm giá: -\(Fmt.vnd(o.discount))") }
        if (o.pointsUsed ?? 0) > 0 { parts.append("Dùng điểm: -\(Fmt.vnd(o.pointMoney))") }
        parts.append("TỔNG THANH TOÁN: \(Fmt.vnd(o.total))")
        parts.append("Hình thức: \(o.paymentMethod ?? "")")
        if (o.pointsEarned ?? 0) > 0 { parts.append("Điểm tích lũy: +\(o.pointsEarned!)") }
        if o.cancelled { parts.append("*** ĐƠN HÀNG ĐÃ HỦY ***") }
        parts.append(s.billFooter.isEmpty ? "Cảm ơn quý khách và hẹn gặp lại!" : s.billFooter)
        return parts.joined(separator: "\n")
    }
}

/// Bảng chia sẻ của iOS (Zalo, Messenger, AirDrop, Lưu vào Tệp...)
struct ActivityView: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: items, applicationActivities: nil) }
    func updateUIViewController(_ vc: UIActivityViewController, context: Context) {}
}
