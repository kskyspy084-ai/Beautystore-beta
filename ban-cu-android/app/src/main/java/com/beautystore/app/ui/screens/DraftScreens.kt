package com.beautystore.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.beautystore.app.AppContainer
import com.beautystore.app.data.*
import com.beautystore.app.i18n.tr
import com.beautystore.app.ui.theme.*
import com.beautystore.app.util.*
import kotlinx.coroutines.flow.first

/**
 * Nạp đơn tạm vào giỏ theo giá / tồn kho / ưu đãi HIỆN TẠI.
 * Trả về các lưu ý (hết hàng, đổi giá, hết ưu đãi...) để báo cho nhân viên.
 */
suspend fun loadDraftIntoCart(c: AppContainer, d: PosDraft): List<String> {
    val notes = mutableListOf<String>()
    val today = Expiry.today()
    val stock = c.repo.batchDao.observeSellable(today).first().associateBy { it.productId }
    val now = System.currentTimeMillis()
    val deals = c.repo.dealDao.observeActive().first().filter { it.applicableAt(now) }.associateBy { it.id }
    val used = mutableMapOf<Long, Int>()
    val dealUsed = mutableMapOf<Long, Int>()
    val lines = mutableListOf<CartLine>()
    fun addLine(n: CartLine) {
        val i = lines.indexOfFirst { it.product.id == n.product.id && it.dealId == n.dealId && it.batchId == n.batchId }
        if (i >= 0) lines[i] = lines[i].copy(quantity = lines[i].quantity + n.quantity) else lines.add(n)
    }
    for (l in d.lines) {
        val p = c.repo.productDao.get(l.productId)
        if (p == null || !p.active) { notes += tr("%s: đã ngừng bán", l.name.ifBlank { "#${l.productId}" }); continue }
        val avail = ((stock[p.id]?.qty ?: 0) - (used[p.id] ?: 0)).coerceAtLeast(0)
        var qty = minOf(l.qty, avail)
        if (qty < l.qty) notes += tr("%s: chỉ còn %s (đơn tạm %s)", p.displayName, avail, l.qty)
        used[p.id] = (used[p.id] ?: 0) + qty
        if (qty <= 0) continue
        if (l.dealId != null) {
            val deal = deals[l.dealId]?.takeIf { it.dealPrice < p.salePrice }
            val left = if (deal == null) null else deal.remaining?.let { it - (dealUsed[deal.id] ?: 0) }
            if (deal != null && (left == null || left > 0)) {
                val q = if (left == null) qty else minOf(qty, left)
                dealUsed[deal.id] = (dealUsed[deal.id] ?: 0) + q
                addLine(CartLine(p.copy(salePrice = deal.dealPrice), q, deal.id, l.batchId))
                qty -= q
                if (qty > 0) notes += tr("%s: hết suất ưu đãi cho %s sp, tính giá thường", p.displayName, qty)
            } else notes += tr("%s: ưu đãi đã kết thúc, tính giá thường", p.displayName)
        } else if (l.price != p.salePrice) {
            notes += tr("%s: giá đổi %s → %s", p.displayName, l.price.vnd(), p.salePrice.vnd())
        }
        if (qty > 0) addLine(CartLine(p, qty, null, l.batchId))
    }
    val cart = c.cart
    cart.lines.clear()
    cart.lines.addAll(lines)
    cart.customer = d.customerId?.let { c.repo.customerDao.get(it) }
    cart.draftId = d.id
    cart.draftCode = d.code
    cart.draftOwner = if (d.mine) null else d.userName
    cart.extras = DraftExtras(d.discount, d.points, d.method, d.paid, d.note)
    return notes
}

/** Danh sách đơn tạm: nhân viên thấy đơn của mình, quản trị viên thấy tất cả */
@Composable
fun DraftListDialog(
    drafts: List<PosDraft>?,
    currentId: Long?,
    onResume: (PosDraft) -> Unit,
    onDelete: (PosDraft) -> Unit,
    onDismiss: () -> Unit
) {
    var confirm by remember { mutableStateOf<PosDraft?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Đơn tạm (%s)", drafts?.size ?: 0)) },
        text = {
            when {
                drafts == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                drafts.isEmpty() -> Text(tr("Chưa có đơn tạm. Khi đang bán dở, bấm \"Lưu tạm\" ở màn hình thanh toán để lưu lại và tiếp tục sau."))
                else -> LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(drafts, key = { it.id }) { d ->
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(d.code, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    Text(d.total.vnd(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                                Text(
                                    (if (d.customerName.isNotBlank()) "👤 ${d.customerName}" + (if (d.customerPhone.isNotBlank()) " (${d.customerPhone})" else "") else tr("Khách lẻ")) +
                                        " • " + tr("%s sp", d.itemCount),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    (if (d.mine) tr("Của bạn") else tr("Nhân viên: %s", d.userName)) + " • " + tr("lưu %s", d.updatedAt.dateTime()),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    d.lines.joinToString(", ") { "${it.qty} × ${it.name.ifBlank { "#${it.productId}" }}" },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { confirm = d }) { Text(tr("Xóa"), color = ColorDanger) }
                                    Spacer(Modifier.width(4.dp))
                                    Button(onClick = { onResume(d) }, enabled = d.id != currentId) {
                                        Text(if (d.id == currentId) tr("Đang mở") else tr("Tiếp tục"))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Đóng")) } }
    )
    confirm?.let { d ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(tr("Xóa đơn tạm %s?", d.code)) },
            text = { Text(tr("Đơn tạm sẽ bị xóa, không khôi phục được.")) },
            confirmButton = { TextButton(onClick = { onDelete(d); confirm = null }) { Text(tr("Xóa"), color = ColorDanger) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(tr("Thôi")) } }
        )
    }
}
