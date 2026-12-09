@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.beautystore.customer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.beautystore.customer.appState
import com.beautystore.customer.data.*
import com.beautystore.customer.openTab
import com.beautystore.customer.ui.components.*
import com.beautystore.customer.ui.theme.*
import android.content.Intent
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.launch

/** Nút giỏ giữ hàng có số lượng (đặt trên thanh tiêu đề) */
@Composable
fun HoldCartButton(nav: NavHostController) {
    val st = appState()
    val count = st.holdCount
    IconButton(onClick = { nav.openTab("hold") }) {
        BadgedBox(badge = { if (count > 0) Badge { Text("$count") } }) {
            Icon(Icons.Outlined.ShoppingBag, contentDescription = "Giỏ giữ hàng", tint = Ink)
        }
    }
}

// ===================== GIỎ GIỮ HÀNG =====================

@Composable
fun HoldCartScreen(nav: NavHostController) {
    val st = appState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var delivery by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val cart = st.holdCart
    val total = cart.sumOf { it.price * it.quantity }

    Column(Modifier.fillMaxSize()) {
        AppHeader("Giỏ giữ hàng")   // thẻ ở thanh dưới: không có nút quay lại
        if (cart.isEmpty()) {
            EmptyBox("Giỏ giữ hàng đang trống. Chọn sản phẩm rồi bấm \"Thêm vào giỏ giữ hàng\".")
            TextButton(onClick = { nav.navigate("reservations") }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Xem đơn giữ hàng của tôi") }
            return@Column
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(cart.toList(), key = { "${it.productId}-${it.dealId}" }) { h ->
                val index = cart.indexOf(h)
                LineCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ProductArt(h.name, Modifier.size(56.dp), 10.dp, h.imageUrl)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(h.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            PriceText(h.price, if (h.dealId != null) h.originalPrice else null)
                        }
                        IconButton(onClick = { if (index >= 0) cart.removeAt(index) }) { Icon(Icons.Default.Close, "Bỏ khỏi giỏ", tint = Muted) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Số lượng", color = Muted, modifier = Modifier.weight(1f))
                        IconButton(onClick = { if (index >= 0 && h.quantity > 1) cart[index] = h.copy(quantity = h.quantity - 1) }) { Icon(Icons.Default.Remove, "Bớt") }
                        Text("${h.quantity}", style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = {
                            if (index >= 0) {
                                if (h.quantity < h.max) cart[index] = h.copy(quantity = h.quantity + 1)
                                else ctx.toast(if (h.dealId != null) "Chỉ còn ${h.max} suất ưu đãi" else "Chỉ còn ${h.max} sản phẩm")
                            }
                        }) { Icon(Icons.Default.Add, "Thêm") }
                    }
                }
            }
            item {
                LineCard {
                    Text("Hình thức nhận hàng", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !delivery, onClick = { delivery = false }, label = { Text("Giữ hàng tại shop") })
                        FilterChip(selected = delivery, onClick = { delivery = true }, label = { Text("Đặt giao hàng") })
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (delivery) "Shop gọi xác nhận và giao hàng; thanh toán khi nhận hàng."
                        else "Shop giữ hàng cho bạn 48 giờ; đến shop thanh toán và nhận hàng." +
                            (st.store.address.takeIf { it.isNotBlank() }?.let { "\nĐịa chỉ: $it" } ?: ""),
                        color = Muted, style = MaterialTheme.typography.bodySmall
                    )
                    if (delivery) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(address, { address = it }, label = { Text("Địa chỉ giao hàng") }, minLines = 2, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(note, { note = it.take(300) }, label = { Text("Ghi chú cho shop (không bắt buộc)") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
                }
            }
            item {
                Text("Giá ưu đãi được giữ nguyên khi shop xác nhận thanh toán. Bạn chưa phải trả tiền lúc này.",
                    color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Tạm tính", color = Muted, style = MaterialTheme.typography.bodySmall)
                Text(total.vnd(), color = Accent, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge)
            }
            Button(
                enabled = !busy,
                onClick = {
                    if (delivery && address.isBlank()) { ctx.toast("Vui lòng nhập địa chỉ giao hàng"); return@Button }
                    busy = true
                    scope.launch {
                        try {
                            val id = st.repo.createReservation(if (delivery) "DELIVERY" else "PICKUP", address.trim(), note.trim(), cart.toList())
                            cart.clear()
                            ctx.toast("Đã gửi đơn, shop sẽ xác nhận sớm")
                            nav.navigate("reservation/$id") { popUpTo("hold") { inclusive = true } }
                        } catch (e: Exception) {
                            ctx.toast(e.message ?: "Có lỗi xảy ra")
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.height(50.dp), shape = RoundedCornerShape(14.dp)
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                else Text(if (delivery) "Gửi đơn đặt hàng" else "Gửi đơn giữ hàng")
            }
        }
    }
}

// ===================== ĐƠN GIỮ HÀNG CỦA TÔI =====================

@Composable
private fun ReservationTag(r: MyReservation) {
    when (r.status) {
        "PENDING" -> StatusTag("Chờ xác nhận", Warning, WarningBg)
        "CONFIRMED" -> StatusTag(if (r.type == "DELIVERY") "Đang chuẩn bị" else "Đã giữ hàng", Accent, AccentSoft)
        "COMPLETED" -> StatusTag("Đã thanh toán", Success, SuccessBg)
        else -> StatusTag(if (r.status == "EXPIRED") "Quá hạn" else "Đã hủy", Muted, Color(0xFFF1E7EB))
    }
}

@Composable
fun MyReservationsScreen(nav: NavHostController) {
    val st = appState()
    val scope = rememberCoroutineScope()
    val data = rememberLoad { st.repo.myReservations() }
    var refreshing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        AppHeader("Đơn giữ hàng của tôi", onBack = { nav.popBackStack() }) { HoldCartButton(nav) }
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = {
            refreshing = true
            scope.launch { data.reload(); refreshing = false }
        }) {
            val l = data.data
            when {
                l == null && data.error != null -> ErrorBox(data.error!!, { data.reload() })
                l == null -> LoadingBox()
                l.isEmpty() -> EmptyBox("Bạn chưa giữ hàng hay đặt hàng nào")
                else -> LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(l, key = { it.id }) { r ->
                        LineCard(Modifier.clickable { nav.navigate("reservation/${r.id}") }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(r.code.orEmpty(), style = MaterialTheme.typography.titleSmall)
                                    Text(r.typeLabel + " · " + r.createdAt.dateTime(), color = Muted, style = MaterialTheme.typography.bodySmall)
                                    Text(r.items.orEmpty().joinToString(", ") { "${it.quantity} × ${it.productName.orEmpty()}" },
                                        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(r.total.vnd(), fontWeight = FontWeight.Bold)
                                    ReservationTag(r)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReservationDetailScreen(nav: NavHostController, id: Long) {
    val st = appState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val data = rememberLoad(id) { st.repo.myReservations().firstOrNull { it.id == id } }
    var confirmCancel by remember { mutableStateOf(false) }
    val r = data.data

    Column(Modifier.fillMaxSize()) {
        AppHeader("Đơn giữ hàng", onBack = { nav.popBackStack() })
        when {
            r == null && data.error != null -> ErrorBox(data.error!!, { data.reload() })
            r == null && data.loading -> LoadingBox()
            r == null -> EmptyBox("Không tìm thấy đơn")
            else -> LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                    Column(
                        Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(22.dp)).border(1.dp, Line, RoundedCornerShape(22.dp)).padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ReservationTag(r)
                        Text(r.statusLabel, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                        if (r.open && !r.code.isNullOrBlank()) {
                            QrImage(r.code, 180.dp, "Mã đơn giữ hàng")
                            Text(r.code, style = MaterialTheme.typography.headlineSmall)
                            Text(
                                if (r.type == "DELIVERY") "Shop sẽ liên hệ xác nhận và giao hàng"
                                else "Đưa mã này cho nhân viên khi đến shop · giữ đến " + r.holdUntil.dateTime(),
                                color = Muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center
                            )
                        } else if (r.status == "COMPLETED") {
                            Icon(Icons.Default.CheckCircle, null, tint = Success, modifier = Modifier.size(52.dp))
                            Text("Cảm ơn bạn đã mua hàng!", color = Success)
                        } else if (!r.cancelReason.isNullOrBlank()) {
                            Text("Lý do: " + r.cancelReason, color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                item {
                    LineCard {
                        Text(r.typeLabel, style = MaterialTheme.typography.titleSmall)
                        if (r.type == "DELIVERY" && !r.address.isNullOrBlank()) Text("Giao tới: " + r.address, color = Muted, style = MaterialTheme.typography.bodySmall)
                        if (r.type != "DELIVERY" && st.store.address.isNotBlank()) Text("Nhận tại: " + st.store.address, color = Muted, style = MaterialTheme.typography.bodySmall)
                        if (!r.note.isNullOrBlank()) Text("Ghi chú: " + r.note, color = Muted, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(color = Line)
                        r.items.orEmpty().forEach { it2 ->
                            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text("${it2.quantity} × ${it2.productName.orEmpty()}", style = MaterialTheme.typography.bodyMedium)
                                    if (it2.dealId != null) Text("Giá ưu đãi", color = Danger, style = MaterialTheme.typography.labelSmall)
                                }
                                Text((it2.unitPrice * it2.quantity).vnd(), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row {
                            Text("Tổng tiền", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(r.total.vnd(), color = Accent, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
                if (r.open) {
                    item {
                        OutlinedButton(onClick = { confirmCancel = true }, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                            Text("Hủy đơn", color = Danger)
                        }
                    }
                }
            }
        }
    }

    if (confirmCancel && r != null) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text("Hủy đơn giữ hàng?") },
            text = { Text("Sản phẩm và suất ưu đãi sẽ được trả lại cho shop.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancel = false
                    scope.launch {
                        try { st.repo.cancelReservation(r.id); ctx.toast("Đã hủy đơn"); data.reload() }
                        catch (e: Exception) { ctx.toast(e.message ?: "Có lỗi xảy ra") }
                    }
                }) { Text("Hủy đơn") }
            },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("Giữ lại") } }
        )
    }
}
