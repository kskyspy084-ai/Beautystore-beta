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
import androidx.compose.ui.text.style.TextDecoration

private const val DEAL_DAY = 86_400_000L

/** Quản lý hàng khuyến mại / giảm giá / thanh lý (hiện trên app khách, áp giá tự động khi bán) */
@Composable
fun DealsScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rows by remember { c.repo.dealDao.observeRows() }.collectAsState(initial = emptyList())
    var kind by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableStateOf("running") }
    var editing by remember { mutableStateOf<ProductDeal?>(null) }
    var deleting by remember { mutableStateOf<DealRow?>(null) }
    var extending by remember { mutableStateOf<DealRow?>(null) }
    val soldOut by remember { c.repo.dealDao.observeSoldOut() }.collectAsState(initial = emptyList())
    val now = remember(rows) { System.currentTimeMillis() }

    val shown = rows.filter { r ->
        (kind.isEmpty() || r.deal.kind == kind) && when (status) {
            "running" -> r.deal.runningAt(now)
            "upcoming" -> r.deal.active && now < r.deal.startAt
            "ended" -> !r.deal.active || now > r.deal.endAt
            else -> true
        }
    }

    AppScaffold(
        title = tr("Hàng khuyến mại & thanh lý"),
        onBack = { nav.popBackStack() },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    val today = DateUtils.startOfDay(System.currentTimeMillis())
                    editing = ProductDeal(productId = 0, dealPrice = 0, startAt = today, endAt = today + 14 * DEAL_DAY - 1)
                },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(tr("Thêm ưu đãi")) }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Text(
                tr("Giá ưu đãi được áp dụng tự động khi bán và hiển thị trên app khách hàng (chế độ máy chủ)."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = kind == "", onClick = { kind = "" }, label = { Text(tr("Tất cả")) })
                DealKind.all.forEach { k -> FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(tr(DealKind.label(k))) }) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("running" to tr("Đang chạy"), "upcoming" to tr("Sắp diễn ra"), "ended" to tr("Đã kết thúc / tắt"), "all" to tr("Tất cả")).forEach { (k, label) ->
                    FilterChip(selected = status == k, onClick = { status = k }, label = { Text(label) })
                }
            }
            LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // ----- Hết suất: quản trị quyết định tiếp tục hay dừng -----
                items(soldOut, key = { "so" + it.deal.id }) { r ->
                    Card(colors = CardDefaults.cardColors(containerColor = ColorDanger.copy(alpha = 0.10f))) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.NotificationImportant, null, tint = ColorDanger)
                                Spacer(Modifier.width(8.dp))
                                Text(tr("Đã bán hết suất ưu đãi"), fontWeight = FontWeight.Bold, color = ColorDanger)
                            }
                            Text(r.productName + if (r.variant.isNotBlank()) " (${r.variant})" else "", fontWeight = FontWeight.SemiBold)
                            Text(
                                tr("Đã bán %s / %s suất giá %s. Đang bán giá thường %s.", r.deal.soldQty, r.deal.quantityLimit ?: 0, r.deal.dealPrice.vnd(), r.salePrice.vnd()),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { extending = r }) { Text(tr("Thêm suất")) }
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        try { c.repo.stopDeal(r.deal); ctx.toast(tr("Đã dừng chương trình")) } catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) }
                                    }
                                }) { Text(tr("Dừng chương trình")) }
                            }
                        }
                    }
                }
                if (shown.isEmpty()) item { EmptyState(tr("Chưa có ưu đãi. Thêm hàng khuyến mại, giảm giá hoặc thanh lý để khách thấy trên app.")) }
                items(shown, key = { it.deal.id }) { r ->
                    val d = r.deal
                    val (label, color) = when {
                        !d.active -> tr("Đã tắt") to MaterialTheme.colorScheme.onSurfaceVariant
                        now < d.startAt -> tr("Sắp diễn ra") to ColorWarning
                        now > d.endAt -> tr("Đã kết thúc") to MaterialTheme.colorScheme.onSurfaceVariant
                        else -> tr("Đang chạy") to ColorSuccess
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(Modifier.fillMaxWidth().clickable { editing = d }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Tag(tr(DealKind.label(d.kind)), ColorDanger)
                                    Spacer(Modifier.width(6.dp))
                                    Tag(label, color)
                                }
                                Text(r.productName + if (r.variant.isNotBlank()) " (${r.variant})" else "", fontWeight = FontWeight.SemiBold)
                                if (d.title.isNotBlank()) Text(d.title, style = MaterialTheme.typography.bodySmall, color = ColorDanger)
                                d.quantityLimit?.let { limit ->
                                    val left = d.remaining ?: 0
                                    Text(
                                        tr("Suất: đã bán %s • đang giữ %s • còn %s / %s", d.soldQty, d.reservedQty, left, limit),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (left == 0) ColorDanger else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = if (left == 0) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                                Text("${d.startAt.date()} → ${d.endAt.date()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(d.dealPrice.vnd(), color = ColorDanger, fontWeight = FontWeight.Bold)
                                Text(
                                    r.salePrice.vnd(),
                                    style = MaterialTheme.typography.labelSmall.copy(textDecoration = TextDecoration.LineThrough),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text("-${r.percentOff}%", style = MaterialTheme.typography.labelMedium, color = ColorDanger, fontWeight = FontWeight.Bold)
                                IconButton(onClick = { deleting = r }) { Icon(Icons.Default.Delete, tr("Xóa")) }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { d -> DealDialog(d) { editing = null } }
    extending?.let { r ->
        var more by remember(r.deal.id) { mutableStateOf(r.deal.quantityLimit ?: 10) }
        AlertDialog(
            onDismissRequest = { extending = null },
            title = { Text(tr("Thêm suất ưu đãi")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(r.productName, fontWeight = FontWeight.SemiBold)
                    IntField(more, { more = it }, tr("Thêm bao nhiêu suất"))
                    Text(tr("Ưu đãi tiếp tục với giá %s cho số suất thêm.", r.deal.dealPrice.vnd()), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try { c.repo.extendDeal(r.deal, more); ctx.toast(tr("Đã thêm suất, ưu đãi tiếp tục")); extending = null }
                        catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) }
                    }
                }) { Text(tr("Tiếp tục ưu đãi")) }
            },
            dismissButton = { TextButton(onClick = { extending = null }) { Text(tr("Hủy")) } }
        )
    }
    deleting?.let { r ->
        ConfirmDialog(
            title = tr("Xóa ưu đãi"),
            message = tr("Xóa ưu đãi của \"%s\"? Sản phẩm trở về giá bán thường.", r.productName),
            confirmText = tr("Xóa"),
            onConfirm = {
                scope.launch {
                    try { c.repo.deleteDeal(r.deal) } catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) }
                    deleting = null
                }
            },
            onDismiss = { deleting = null }
        )
    }
}

