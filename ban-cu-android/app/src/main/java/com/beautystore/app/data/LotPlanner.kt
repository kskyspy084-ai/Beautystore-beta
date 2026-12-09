package com.beautystore.app.data

/** Một phần của dòng giỏ hàng lấy từ một lô */
data class LotTake(val batch: Batch, val quantity: Int)

/** Kế hoạch xuất lô của một dòng giỏ hàng; [missing] > 0: lô đã chọn / tồn kho không đủ */
data class LinePlan(val takes: List<LotTake>, val missing: Int)

/**
 * Mô phỏng cách xuất lô khi thanh toán (giống hệt app quản lý và máy chủ):
 * dòng đã chọn lô xử lý trước và lấy đúng lô đó; dòng tự động lấy theo hạn gần nhất,
 * trừ phần các dòng trước đã lấy (nhiều dòng cùng sản phẩm không tính trùng lô).
 */
object LotPlanner {
    /** Thứ tự xử lý: dòng đã chọn lô trước, giữ nguyên thứ tự trong giỏ */
    fun processingOrder(lines: List<CartLine>): List<Int> =
        lines.indices.sortedBy { if (lines[it].batchId != null) 0 else 1 }

    /** [lots]: các lô bán được của từng sản phẩm (đã xếp hạn gần nhất trước). Kết quả theo vị trí dòng trong giỏ */
    fun plan(lines: List<CartLine>, lots: Map<Long, List<Batch>>): Map<Int, LinePlan> {
        val used = HashMap<Long, Int>()
        val result = HashMap<Int, LinePlan>()
        for (i in processingOrder(lines)) {
            val line = lines[i]
            val available = lots[line.product.id].orEmpty()
            val takes = ArrayList<LotTake>()
            var need = line.quantity
            val pinned = line.batchId
            if (pinned != null) {
                val b = available.firstOrNull { it.id == pinned }
                if (b != null) {
                    val eff = b.quantity - (used[b.id] ?: 0)
                    val take = minOf(need, eff.coerceAtLeast(0))
                    if (take > 0) { takes += LotTake(b, take); used[b.id] = (used[b.id] ?: 0) + take; need -= take }
                }
            } else {
                for (b in available) {
                    if (need <= 0) break
                    val eff = b.quantity - (used[b.id] ?: 0)
                    if (eff <= 0) continue
                    val take = minOf(need, eff)
                    takes += LotTake(b, take)
                    used[b.id] = (used[b.id] ?: 0) + take
                    need -= take
                }
            }
            result[i] = LinePlan(takes, need)
        }
        return result
    }

    /** Số còn chọn được ở mỗi lô cho dòng [index] = tồn lô - phần các dòng ĐÃ CHỌN LÔ khác đang giữ */
    fun freeForLine(lines: List<CartLine>, index: Int, lots: List<Batch>): Map<Long, Int> {
        val pinnedOthers = HashMap<Long, Int>()
        lines.forEachIndexed { i, l ->
            val b = l.batchId
            if (i != index && b != null && l.product.id == lines[index].product.id) pinnedOthers[b] = (pinnedOthers[b] ?: 0) + l.quantity
        }
        return lots.associate { it.id to (it.quantity - (pinnedOthers[it.id] ?: 0)).coerceAtLeast(0) }
    }
}
