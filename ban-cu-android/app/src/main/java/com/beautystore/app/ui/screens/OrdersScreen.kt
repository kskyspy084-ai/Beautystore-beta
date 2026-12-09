@file:OptIn(ExperimentalMaterial3Api::class)

package com.beautystore.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.beautystore.app.LocalContainer
import com.beautystore.app.LocalUser
import com.beautystore.app.data.*
import com.beautystore.app.ui.components.*
import com.beautystore.app.ui.theme.*
import com.beautystore.app.util.*
import kotlinx.coroutines.launch
import com.beautystore.app.i18n.tr

private const val ORDER_PAGE = 200

@Composable
fun OrdersScreen(nav: NavController) {
    val c = LocalContainer.current
    var preset by rememberSaveable { mutableStateOf(RangePreset.TODAY) }
    var query by rememberSaveable { mutableStateOf("") }
    // Chờ người dùng gõ xong 350 ms mới tìm (tránh truy vấn liên tục trên 300.000 đơn)
    var debounced by remember { mutableStateOf(query) }
    LaunchedEffect(query) {
        kotlinx.coroutines.delay(350)
        debounced = query.trim()
    }
    var limit by remember(preset, debounced) { mutableStateOf(ORDER_PAGE) }
    val range = remember(preset) { preset.range() }
    val orders by remember(range, debounced, limit) { c.repo.orderDao.observePage(range.first, range.second, debounced, limit) }
        .collectAsState(initial = emptyList())
    val summary by remember(range, debounced) { c.repo.orderDao.observeListSummary(range.first, range.second, debounced) }
        .collectAsState(initial = OrderListSummary(0, 0, 0L))

    AppScaffold(title = tr("Đơn hàng")) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SearchField(query, { query = it }, tr("Mã đơn, tên khách, SĐT"), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            RangeChips(
                preset,
                listOf(RangePreset.TODAY, RangePreset.LAST7, RangePreset.THIS_MONTH, RangePreset.LAST_MONTH, RangePreset.ALL)
            ) { preset = it }
            Card(
                Modifier.padding(16.dp).fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("%s đơn thành công", "%,d".format(summary.completedCount)), fontWeight = FontWeight.SemiBold)
                        val cancelled = summary.totalCount - summary.completedCount
                        if (cancelled > 0) Text(tr("%s đơn đã hủy", "%,d".format(cancelled)), style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        summary.completedTotal.vnd(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (orders.isEmpty()) item { EmptyState(tr("Không có đơn hàng trong khoảng thời gian này")) }
                items(orders, key = { it.id }, contentType = { "order" }) { o ->
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Box(Modifier.padding(horizontal = 12.dp)) {
                            OrderRow(o) { nav.navigate("order/${o.id}") }
                        }
                    }
                }
                if (orders.size < summary.totalCount) {
                    item {
                        OutlinedButton(onClick = { limit += ORDER_PAGE }, modifier = Modifier.fillMaxWidth()) {
                            Text(tr("Tải thêm (đang hiện %s / %s đơn)", "%,d".format(orders.size), "%,d".format(summary.totalCount)))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun OrderDetailScreen(nav: NavController, id: Long, justPaid: Boolean = false) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isAdmin = LocalUser.current.role == Role.ADMIN
    val order by remember(id) { c.repo.orderDao.observe(id) }.collectAsState(initial = null)
    val orderItems by remember(id) { c.repo.orderDao.observeItems(id) }.collectAsState(initial = emptyList())
    // Lô hàng đã xuất cho từng dòng (để biết ngày nhập, phiếu nhập)
    var batchMap by remember { mutableStateOf<Map<Long, Batch>>(emptyMap()) }
    LaunchedEffect(orderItems) {
        val ids = orderItems.mapNotNull { it.batchId }.distinct()
        if (ids.isNotEmpty()) batchMap = c.repo.batchDao.getByIds(ids).associateBy { it.id }
    }
    var showCancel by remember { mutableStateOf(false) }
    // Vừa thanh toán xong -> mở ngay bảng gửi / in hóa đơn
    var showBill by rememberSaveable { mutableStateOf(justPaid) }
    var billJustPaid by rememberSaveable { mutableStateOf(justPaid) }
    var reason by remember { mutableStateOf("") }
    val o = order

    AppScaffold(
        title = tr("Chi tiết đơn hàng"),
        onBack = { nav.popBackStack() },
        actions = {
            if (o != null) {
                IconButton(onClick = { billJustPaid = false; showBill = true }) { Icon(Icons.Default.Share, tr("Chia sẻ hóa đơn")) }
            }
        }
    ) { padding ->
        if (o == null) {
            LoadingBox(Modifier.padding(padding))
        } else {
            val cancelled = o.status == OrderStatus.CANCELLED
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(o.code, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                Text(o.createdAt.dateTime(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (cancelled) Tag(tr("Đã hủy"), ColorDanger) else Tag(tr("Hoàn thành"), ColorSuccess)
                        }
                        Spacer(Modifier.height(8.dp))
                        InfoRow(tr("Nhân viên bán"), o.userName)
                        InfoRow(tr("Khách hàng"), tr(o.customerName))
                        if (o.customerPhone.isNotBlank()) InfoRow(tr("Số điện thoại"), o.customerPhone)
                        InfoRow(tr("Thanh toán"), tr(o.paymentMethod))
                        if (o.note.isNotBlank()) InfoRow(tr("Ghi chú"), o.note)
                    }
                }
                item {
                    SectionCard(tr("Sản phẩm (%s)", orderItems.sumOf { it.quantity })) {
                        orderItems.forEachIndexed { i, oi ->
                            if (i > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            Text(oi.productName, fontWeight = FontWeight.SemiBold)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${oi.unitPrice.vnd()} x ${oi.quantity}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(oi.lineAmount.vnd(), fontWeight = FontWeight.Bold)
                            }
                            // Nguồn gốc hàng đã xuất
                            val batch = oi.batchId?.let { batchMap[it] }
                            Column(
                                Modifier
                                    .padding(top = 6.dp)
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), MaterialTheme.shapes.small)
                                    .padding(10.dp)
                            ) {
                                val exp = oi.expiryDate
                                if (oi.lotNumber.isNotBlank() || exp != null) {
                                    Text(
                                        tr("Lô %s", oi.lotNumber.ifBlank { "-" }) + (exp?.let { tr(" • HSD %s", it.date()) } ?: ""),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Text(
                                    tr("Nhà cung cấp: %s", oi.supplierName.ifBlank { tr("Tồn đầu kỳ / không rõ nguồn") }),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (batch != null) {
                                    Text(
                                        tr("Nhập ngày %s", batch.createdAt.date()) +
                                            (if (batch.receiptCode.isNotBlank()) " • ${batch.receiptCode}" else ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isAdmin) {
                                    Spacer(Modifier.height(4.dp))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(tr("Giá vốn %s/sp", oi.unitCost.vnd()), style = MaterialTheme.typography.bodySmall)
                                        if (oi.discountShare > 0) {
                                            Text(tr("Giảm trừ -%s", oi.discountShare.vnd()), style = MaterialTheme.typography.bodySmall, color = ColorDanger)
                                        }
                                    }
                                    val net = oi.lineAmount - oi.discountShare
                                    Text(
                                        tr("Lãi: %s (%s%%)", oi.lineProfit.vnd(), "%.1f".format(marginPercent(oi.lineProfit, net))),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (oi.lineProfit >= 0) ColorSuccess else ColorDanger
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    SectionCard(tr("Thanh toán")) {
                        InfoRow(tr("Tạm tính"), o.subtotal.vnd())
                        if (o.discount > 0) InfoRow(tr("Giảm giá"), "-${o.discount.vnd()}", ColorDanger)
                        if (o.pointsUsed > 0) {
                            InfoRow(tr("Dùng %s điểm", o.pointsUsed), "-${o.pointMoney.vnd()}", ColorDanger)
                        }
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        InfoRow(tr("Tổng thanh toán"), o.total.vnd(), MaterialTheme.colorScheme.primary, bold = true)
                        if (o.amountPaid > o.total) {
                            InfoRow(tr("Khách đưa"), o.amountPaid.vnd())
                            InfoRow(tr("Tiền thừa"), (o.amountPaid - o.total).vnd())
                        }
                        if (o.pointsEarned > 0) InfoRow(tr("Điểm tích lũy"), "+${o.pointsEarned}", ColorSuccess)
                        if (isAdmin) InfoRow(tr("Lãi gộp"), (o.total - o.totalCost).vnd(), ColorSuccess)
                    }
                }
                item {
                    Button(onClick = { billJustPaid = false; showBill = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Share, null)
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Gửi hóa đơn cho khách"))
                    }
                }
                if (isAdmin && !cancelled) {
                    item {
                        OutlinedButton(
                            onClick = { showCancel = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ColorDanger)
                        ) {
                            Icon(Icons.Default.Cancel, null)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Hủy đơn hàng"))
                        }
                    }
                }
            }
        }
    }

    if (showBill && o != null) {
        com.beautystore.app.ui.bill.BillShareSheet(
            order = o,
            items = orderItems,
            justPaid = billJustPaid,
            onDismiss = {
                showBill = false
                // Bán xong bấm "Xong" -> quay về màn bán hàng cho đơn tiếp theo
                if (billJustPaid) nav.popBackStack()
                billJustPaid = false
            }
        )
    }
    if (showCancel && o != null) {
        AlertDialog(
            onDismissRequest = { showCancel = false },
            title = { Text(tr("Hủy đơn %s?", o.code)) },
            text = {
                Column {
                    Text(tr("Tồn kho và IMEI sẽ được trả về kho, điểm tích lũy của khách được điều chỉnh lại."))
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it },
                        label = { Text(tr("Lý do hủy")) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            c.repo.cancelOrder(o.id, reason.trim().ifBlank { tr("Không ghi lý do") })
                            ctx.toast(tr("Đã hủy đơn hàng"))
                            showCancel = false
                        } catch (e: Exception) {
                            ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                        }
                    }
                }) { Text(tr("Xác nhận hủy"), color = ColorDanger) }
            },
            dismissButton = { TextButton(onClick = { showCancel = false }) { Text(tr("Đóng")) } }
        )
    }
}

fun shareInvoice(ctx: Context, o: SaleOrder, orderItems: List<OrderItem>) {
    val text = buildString {
        appendLine(tr("BEAUTYSTORE - HÓA ĐƠN BÁN HÀNG"))
        appendLine(tr("Mã HĐ: %s", o.code))
        appendLine(tr("Ngày: %s", o.createdAt.dateTime()))
        appendLine(tr("Khách hàng: %s %s", tr(o.customerName), o.customerPhone).trim())
        appendLine(tr("NV bán: %s", o.userName))
        appendLine("--------------------------------")
        orderItems.forEach { oi ->
            appendLine(oi.productName)
            appendLine("  ${oi.quantity} x ${oi.unitPrice.vnd()} = ${(oi.quantity * oi.unitPrice).vnd()}")
            oi.expiryDate?.let { appendLine(tr("  HSD: %s", it.date())) }
        }
        appendLine("--------------------------------")
        appendLine(tr("Tạm tính: %s", o.subtotal.vnd()))
        if (o.discount > 0) appendLine(tr("Giảm giá: -%s", o.discount.vnd()))
        if (o.pointsUsed > 0) appendLine(tr("Dùng điểm: -%s", o.pointMoney.vnd()))
        appendLine(tr("TỔNG THANH TOÁN: %s", o.total.vnd()))
        appendLine(tr("Hình thức: %s", tr(o.paymentMethod)))
        if (o.status == OrderStatus.CANCELLED) appendLine(tr("*** ĐƠN HÀNG ĐÃ HỦY ***"))
        appendLine(tr("Cảm ơn quý khách và hẹn gặp lại!"))
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, tr("Hóa đơn %s", o.code))
        putExtra(Intent.EXTRA_TEXT, text)
    }
    ctx.startActivity(Intent.createChooser(intent, tr("Gửi hóa đơn")))
}
