import Foundation

/// Một dòng giỏ hàng. dealId: dòng giá ưu đãi; batchId: nhân viên đã chọn lô theo HSD trên hộp (nil = tự động)
struct CartLine: Identifiable, Hashable {
    var id: String { "\(product.id)-\(dealId ?? 0)-\(batchId ?? 0)" }
    let product: Product
    var quantity: Int
    var price: Int
    var dealId: Int?
    var batchId: Int?
}

struct LotTake: Hashable { let batch: Batch; let quantity: Int }
struct LinePlan { let takes: [LotTake]; let missing: Int }

/// Mô phỏng xuất lô giống HỆT máy chủ: dòng đã chọn lô xử lý trước và lấy đúng lô đó;
/// dòng tự động lấy hạn gần nhất trước, trừ phần các dòng trước đã lấy.
enum LotPlanner {
    static func plan(_ lines: [CartLine], lots: [Int: [Batch]]) -> [String: LinePlan] {
        var used: [Int: Int] = [:]
        var result: [String: LinePlan] = [:]
        for l in lines.sorted(by: { ($0.batchId != nil ? 0 : 1) < ($1.batchId != nil ? 0 : 1) }) {
            let list = lots[l.product.id] ?? []
            let pool = l.batchId.map { b in list.filter { $0.id == b } } ?? list
            var need = l.quantity
            var takes: [LotTake] = []
            for b in pool where need > 0 {
                let eff = b.quantity - (used[b.id] ?? 0)
                if eff <= 0 { continue }
                let take = min(need, eff)
                takes.append(LotTake(batch: b, quantity: take))
                used[b.id, default: 0] += take
                need -= take
            }
            result[l.id] = LinePlan(takes: takes, missing: need)
        }
        return result
    }

    /// Số còn chọn được ở mỗi lô cho dòng = tồn lô - phần các dòng ĐÃ CHỌN LÔ khác đang giữ
    static func free(for line: CartLine, in lines: [CartLine], lots: [Batch]) -> [Int: Int] {
        var held: [Int: Int] = [:]
        for l in lines where l.id != line.id && l.product.id == line.product.id {
            if let b = l.batchId { held[b, default: 0] += l.quantity }
        }
        var out: [Int: Int] = [:]
        for b in lots { out[b.id] = max(0, b.quantity - (held[b.id] ?? 0)) }
        return out
    }
}
