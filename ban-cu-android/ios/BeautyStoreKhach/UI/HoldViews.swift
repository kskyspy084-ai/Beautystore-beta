import SwiftUI

/// Nút giỏ giữ hàng (có số lượng) trên thanh tiêu đề
@MainActor
struct HoldCartButton: View {
    @EnvironmentObject var state: AppState
    var body: some View {
        Button { state.tab = .cart } label: {
            ZStack(alignment: .topTrailing) {
                Image(systemName: "bag").font(.title3)
                if state.holdCount > 0 {
                    Text("\(state.holdCount)").font(.caption2.bold()).foregroundStyle(.white)
                        .padding(.horizontal, 5).padding(.vertical, 1).background(Theme.danger, in: Capsule()).offset(x: 10, y: -8)
                }
            }
        }
        .accessibilityLabel("Giỏ giữ hàng")
    }
}

/// Giỏ giữ hàng: chọn số lượng, hình thức nhận, gửi đơn cho shop (không thanh toán trong app)
@MainActor
struct HoldCartView: View {
    @EnvironmentObject var state: AppState
    @State private var type = "PICKUP"
    @State private var address = ""
    @State private var note = ""
    @State private var busy = false

    private var total: Int { state.holdCart.reduce(0) { $0 + $1.price * $1.quantity } }

    var body: some View {
        Form {
            if state.holdCart.isEmpty {
                Section {
                    Text("Giỏ giữ hàng đang trống. Mở sản phẩm và bấm \"Thêm vào giỏ giữ hàng\".").foregroundStyle(Theme.muted)
                    Button("Xem đơn giữ hàng của tôi") { state.push(.reservations) }
                }
            } else {
                Section("Sản phẩm") {
                    ForEach($state.holdCart) { $h in
                        HStack(spacing: 10) {
                            ProductArt(name: h.name, imageUrl: h.imageUrl, corner: 10).frame(width: 56, height: 56)
                            VStack(alignment: .leading, spacing: 3) {
                                Text(h.name).font(.subheadline).lineLimit(2)
                                HStack(spacing: 6) {
                                    Text(Fmt.vnd(h.price)).font(.subheadline.bold()).foregroundStyle(h.dealId != nil ? Theme.danger : Theme.accent)
                                    if h.dealId != nil && h.originalPrice > h.price {
                                        Text(Fmt.vnd(h.originalPrice)).font(.caption2).strikethrough().foregroundStyle(Theme.muted)
                                    }
                                }
                                Stepper("Số lượng: \(h.quantity)", value: $h.quantity, in: 1...max(1, h.max)).font(.caption)
                            }
                        }
                    }
                    .onDelete { state.holdCart.remove(atOffsets: $0) }
                }
                Section("Hình thức nhận hàng") {
                    Picker("Hình thức", selection: $type) {
                        Text("Giữ hàng tại shop").tag("PICKUP")
                        Text("Đặt giao hàng").tag("DELIVERY")
                    }.pickerStyle(.segmented)
                    if type == "DELIVERY" { TextField("Địa chỉ giao hàng", text: $address, axis: .vertical) }
                    TextField("Ghi chú cho shop (không bắt buộc)", text: $note, axis: .vertical)
                    Text(type == "DELIVERY" ? "Shop sẽ liên hệ xác nhận và báo phí giao hàng." : "Shop giữ hàng cho bạn trong 48 giờ, thanh toán khi nhận tại shop.")
                        .font(.caption).foregroundStyle(Theme.muted)
                }
                Section {
                    HStack { Text("Tạm tính"); Spacer(); Text(Fmt.vnd(total)).bold().foregroundStyle(Theme.accent) }
                    PrimaryButton(title: "Gửi đơn cho shop", busy: busy) { send() }
                        .listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
                }
            }
        }
        .navigationTitle("Giỏ giữ hàng")
    }

    private func send() {
        if type == "DELIVERY" && address.trimmingCharacters(in: .whitespaces).isEmpty { state.show("Vui lòng nhập địa chỉ giao hàng"); return }
        busy = true
        Task {
            do {
                let id = try await Repo.createReservation(type: type, address: address, note: note, items: state.holdCart)
                state.holdCart = []
                state.show("Đã gửi đơn cho shop")
                state.push(.reservation(id))
            } catch { state.show(error.localizedDescription) }
            busy = false
        }
    }
}

@MainActor
struct ReservationTag: View {
    let r: MyReservation
    var body: some View {
        switch r.status {
        case "PENDING": StatusTag(text: r.statusLabel, fg: Theme.warning, bg: Theme.warningBg)
        case "CONFIRMED": StatusTag(text: r.statusLabel)
        case "COMPLETED": StatusTag(text: r.statusLabel, fg: Theme.success, bg: Theme.successBg)
        default: StatusTag(text: r.statusLabel, fg: Theme.muted, bg: Theme.line)
        }
    }
}

