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

/** Đơn giữ hàng / đặt hàng từ app khách (chế độ máy chủ) */
@Composable
fun ReservationsScreen(nav: NavController, openId: Long = 0L) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(0) }
    val statuses = when (tab) {
        0 -> "PENDING,CONFIRMED"
        1 -> "COMPLETED"
        else -> "CANCELLED,EXPIRED"
    }
    val list by remember(statuses) { c.repo.reservationDao.observe(statuses) }.collectAsState(initial = emptyList())
    var selected by remember { mutableStateOf(if (openId > 0) openId else null) }

    // Mở màn hình: cho máy chủ đánh dấu đơn quá hạn
    LaunchedEffect(Unit) {
        try { c.repo.expireReservations() } catch (e: Exception) { /* mất mạng: dùng dữ liệu đang có */ }
    }

    AppScaffold(title = tr("Đơn giữ hàng"), onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (!c.isCloud) {
                EmptyState(tr("Đơn giữ hàng đến từ app khách hàng nên cần chế độ máy chủ (Thêm › Kết nối máy chủ)."))
                return@Column
            }
            TabRow(selectedTabIndex = tab) {
                listOf(tr("Cần xử lý"), tr("Đã thanh toán"), tr("Hủy / quá hạn")).forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
                }
            }
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (list.isEmpty()) item { EmptyState(if (tab == 0) tr("Không có đơn cần xử lý") else tr("Chưa có đơn")) }
                items(list, key = { it.id }) { r ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(Modifier.fillMaxWidth().clickable { selected = r.id }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(r.code, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.width(8.dp))
                                    ReservationStatusTag(r.status)
                                }
                                Text("${r.customerName} • ${r.customerPhone}", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    tr(ReservationType.label(r.type)) + " • " + r.createdAt.dateTime() +
                                        if (r.open) " • " + tr("giữ đến %s", r.holdUntil.dateTime()) else "",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(r.total.vnd(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }

    selected?.let { id -> ReservationDialog(nav, id) { selected = null } }
}

@Composable
fun ReservationStatusTag(status: String) {
    val color = when (status) {
        ReservationStatus.PENDING -> ColorWarning
        ReservationStatus.CONFIRMED -> MaterialTheme.colorScheme.primary
        ReservationStatus.COMPLETED -> ColorSuccess
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Tag(tr(ReservationStatus.label(status)), color)
}

@Composable
private fun ReservationDialog(nav: NavController, id: Long, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val r by remember(id) { c.repo.reservationDao.observeOne(id) }.collectAsState(initial = null)
    val items by remember(id) { c.repo.reservationDao.observeItems(id) }.collectAsState(initial = emptyList())
    var method by remember { mutableStateOf(PaymentMethod.CASH) }
    var paying by remember { mutableStateOf(false) }
    var cancelling by remember { mutableStateOf(false) }
    var reason by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun act(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { block() } catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) } finally { busy = false }
        }
    }

    val res = r ?: return
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(res.code, modifier = Modifier.weight(1f))
                ReservationStatusTag(res.status)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                InfoRow(tr("Khách hàng"), res.customerName, bold = true)
                InfoRow(tr("Số điện thoại"), res.customerPhone)
                InfoRow(tr("Hình thức"), tr(ReservationType.label(res.type)))
                if (res.type == ReservationType.DELIVERY) InfoRow(tr("Địa chỉ giao"), res.address)
                if (res.note.isNotBlank()) InfoRow(tr("Ghi chú"), res.note)
                InfoRow(tr("Đặt lúc"), res.createdAt.dateTime())
                if (res.open) InfoRow(tr("Giữ hàng đến"), res.holdUntil.dateTime(), ColorWarning)
                if (res.customerId == null) {
                    Text(tr("Khách chưa xác minh tài khoản: hóa đơn sẽ ghi là khách lẻ (không tích điểm)."), style = MaterialTheme.typography.labelSmall, color = ColorWarning)
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                items.forEach { it2 ->
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("${it2.quantity} × ${it2.productName}", style = MaterialTheme.typography.bodyMedium)
                            if (it2.dealId != null) Text(tr("Giá ưu đãi đã chốt"), style = MaterialTheme.typography.labelSmall, color = ColorDanger)
                        }
                        Text((it2.unitPrice * it2.quantity).vnd(), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                InfoRow(tr("Tổng tiền"), res.total.vnd(), MaterialTheme.colorScheme.primary, bold = true)
                if (res.status == ReservationStatus.CANCELLED || res.status == ReservationStatus.EXPIRED) {
                    InfoRow(tr("Lý do"), res.cancelReason)
                }
                res.orderId?.let { oid ->
                    TextButton(onClick = { onDismiss(); nav.navigate("order/$oid") }) { Text(tr("Xem hóa đơn")) }
                }
                if (paying) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text(tr("Khách thanh toán bằng"), style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PaymentMethod.all.forEach { m -> FilterChip(selected = method == m, onClick = { method = m }, label = { Text(tr(m)) }) }
                    }
                    Text(tr("Xác nhận sẽ tạo hóa đơn, trừ kho và tích điểm cho khách."), style = MaterialTheme.typography.labelSmall)
                }
                if (cancelling) {
                    OutlinedTextField(reason, { reason = it }, label = { Text(tr("Lý do hủy")) }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            if (res.open) {
                when {
                    paying -> TextButton(enabled = !busy, onClick = {
                        act {
                            val orderId = c.repo.completeReservation(res.id, method)
                            ctx.toast(tr("Đã thanh toán, tạo hóa đơn"))
                            onDismiss()
                            nav.navigate("order/$orderId?paid=true")
                        }
                    }) { Text(tr("Xác nhận thanh toán")) }
                    cancelling -> TextButton(enabled = !busy, onClick = {
                        act { c.repo.cancelReservation(res.id, reason); ctx.toast(tr("Đã hủy đơn")); onDismiss() }
                    }) { Text(tr("Hủy đơn"), color = ColorDanger) }
                    res.status == ReservationStatus.PENDING -> Row {
                        TextButton(enabled = !busy, onClick = { act { c.repo.acceptReservation(res.id); ctx.toast(tr("Đã nhận đơn")) } }) { Text(tr("Nhận đơn")) }
                        TextButton(enabled = !busy, onClick = { paying = true }) { Text(tr("Thanh toán")) }
                    }
                    else -> TextButton(enabled = !busy, onClick = { paying = true }) { Text(tr("Thanh toán")) }
                }
            } else {
                TextButton(onClick = onDismiss) { Text(tr("Đóng")) }
            }
        },
        dismissButton = {
            if (res.open && !paying && !cancelling) {
                TextButton(enabled = !busy, onClick = { cancelling = true }) { Text(tr("Hủy đơn"), color = ColorDanger) }
            } else if (paying || cancelling) {
                TextButton(enabled = !busy, onClick = { paying = false; cancelling = false }) { Text(tr("Quay lại")) }
            }
        }
    )
}