/** Thêm / sửa ưu đãi. [lockProduct] = true: mở từ trang chi tiết sản phẩm, không cho đổi sản phẩm */
@Composable
fun DealDialog(initial: ProductDeal, lockProduct: Boolean = false, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val products by remember { c.repo.productDao.observeActive() }.collectAsState(initial = emptyList())
    var productId by remember { mutableStateOf(initial.productId) }
    var search by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(initial.kind) }
    var byPercent by remember { mutableStateOf(false) }
    var price by remember { mutableStateOf(initial.dealPrice) }
    var percent by remember { mutableStateOf(0) }
    var title by remember { mutableStateOf(initial.title) }
    var note by remember { mutableStateOf(initial.note) }
    var start by remember { mutableStateOf<Long?>(DateUtils.startOfDay(initial.startAt)) }
    var end by remember { mutableStateOf<Long?>(DateUtils.startOfDay(initial.endAt)) }
    var active by remember { mutableStateOf(initial.active) }
    var limited by remember { mutableStateOf(initial.quantityLimit != null) }
    var limit by remember { mutableStateOf(initial.quantityLimit ?: 20) }
    var busy by remember { mutableStateOf(false) }

    val product = products.firstOrNull { it.id == productId }
    val finalPrice = when {
        product == null -> 0L
        byPercent -> product.salePrice * (100 - percent.coerceIn(0, 99)) / 100 / 100 * 100   // làm tròn xuống trăm đồng
        else -> price
    }
    val matches = remember(products, search) {
        val q = search.trim()
        if (q.length < 2) emptyList()
        else products.filter { it.name.contains(q, true) || it.sku.contains(q, true) || it.barcode.contains(q) || it.brand.contains(q, true) }.take(8)
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (initial.id == 0L) tr("Thêm ưu đãi") else tr("Sửa ưu đãi")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // ----- Sản phẩm -----
                if (product != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(product.displayName, fontWeight = FontWeight.SemiBold)
                            Text(tr("Giá bán: %s", product.salePrice.vnd()), style = MaterialTheme.typography.bodySmall)
                        }
                        if (initial.id == 0L && !lockProduct) TextButton(onClick = { productId = 0; search = "" }) { Text(tr("Đổi")) }
                    }
                } else {
                    OutlinedTextField(search, { search = it }, label = { Text(tr("Tìm sản phẩm (tên, SKU, mã vạch)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    matches.forEach { p ->
                        Row(Modifier.fillMaxWidth().clickable { productId = p.id; price = p.salePrice * 9 / 10 / 1000 * 1000 }.padding(vertical = 6.dp)) {
                            Text(p.displayName, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(p.salePrice.vnd(), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                // ----- Loại -----
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DealKind.all.forEach { k -> FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(tr(DealKind.label(k))) }) }
                }
                // ----- Giá ưu đãi -----
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !byPercent, onClick = { byPercent = false }, label = { Text(tr("Nhập giá")) })
                    FilterChip(selected = byPercent, onClick = { byPercent = true }, label = { Text(tr("Nhập % giảm")) })
                }
                if (byPercent) IntField(percent, { percent = it.coerceAtMost(99) }, tr("Giảm bao nhiêu %"))
                else MoneyField(price, { price = it }, tr("Giá ưu đãi"))
                if (product != null && finalPrice > 0) {
                    val pct = if (product.salePrice > 0) Math.round((product.salePrice - finalPrice) * 100.0 / product.salePrice) else 0
                    InfoRow(tr("Giá bán cho khách"), finalPrice.vnd() + "  (-$pct%)", if (finalPrice < product.salePrice) ColorDanger else ColorWarning, bold = true)
                }
                OutlinedTextField(
                    title, { title = it.take(60) }, label = { Text(tr("Tiêu đề hiển thị cho khách")) },
                    placeholder = { Text(tr("VD: Cận date 03/2027, Mua 2 giảm thêm")) }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(note, { note = it }, label = { Text(tr("Ghi chú")) }, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Giới hạn số suất"))
                        Text(tr("Khách thấy số suất còn lại; hết suất sẽ báo để bạn quyết định"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = limited, onCheckedChange = { limited = it })
                }
                if (limited) {
                    IntField(limit, { limit = it }, tr("Số suất ưu đãi"))
                    if (initial.id != 0L) {
                        Text(tr("Đã bán %s, đang giữ %s", initial.soldQty, initial.reservedQty), style = MaterialTheme.typography.labelSmall)
                    }
                }
                DateField(tr("Từ ngày"), start, { start = it })
                DateField(tr("Đến hết ngày"), end, { end = it })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Đang bật"), Modifier.weight(1f))
                    Switch(checked = active, onCheckedChange = { active = it })
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && product != null, onClick = {
                val s0 = start
                val e0 = end
                if (s0 == null || e0 == null) { ctx.toast(tr("Vui lòng chọn thời gian áp dụng")); return@TextButton }
                busy = true
                scope.launch {
                    try {
                        c.repo.saveDeal(
                            initial.copy(
                                productId = productId, kind = kind, dealPrice = finalPrice, title = title, note = note,
                                startAt = s0, endAt = e0 + DEAL_DAY - 1, active = active,
                                quantityLimit = if (limited) limit else null
                            )
                        )
                        ctx.toast(tr("Đã lưu ưu đãi"))
                        onDismiss()
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    } finally {
                        busy = false
                    }
                }
            }) { Text(tr("Lưu")) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}
