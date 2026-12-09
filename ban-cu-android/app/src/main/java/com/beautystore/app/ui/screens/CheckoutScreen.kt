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

@Composable
fun CheckoutScreen(nav: NavController) {
    val c = LocalContainer.current
    val user = LocalUser.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cart = c.cart
    val availability = rememberAvailability()

    // Tiếp tục đơn tạm: lấy lại giảm giá / điểm / phương thức / tiền khách đưa / ghi chú đã lưu
    val ex = cart.extras
    var discount by remember { mutableStateOf(ex.discount) }
    var usePoints by remember { mutableStateOf(ex.points > 0) }
    var points by remember { mutableStateOf(ex.points) }
    var method by remember { mutableStateOf(ex.method.takeIf { it in PaymentMethod.all } ?: PaymentMethod.CASH) }
    var paid by remember { mutableStateOf(ex.paid) }
    var note by remember { mutableStateOf(ex.note) }
    var savingDraft by remember { mutableStateOf(false) }
    var showCustomerPicker by remember { mutableStateOf(false) }
    var processing by remember { mutableStateOf(false) }

    val customer = cart.customer
    val subtotal = cart.subtotal
    val afterDiscount = (subtotal - discount).coerceAtLeast(0L)
    // Tích điểm theo cấu hình: giá trị 1 điểm, tối đa % hóa đơn được trả bằng điểm
    val loyalty = c.settings.loyaltyConfig
    val pointCap = afterDiscount * loyalty.maxRedeemPercent / 100
    val maxPoints = if (customer == null || !loyalty.enabled || loyalty.pointValue <= 0) 0
    else minOf(customer.points.toLong(), pointCap / loyalty.pointValue).toInt()
    val pointsUsed = if (usePoints) points.coerceIn(0, maxPoints) else 0
    val total = (afterDiscount - pointsUsed * loyalty.pointValue).coerceAtLeast(0L)
    val change = paid - total

    // Hạng của khách + số điểm dự kiến được cộng (theo hạng và khuyến mại đang chạy)
    var standing by remember { mutableStateOf<CustomerStanding?>(null) }
    var earnPreview by remember { mutableStateOf<EarnResult?>(null) }
    LaunchedEffect(customer?.id) {
        standing = customer?.let { c.repo.customerStanding(it.id) }
    }
    LaunchedEffect(customer?.id, total) {
        earnPreview = customer?.let { c.repo.estimateEarn(it.id, total) }
    }

    // ----- Chọn lô: lô bán được của sản phẩm có HSD trong giỏ + kế hoạch xuất lô (giống hệt lúc thanh toán) -----
    val lotToday = remember { Expiry.today() }
    val lotWarnDays = c.settings.expiryWarningDays
    val lotProductIds = cart.lines.filter { it.product.trackExpiry }.map { it.product.id }.distinct()
    var lots by remember { mutableStateOf<Map<Long, List<Batch>>>(emptyMap()) }
    LaunchedEffect(lotProductIds) {
        lots = lotProductIds.associateWith { c.repo.batchDao.sellable(it, lotToday) }
    }
    val cartSnapshot = cart.lines.toList()
    val lotPlan = remember(cartSnapshot, lots) { LotPlanner.plan(cartSnapshot, lots) }
    var pickingLine by remember { mutableStateOf<Int?>(null) }

    fun submit() {
        if (discount > subtotal) return ctx.toast(tr("Giảm giá không được vượt quá tổng tiền hàng"))
        if (method == PaymentMethod.CASH && paid > 0 && paid < total) return ctx.toast(tr("Số tiền khách đưa chưa đủ"))
        // Lô đã chọn không đủ hàng -> sửa trước khi thanh toán
        cartSnapshot.forEachIndexed { i, l ->
            if (l.product.trackExpiry && l.batchId != null && (lotPlan[i]?.missing ?: 0) > 0) {
                return ctx.toast(tr("Lô đã chọn của %s không đủ hàng, hãy chọn lại lô", l.product.name))
            }
        }
        if (pointsUsed in 1 until loyalty.minRedeemPoints) return ctx.toast(tr("Cần dùng tối thiểu %s điểm", loyalty.minRedeemPoints))
        processing = true
        scope.launch {
            try {
                val orderId = c.repo.checkout(
                    lines = cart.lines.toList(),
                    customer = customer,
                    discount = discount,
                    pointsUsed = pointsUsed,
                    paymentMethod = method,
                    amountPaid = if (method == PaymentMethod.CASH && paid > 0) paid else total,
                    note = note.trim(),
                    user = user
                )
                // Đơn tạm đã hoàn thành -> xóa khỏi danh sách đơn tạm
                cart.draftId?.let { id -> try { c.drafts.delete(id) } catch (_: Exception) { } }
                cart.clear()
                nav.navigate("order/$orderId?paid=true") { popUpTo("pos") }
            } catch (e: Exception) {
                ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
            } finally {
                processing = false
            }
        }
    }

    /** Lưu đơn chưa xong thành đơn tạm để tiếp tục sau (mở lại ở nút Đơn tạm màn hình Bán hàng) */
    fun saveDraft() {
        savingDraft = true
        scope.launch {
            try {
                val code = c.drafts.save(
                    cart.draftId, cart.lines.toList(), customer,
                    DraftExtras(discount, if (usePoints) points else 0, method, paid, note.trim()), total, user
                )
                cart.clear()
                ctx.toast(tr("Đã lưu đơn tạm %s", code))
                if (!nav.popBackStack("pos", inclusive = false)) nav.popBackStack()
            } catch (e: Exception) {
                ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
            } finally {
                savingDraft = false
            }
        }
    }

    AppScaffold(
        title = if (cart.draftId != null) tr("Thanh toán • đơn tạm %s", cart.draftCode) else tr("Thanh toán"),
        onBack = { nav.popBackStack() },
        bottomBar = {
            if (cart.lines.isNotEmpty()) {
                Surface(shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Khách cần trả"), style = MaterialTheme.typography.bodySmall)
                            Text(total.vnd(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                        OutlinedButton(onClick = { saveDraft() }, enabled = !processing && !savingDraft, modifier = Modifier.height(50.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)) {
                            Icon(Icons.Default.Save, null)
                            Spacer(Modifier.width(4.dp))
                            Text(tr("Lưu tạm"))
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { submit() }, enabled = !processing && !savingDraft, modifier = Modifier.height(50.dp)) {
                            if (processing) CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                            else {
                                Icon(Icons.Default.Check, null)
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Thanh toán"))
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (cart.lines.isEmpty()) {
            Column(Modifier.padding(padding).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(tr("Giỏ hàng đang trống"))
                Button(onClick = { nav.popBackStack() }) { Text(tr("Quay lại chọn sản phẩm")) }
            }
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ---------- Khách hàng ----------
                item {
                    SectionCard(tr("Khách hàng")) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(customer?.name ?: "K")
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(customer?.name ?: tr("Khách lẻ"), fontWeight = FontWeight.SemiBold)
                                if (customer != null) {
                                    Text(tr("%s • %s điểm", customer.phone, customer.points), style = MaterialTheme.typography.bodySmall)
                                    if (Birthday.isToday(customer.birthday)) {
                                        Text(tr("🎂 Hôm nay là sinh nhật khách!"), color = ColorDanger, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                                    }
                                } else {
                                    Text(tr("Chọn khách để tích điểm và bảo hành theo SĐT"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (customer != null) {
                                IconButton(onClick = {
                                    cart.customer = null
                                    usePoints = false
                                }) { Icon(Icons.Default.Close, tr("Bỏ chọn")) }
                            }
                            TextButton(onClick = { showCustomerPicker = true }) { Text(if (customer == null) tr("Chọn") else tr("Đổi")) }
                        }
                    }
                }

                // ---------- Sản phẩm ----------
                item {
                    SectionCard(tr("Sản phẩm (%s)", cart.totalQuantity)) {
                        cart.lines.forEachIndexed { index, line ->
                            if (index > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ProductThumb(line.product.photo, line.product.brand.ifBlank { line.product.name }, Modifier.size(48.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(line.product.displayName, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${line.product.salePrice.vnd()} x ${line.quantity} = ${(line.product.salePrice * line.quantity).vnd()}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { cart.remove(index) }) { Icon(Icons.Default.Delete, tr("Xóa"), tint = ColorDanger) }
                            }
                            val max = availability.qty(line.product)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    tr("Số lượng"),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                IconButton(onClick = { cart.setQuantity(index, line.quantity - 1, max) }) { Icon(Icons.Default.Remove, tr("Giảm")) }
                                Text("${line.quantity}", fontWeight = FontWeight.Bold)
                                IconButton(onClick = {
                                    if (line.quantity < max) cart.setQuantity(index, line.quantity + 1, max)
                                    else ctx.toast(tr("Chỉ còn %s sản phẩm", max))
                                }) { Icon(Icons.Default.Add, tr("Tăng")) }
                            }
                            if (line.quantity > max) {
                                Text(tr("Chỉ còn %s sản phẩm", max), color = ColorDanger, style = MaterialTheme.typography.bodySmall)
                            }
                            // ----- Lô sẽ xuất (sản phẩm có HSD) -----
                            if (line.product.trackExpiry) {
                                val lp = lotPlan[index]
                                val productLots = lots[line.product.id].orEmpty()
                                Row(
                                    Modifier.fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            if (line.batchId != null) tr("Lô đã chọn") else tr("Tự động: hạn gần nhất trước"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (line.batchId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        lp?.takes?.forEach { t ->
                                            val days = t.batch.expiryDate?.let { Expiry.daysLeft(it, lotToday) }
                                            Text(
                                                tr("%s sp • HSD %s", t.quantity, t.batch.expiryDate?.date() ?: "-") +
                                                    (t.batch.lotNumber.ifBlank { null }?.let { " • " + tr("lô %s", it) } ?: "") +
                                                    " • " + tr("nhập %s", t.batch.createdAt.date()),
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = when {
                                                    days == null -> MaterialTheme.colorScheme.onSurface
                                                    days <= 30 -> ColorDanger
                                                    days <= lotWarnDays -> ColorWarning
                                                    else -> MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                        }
                                        val missing = lp?.missing ?: 0
                                        if (missing > 0 && lots.containsKey(line.product.id)) {
                                            Text(
                                                if (line.batchId != null) tr("Lô này thiếu %s sản phẩm, hãy chọn lại", missing) else tr("Thiếu %s sản phẩm còn hạn", missing),
                                                color = ColorDanger, style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                    if (productLots.size > 1 || line.batchId != null) {
                                        OutlinedButton(onClick = { pickingLine = index }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                                            Text(tr("Chọn lô"))
                                        }
                                    }
                                }
                            }
                        }
                        TextButton(onClick = { nav.popBackStack() }) {
                            Icon(Icons.Default.Add, null)
                            Text(tr("Thêm sản phẩm"))
                        }
                    }
                }

                // ---------- Thanh toán ----------
                item {
                    SectionCard(tr("Thanh toán")) {
                        MoneyField(discount, { discount = it }, tr("Giảm giá"))
                        if (customer != null && customer.points > 0 && loyalty.enabled) {
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(tr("Dùng điểm tích lũy"))
                                    Text(
                                        tr("Có %s điểm • 1 điểm = %s", customer.points, loyalty.pointValue.vnd()) +
                                            (if (loyalty.minRedeemPoints > 0) " • " + tr("tối thiểu %s điểm", loyalty.minRedeemPoints) else "") +
                                            (if (loyalty.maxRedeemPercent < 100) " • " + tr("tối đa %s%% đơn", loyalty.maxRedeemPercent) else ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(checked = usePoints, onCheckedChange = {
                                    usePoints = it
                                    if (it) points = maxPoints
                                })
                            }
                            if (usePoints) IntField(points, { points = it.coerceAtMost(maxPoints) }, tr("Số điểm dùng (tối đa %s)", maxPoints))
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(tr("Phương thức thanh toán"), style = MaterialTheme.typography.labelLarge)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PaymentMethod.all.forEach { m ->
                                FilterChip(selected = method == m, onClick = { method = m }, label = { Text(tr(m)) })
                            }
                        }
                        if (method == PaymentMethod.CASH) {
                            Spacer(Modifier.height(8.dp))
                            MoneyField(paid, { paid = it }, tr("Tiền khách đưa"))
                            val suggestions = listOf(
                                total,
                                ((total + 99_999L) / 100_000L) * 100_000L,
                                ((total + 499_999L) / 500_000L) * 500_000L
                            ).filter { it > 0L }.distinct()
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                suggestions.forEach { s ->
                                    AssistChip(onClick = { paid = s }, label = { Text(s.vnd()) })
                                }
                            }
                            if (paid > 0) {
                                InfoRow(
                                    if (change >= 0) tr("Tiền thừa trả khách") else tr("Còn thiếu"),
                                    kotlin.math.abs(change).vnd(),
                                    if (change >= 0) ColorSuccess else ColorDanger,
                                    bold = true
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = note,
                            onValueChange = { note = it },
                            label = { Text(tr("Ghi chú")) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // ---------- Tổng kết ----------
                item {
                    SectionCard(tr("Tổng kết")) {
                        InfoRow(tr("Tạm tính"), subtotal.vnd())
                        if (discount > 0) InfoRow(tr("Giảm giá"), "-${discount.vnd()}", ColorDanger)
                        if (pointsUsed > 0) InfoRow(tr("Dùng %s điểm", pointsUsed), "-${(pointsUsed * loyalty.pointValue).vnd()}", ColorDanger)
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        InfoRow(tr("Khách cần trả"), total.vnd(), MaterialTheme.colorScheme.primary, bold = true)
                        if (customer != null && loyalty.enabled) {
                            standing?.tier?.let { t -> InfoRow(tr("Hạng thành viên"), "${t.name} • x${t.multiplier.toString().removeSuffix(".0")}") }
                            earnPreview?.let { e ->
                                InfoRow(tr("Điểm được cộng"), "+${e.points}", ColorSuccess, bold = true)
                                if (e.promotions.isNotEmpty()) {
                                    Text(
                                        tr("Khuyến mại: %s", e.promotions.joinToString(", ")),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ColorSuccess
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCustomerPicker) {
        CustomerPickerDialog(
            onPick = {
                cart.customer = it
                usePoints = false
                showCustomerPicker = false
            },
            onDismiss = { showCustomerPicker = false }
        )
    }

    // ----- Hộp thoại chọn lô -----
    pickingLine?.let { i ->
        val line = cart.lines.getOrNull(i)
        if (line == null) {
            pickingLine = null
        } else {
            val productLots = lots[line.product.id].orEmpty()
            LotPickerDialog(
                line = line,
                lots = productLots,
                free = LotPlanner.freeForLine(cart.lines.toList(), i, productLots),
                onPick = { batchId, q -> cart.assignBatch(i, batchId, q); pickingLine = null },
                onDismiss = { pickingLine = null }
            )
        }
    }
}