/// Danh sách đơn giữ hàng / đặt hàng của khách
@MainActor
struct MyReservationsView: View {
    @State private var items: [MyReservation] = []
    @State private var loaded = false
    var body: some View {
        List {
            if loaded && items.isEmpty { Text("Bạn chưa có đơn giữ hàng nào").foregroundStyle(Theme.muted) }
            ForEach(items) { r in
                NavigationLink(value: Route.reservation(r.id)) {
                    VStack(alignment: .leading, spacing: 4) {
                        HStack { Text(r.code ?? "").font(.subheadline.bold()); Spacer(); Text(Fmt.vnd(r.total)).font(.subheadline.bold()).foregroundStyle(Theme.accent) }
                        ReservationTag(r: r)
                        Text("\(r.typeLabel) • \(Fmt.dateTime(r.createdAt))").font(.caption).foregroundStyle(Theme.muted)
                    }
                }
            }
        }
        .navigationTitle("Đơn giữ hàng")
        .refreshable { items = (try? await Repo.myReservations()) ?? [] }
        .task { items = (try? await Repo.myReservations()) ?? []; loaded = true }
    }
}

/// Chi tiết đơn giữ hàng: mã QR (GH-...) để nhân viên quét khi thanh toán, hủy đơn
@MainActor
struct ReservationDetailView: View {
    @EnvironmentObject var state: AppState
    let reservationId: Int
    @State private var r: MyReservation?
    @State private var confirmCancel = false

    var body: some View {
        ScrollView {
            if let r {
                VStack(spacing: 14) {
                    ReservationTag(r: r)
                    if r.isOpen, let code = r.code {
                        QRCodeView(text: code).frame(width: 180, height: 180)
                            .padding(12).background(Color.white, in: RoundedRectangle(cornerRadius: 16))
                        Text(code).font(.system(.title3, design: .monospaced).bold())
                        Text("Đưa mã này cho nhân viên khi đến lấy hàng / nhận hàng").font(.caption).foregroundStyle(Theme.muted)
                        if r.type != "DELIVERY", let h = r.holdUntil { Text("Giữ hàng đến \(Fmt.dateTime(h))").font(.caption).foregroundStyle(Theme.warning) }
                    } else if r.status == "COMPLETED" {
                        Text("Cảm ơn bạn đã mua hàng!").font(.headline).foregroundStyle(Theme.success)
                    } else if let reason = r.cancelReason, !reason.isEmpty {
                        Text("Lý do: \(reason)").foregroundStyle(Theme.muted)
                    }
                    LineCard {
                        Text(r.type == "DELIVERY" ? "Giao tới: \(r.address ?? "")" : "Nhận tại: \(state.store.name.isEmpty ? "shop" : state.store.name)")
                            .font(.subheadline)
                        if let n = r.note, !n.isEmpty { Text("Ghi chú: \(n)").font(.subheadline).foregroundStyle(Theme.muted) }
                        Divider()
                        ForEach(r.items ?? [], id: \.self) { it in
                            HStack {
                                VStack(alignment: .leading) {
                                    Text("\(it.quantity ?? 0) × \(it.productName ?? "")").font(.subheadline)
                                    if it.dealId != nil { Text("Giá ưu đãi").font(.caption2).foregroundStyle(Theme.danger) }
                                }
                                Spacer()
                                Text(Fmt.vnd((it.unitPrice ?? 0) * (it.quantity ?? 0))).font(.subheadline)
                            }
                        }
                        Divider()
                        HStack { Text("Tổng tiền").bold(); Spacer(); Text(Fmt.vnd(r.total)).bold().foregroundStyle(Theme.accent) }
                    }
                    if r.isOpen { Button("Hủy đơn", role: .destructive) { confirmCancel = true } }
                }
                .padding(20)
            } else {
                ProgressView().padding(40)
            }
        }
        .screenBackground()
        .navigationTitle(r?.code ?? "Đơn giữ hàng")
        .navigationBarTitleDisplayMode(.inline)
        .refreshable { await load() }
        .task { await load() }
        .alert("Hủy đơn giữ hàng?", isPresented: $confirmCancel) {
            Button("Hủy đơn", role: .destructive) { cancel() }
            Button("Giữ lại", role: .cancel) {}
        } message: { Text("Sản phẩm và suất ưu đãi sẽ được trả lại cho shop.") }
    }

    private func load() async { r = ((try? await Repo.myReservations()) ?? []).first { $0.id == reservationId } }

    private func cancel() {
        Task {
            do { try await Repo.cancelReservation(reservationId); state.show("Đã hủy đơn"); await load() }
            catch { state.show(error.localizedDescription) }
        }
    }
}
