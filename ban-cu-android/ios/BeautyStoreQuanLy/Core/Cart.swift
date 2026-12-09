import Foundation

/// Giỏ hàng tại quầy (giống web / Android): ưu đãi theo suất, không vượt tồn còn hạn, chọn lô theo HSD
extension AppState {
    func available(_ p: Product) -> Int { stockMap[p.id]?.qty?.value ?? 0 }
    func inCart(_ productId: Int) -> Int { cart.filter { $0.product.id == productId }.reduce(0) { $0 + $1.quantity } }
    func dealQtyInCart(_ dealId: Int) -> Int { cart.filter { $0.dealId == dealId }.reduce(0) { $0 + $1.quantity } }

    /// Ưu đãi đang chạy, còn suất, giá thấp nhất của sản phẩm
    func dealFor(_ p: Product) -> Deal? {
        deals.filter { $0.productId == p.id && ($0.dealPrice ?? 0) > 0 && ($0.dealPrice ?? 0) < p.price && $0.applicable() }
            .min { ($0.dealPrice ?? 0) < ($1.dealPrice ?? 0) }
    }

    private func addLine(_ line: CartLine) {
        if let i = cart.firstIndex(where: { $0.id == line.id }) { cart[i].quantity += line.quantity } else { cart.append(line) }
    }

    /// Thêm 1 sản phẩm vào giỏ
    func addToCart(_ p: Product) {
        if inCart(p.id) + 1 > available(p) { show("\(p.displayName) chỉ còn \(available(p)) sản phẩm còn hạn"); return }
        if let d = dealFor(p) {
            if d.remaining == nil || d.remaining! - dealQtyInCart(d.id) > 0 {
                addLine(CartLine(product: p, quantity: 1, price: d.dealPrice ?? p.price, dealId: d.id, batchId: nil)); return
            }
            show("Đã hết suất ưu đãi, tính giá thường")
        }
        addLine(CartLine(product: p, quantity: 1, price: p.price, dealId: nil, batchId: nil))
    }

    /// Đổi số lượng dòng (0 = xóa dòng); không vượt tồn còn hạn, không vượt suất ưu đãi
    func setQuantity(_ lineId: String, _ qty: Int) {
        guard let i = cart.firstIndex(where: { $0.id == lineId }) else { return }
        let l = cart[i]
        var maxQ = available(l.product) - (inCart(l.product.id) - l.quantity)
        if let dId = l.dealId, let d = deals.first(where: { $0.id == dId }), let rem = d.remaining {
            maxQ = min(maxQ, rem - (dealQtyInCart(dId) - l.quantity))
        }
        let q = min(max(0, qty), max(0, maxQ))
        if q < qty { show("Đã đạt số lượng tối đa còn bán được") }
        if q == 0 { cart.remove(at: i) } else { cart[i].quantity = q }
    }

    /// Chọn lô cho qty sản phẩm của dòng (batchId nil = tự động); chọn ít hơn số lượng dòng thì tách dòng
    func assignLot(_ lineId: String, batchId: Int?, quantity: Int) {
        guard let i = cart.firstIndex(where: { $0.id == lineId }) else { return }
        let l = cart.remove(at: i)
        let q = min(max(1, quantity), l.quantity)
        if q < l.quantity { var rest = l; rest.quantity = l.quantity - q; cart.insert(rest, at: min(i, cart.count)) }
        var moved = l; moved.quantity = q; moved.batchId = batchId
        if let j = cart.firstIndex(where: { $0.id == moved.id }) { cart[j].quantity += q } else { cart.insert(moved, at: min(i + 1, cart.count)) }
    }

    func clearCart() { cart = []; cartCustomer = nil; draft = nil; draftExtras = nil }
}
