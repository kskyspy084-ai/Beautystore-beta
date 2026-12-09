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
fun ReceiptsScreen(nav: NavController) {
    val c = LocalContainer.current
    val receipts by remember { c.repo.purchaseDao.observeAll() }.collectAsState(initial = emptyList())
    AppScaffold(
        title = tr("Phiếu nhập kho"),
        onBack = { nav.popBackStack() },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { nav.navigate("receipt_new") },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(tr("Tạo phiếu nhập")) }
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (receipts.isEmpty()) item { EmptyState(tr("Chưa có phiếu nhập nào")) }
            items(receipts, key = { it.id }) { r ->
                Card(
                    onClick = { nav.navigate("receipt/${r.id}") },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.LocalShipping, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.code, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${tr(r.supplierName)} • ${r.createdAt.dateTime()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(r.total.vnd(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
fun ReceiptDetailScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val receipt by remember(id) { c.repo.purchaseDao.observe(id) }.collectAsState(initial = null)
    val lines by remember(id) { c.repo.purchaseDao.observeItems(id) }.collectAsState(initial = emptyList())
    val r = receipt
    AppScaffold(title = tr("Chi tiết phiếu nhập"), onBack = { nav.popBackStack() }) { padding ->
        if (r == null) {
            LoadingBox(Modifier.padding(padding))
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    SectionCard {
                        Text(r.code, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(r.createdAt.dateTime(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        InfoRow(tr("Nhà cung cấp"), tr(r.supplierName))
                        InfoRow(tr("Người nhập"), r.userName)
                        if (r.note.isNotBlank()) InfoRow(tr("Ghi chú"), r.note)
                        InfoRow(tr("Tổng tiền"), r.total.vnd(), MaterialTheme.colorScheme.primary, bold = true)
                    }
                }
                item {
                    SectionCard(tr("Hàng nhập (%s)", lines.sumOf { it.quantity })) {
                        lines.forEachIndexed { i, line ->
                            if (i > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp))
                            Text(line.productName, fontWeight = FontWeight.SemiBold)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${line.quantity} x ${line.unitCost.vnd()}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text((line.quantity * line.unitCost).vnd(), fontWeight = FontWeight.Bold)
                            }
                            val exp = line.expiryDate
                            if (exp != null) {
                                Text(
                                    tr("Lô %s • HSD %s", line.lotNumber.ifBlank { "-" }, exp.date()) +
                                        (line.manufactureDate?.let { tr(" • NSX %s", it.date()) } ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReceiptNewScreen(nav: NavController) {
    val c = LocalContainer.current
    val user = LocalUser.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val suppliers by remember { c.repo.supplierDao.observeAll() }.collectAsState(initial = emptyList())
    val products by remember { c.repo.productDao.observeActive() }.collectAsState(initial = emptyList())
    var supplier by remember { mutableStateOf<Supplier?>(null) }
    val lines = remember { mutableStateListOf<ReceiptLine>() }
    var note by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val total = lines.sumOf { it.unitCost * it.quantity }

    fun save() {
        saving = true
        scope.launch {
            try {
                c.repo.receiveGoods(supplier, lines.toList(), note.trim(), user)
                ctx.toast(tr("Nhập kho thành công"))
                nav.popBackStack()
            } catch (e: Exception) {
                ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
            } finally {
                saving = false
            }
        }
    }

    AppScaffold(
        title = tr("Tạo phiếu nhập"),
        onBack = { nav.popBackStack() },
        bottomBar = {
            Surface(shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Tổng tiền nhập"), style = MaterialTheme.typography.bodySmall)
                        Text(total.vnd(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    Button(onClick = { save() }, enabled = lines.isNotEmpty() && !saving, modifier = Modifier.height(50.dp)) {
                        Text(tr("Lưu phiếu nhập"))
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SectionCard(tr("Nhà cung cấp")) {
                    SelectField(tr("Nhà cung cấp"), suppliers, supplier, { it.name }, { supplier = it })
                    if (suppliers.isEmpty()) {
                        TextButton(onClick = { nav.navigate("suppliers") }) { Text(tr("Thêm nhà cung cấp")) }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Sản phẩm nhập (%s)", lines.size), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    FilledTonalButton(onClick = { showAdd = true }) {
                        Icon(Icons.Default.Add, null)
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Thêm sản phẩm"))
                    }
                }
            }
            if (lines.isEmpty()) item { EmptyState(tr("Chưa có sản phẩm. Bấm \"Thêm sản phẩm\" để bắt đầu.")) }
            itemsIndexed(lines) { i, line ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(line.product.displayName, fontWeight = FontWeight.SemiBold)
                            Text("${line.quantity} x ${line.unitCost.vnd()} = ${(line.quantity * line.unitCost).vnd()}")
                            val exp = line.expiryDate
                            if (exp != null) {
                                val days = Expiry.daysLeft(exp)
                                Text(
                                    tr("Lô %s • HSD %s", line.lotNumber.ifBlank { "-" }, exp.date()) + " (" + Expiry.label(days) + ")",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = expiryColor(days, c.settings.expiryWarningDays)
                                )
                            }
                        }
                        IconButton(onClick = { lines.removeAt(i) }) { Icon(Icons.Default.Delete, tr("Xóa"), tint = ColorDanger) }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(tr("Ghi chú phiếu nhập")) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (showAdd) {
        ReceiptLineDialog(
            products = products,
            warnDays = c.settings.expiryWarningDays,
            onAdd = { line ->
                lines.add(line)
                showAdd = false
            },
            onDismiss = { showAdd = false }
        )
    }
}

@Composable
private fun ReceiptLineDialog(
    products: List<Product>,
    warnDays: Int,
    onAdd: (ReceiptLine) -> Unit,
    onDismiss: () -> Unit
) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val today = remember { Expiry.today() }
    var query by remember { mutableStateOf("") }
    var product by remember { mutableStateOf<Product?>(null) }
    var qty by remember { mutableStateOf(1) }
    var cost by remember { mutableStateOf(0L) }
    var lotNumber by remember { mutableStateOf("") }
    var expiryDate by remember { mutableStateOf<Long?>(null) }
    var manufactureDate by remember { mutableStateOf<Long?>(null) }

    fun tryAdd() {
        val p = product ?: return ctx.toast(tr("Vui lòng chọn sản phẩm"))
        if (cost <= 0L) return ctx.toast(tr("Vui lòng nhập giá nhập"))
        if (qty <= 0) return ctx.toast(tr("Số lượng phải lớn hơn 0"))
        if (p.trackExpiry) {
            val exp = expiryDate ?: return ctx.toast(tr("Vui lòng chọn hạn sử dụng"))
            if (exp < today) return ctx.toast(tr("Lô hàng đã hết hạn, không thể nhập kho"))
            val mfg = manufactureDate
            if (mfg != null && mfg >= exp) return ctx.toast(tr("Ngày sản xuất phải trước hạn sử dụng"))
            onAdd(ReceiptLine(p, qty, cost, lotNumber.trim(), exp, mfg))
        } else {
            onAdd(ReceiptLine(p, qty, cost))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Thêm sản phẩm nhập")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val p = product
                if (p == null) {
                    SearchField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = tr("Tìm sản phẩm"),
                        onScan = {
                            BarcodeScanner.scan(ctx) { code ->
                                val match = products.firstOrNull { it.barcode == code || it.sku.equals(code, ignoreCase = true) }
                                if (match != null) {
                                    beep()
                                    product = match
                                    cost = match.costPrice
                                } else {
                                    query = code
                                    ctx.toast(tr("Không tìm thấy sản phẩm có mã %s", code))
                                }
                            }
                        }
                    )
                    val shown = products.filter {
                        query.isBlank() || it.name.contains(query, true) || it.sku.contains(query, true) ||
                            it.brand.contains(query, true) || it.barcode.contains(query)
                    }.take(20)
                    if (shown.isEmpty()) Text(tr("Không tìm thấy. Hãy tạo sản phẩm trước ở mục Sản phẩm."))
                    shown.forEach { sp ->
                        ListItem(
                            headlineContent = { Text(sp.displayName) },
                            supportingContent = { Text(tr("%s • Tồn %s", sp.brand.ifBlank { sp.sku }, sp.stock)) },
                            leadingContent = { Icon(if (sp.trackExpiry) Icons.Default.Spa else Icons.Default.Brush, null) },
                            modifier = Modifier.clickable {
                                product = sp
                                cost = sp.costPrice
                            }
                        )
                    }
                } else {
                    ListItem(
                        headlineContent = { Text(p.displayName, fontWeight = FontWeight.SemiBold) },
                        supportingContent = { Text(tr("Tồn %s • Giá vốn hiện tại %s", p.stock, p.costPrice.vnd())) },
                        trailingContent = { TextButton(onClick = { product = null }) { Text(tr("Đổi")) } }
                    )
                    // Giá các lần nhập gần đây để so sánh
                    val recent by remember(p.id) { c.repo.purchaseDao.observeHistory(p.id) }.collectAsState(initial = emptyList())
                    if (recent.isNotEmpty()) {
                        Column(
                            Modifier.fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), MaterialTheme.shapes.small)
                                .padding(10.dp)
                        ) {
                            Text(tr("Các lần nhập gần đây"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            recent.take(3).forEach { h ->
                                Row(Modifier.fillMaxWidth().clickable { cost = h.unitCost }.padding(vertical = 3.dp)) {
                                    Text(
                                        tr("%s • %s", h.receivedAt.date(), h.supplierName),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(h.unitCost.vnd(), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            Text(tr("Bấm vào một dòng để dùng lại giá đó"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IntField(qty, { qty = it }, tr("Số lượng"), Modifier.weight(1f))
                        MoneyField(cost, { cost = it }, tr("Giá nhập"), Modifier.weight(1.4f))
                    }
                    if (p.trackExpiry) {
                        OutlinedTextField(
                            value = lotNumber,
                            onValueChange = { lotNumber = it.trim().uppercase() },
                            label = { Text(tr("Số lô (in trên bao bì)")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        val exp = expiryDate
                        val days = exp?.let { Expiry.daysLeft(it, today) }
                        DateField(
                            label = tr("Hạn sử dụng *"),
                            value = expiryDate,
                            onValueChange = { expiryDate = it },
                            isError = days != null && days < 0,
                            supportingText = when {
                                days == null -> null
                                days < 0 -> tr("Lô hàng đã hết hạn, không thể nhập kho")
                                days <= warnDays -> tr("Cảnh báo: chỉ còn %s ngày sử dụng", days)
                                else -> Expiry.label(days)
                            }
                        )
                        DateField(
                            label = tr("Ngày sản xuất (không bắt buộc)"),
                            value = manufactureDate,
                            onValueChange = { manufactureDate = it },
                            allowClear = true
                        )
                    }
                    if (qty > 0 && cost > 0) {
                        Text(tr("Thành tiền: %s", (qty * cost).vnd()), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { tryAdd() }) { Text(tr("Thêm vào phiếu")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}
