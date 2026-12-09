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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts

// ============================ DANH SÁCH ============================

@Composable
fun ProductsScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isAdmin = LocalUser.current.role == Role.ADMIN
    val warnDays = c.settings.expiryWarningDays
    val today = remember { Expiry.today() }
    var unknownCode by remember { mutableStateOf<String?>(null) }
    val products by remember { c.repo.productDao.observeAll() }.collectAsState(initial = emptyList())
    val categories by remember { c.repo.categoryDao.observeAll() }.collectAsState(initial = emptyList())
    val expiring by remember(warnDays) { c.repo.batchDao.observeExpiringUntil(today + warnDays * DateUtils.DAY) }
        .collectAsState(initial = emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var catGroup by rememberSaveable { mutableStateOf<Long?>(null) }
    var catChild by rememberSaveable { mutableStateOf<Long?>(null) }
    var lowOnly by rememberSaveable { mutableStateOf(false) }
    var expiryOnly by rememberSaveable { mutableStateOf(false) }
    val catTree = remember(categories) { CatTree(categories) }
    // Số ngày còn hạn của lô gần hết hạn nhất (trong ngưỡng cảnh báo) theo sản phẩm
    val minDaysByProduct = remember(expiring) {
        expiring.groupBy { it.productId }.mapValues { (_, list) -> list.minOf { Expiry.daysLeft(it.expiryDate, today) } }
    }

    val filtered = remember(products, query, catGroup, catChild, catTree, lowOnly, expiryOnly, minDaysByProduct) {
        products.filter { p ->
            catTree.matches(catGroup, catChild, p.categoryId) &&
                (!lowOnly || (p.active && p.stock <= p.minStock)) &&
                (!expiryOnly || minDaysByProduct.containsKey(p.id)) &&
                (query.isBlank() || p.name.contains(query, true) || p.sku.contains(query, true) ||
                    p.brand.contains(query, true) || p.barcode.contains(query))
        }
    }

    AppScaffold(
        title = tr("Sản phẩm"),
        floatingActionButton = {
            if (isAdmin) {
                FloatingActionButton(onClick = { nav.navigate("product_edit/0") }) { Icon(Icons.Default.Add, tr("Thêm sản phẩm")) }
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            SearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = tr("Tìm tên, thương hiệu, SKU, mã vạch..."),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                onScan = {
                    BarcodeScanner.scan(ctx) { code ->
                        scope.launch {
                            when (val r = c.repo.findByCode(code)) {
                                is ScanResult.Found -> nav.navigate("product_detail/${r.product.id}")
                                is ScanResult.NotFound -> {
                                    if (isAdmin) {
                                        unknownCode = r.code
                                    } else {
                                        query = r.code
                                        ctx.toast(tr("Không tìm thấy sản phẩm có mã %s", r.code))
                                    }
                                }
                            }
                        }
                    }
                }
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                item {
                    FilterChip(
                        selected = expiryOnly,
                        onClick = { expiryOnly = !expiryOnly },
                        label = { Text(tr("Cận date")) },
                        leadingIcon = { Icon(Icons.Default.EventBusy, null, Modifier.size(16.dp)) }
                    )
                }
                item {
                    FilterChip(
                        selected = lowOnly,
                        onClick = { lowOnly = !lowOnly },
                        label = { Text(tr("Sắp hết")) },
                        leadingIcon = { Icon(Icons.Default.Warning, null, Modifier.size(16.dp)) }
                    )
                }
            }
            if (categories.isNotEmpty()) {
                CategoryTreeChips(catTree, products.map { it.categoryId }, catGroup, catChild, { g, ch -> catGroup = g; catChild = ch },
                    Modifier.padding(bottom = 4.dp))
            }
            Text(
                tr("%s sản phẩm", filtered.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (filtered.isEmpty()) item { EmptyState(tr("Không có sản phẩm")) }
                items(filtered, key = { it.id }) { p ->
                    ProductRow(
                        p = p,
                        categoryName = catTree.path(p.categoryId),
                        minDaysLeft = minDaysByProduct[p.id],
                        warnDays = warnDays
                    ) { nav.navigate("product_detail/${p.id}") }
                }
            }
        }
    }

    unknownCode?.let { code ->
        UnknownCodeDialog(
            code = code,
            onCreate = {
                unknownCode = null
                nav.navigate("product_edit/0?barcode=${Uri.encode(code)}")
            },
            onDismiss = { unknownCode = null }
        )
    }
}

@Composable
private fun UnknownCodeDialog(code: String, onCreate: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.QrCodeScanner, null) },
        title = { Text(tr("Mã chưa có trong hệ thống")) },
        text = {
            Column {
                Text(code, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(tr("Tạo sản phẩm mới với mã vạch này?"))
            }
        },
        confirmButton = { TextButton(onClick = onCreate) { Text(tr("Tạo sản phẩm")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Đóng")) } }
    )
}

@Composable
private fun ProductRow(p: Product, categoryName: String?, minDaysLeft: Int?, warnDays: Int, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ProductThumb(p.photo, p.brand.ifBlank { p.name }, Modifier.size(60.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (p.brand.isNotBlank()) {
                    Text(p.brand.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
                Text(p.displayName, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(categoryName, p.sku).joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(p.salePrice.vnd(), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val color = when {
                    p.stock == 0 -> ColorDanger
                    p.stock <= p.minStock -> ColorWarning
                    else -> ColorSuccess
                }
                Tag(tr("Tồn %s", p.stock), color)
                if (minDaysLeft != null) {
                    Tag(
                        if (minDaysLeft < 0) tr("Có lô hết hạn") else tr("HSD %s ngày", minDaysLeft),
                        expiryColor(minDaysLeft, warnDays)
                    )
                }
                if (!p.active) Tag(tr("Ngừng bán"), Color.Gray)
            }
        }
    }
}

// ============================ CHI TIẾT ============================

/** Thống kê nhỏ trong một ô */
@Composable
private fun MiniStat(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.background(color.copy(alpha = 0.10f), MaterialTheme.shapes.medium).padding(12.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }
}

@Composable
fun ProductDetailScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isAdmin = LocalUser.current.role == Role.ADMIN
    val warnDays = c.settings.expiryWarningDays
    val today = remember { Expiry.today() }
    val product by remember(id) { c.repo.productDao.observe(id) }.collectAsState(initial = null)
    val batches by remember(id) { c.repo.batchDao.observeByProduct(id) }.collectAsState(initial = emptyList())
    val history by remember(id) { c.repo.purchaseDao.observeHistory(id) }.collectAsState(initial = emptyList())
    val sales by remember(id) { c.repo.orderDao.productSales(id) }.collectAsState(initial = SalesStats(0, 0L, 0L, 0L))
    val categories by remember { c.repo.categoryDao.observeAll() }.collectAsState(initial = emptyList())
    var showAdjust by remember { mutableStateOf(false) }
    var adjustingBatch by remember { mutableStateOf<Batch?>(null) }
    var disposingBatch by remember { mutableStateOf<Batch?>(null) }
    var showEmptyBatches by remember { mutableStateOf(false) }
    var showAllHistory by remember { mutableStateOf(false) }
    val productDeals by remember(id) { c.repo.dealDao.observeForProduct(id) }.collectAsState(initial = emptyList())
    var dealEditing by remember { mutableStateOf<ProductDeal?>(null) }
    var dealStopping by remember { mutableStateOf<ProductDeal?>(null) }
    val p = product

    AppScaffold(
        title = tr("Chi tiết sản phẩm"),
        onBack = { nav.popBackStack() },
        actions = {
            if (isAdmin && p != null) {
                IconButton(onClick = { nav.navigate("product_edit/$id") }) { Icon(Icons.Default.Edit, tr("Sửa")) }
            }
        }
    ) { padding ->
        if (p == null) {
            LoadingBox(Modifier.padding(padding))
        } else {
            val activeBatches = batches.filter { it.quantity > 0 }
            val sellable = activeBatches.filter { it.expiryDate == null || it.expiryDate >= today }.sumOf { it.quantity }
            val expiredQty = activeBatches.filter { it.expiryDate != null && it.expiryDate < today }.sumOf { it.quantity }
            val stockQty = activeBatches.sumOf { it.quantity }
            val avgCost = if (stockQty > 0) activeBatches.sumOf { it.costPrice * it.quantity } / stockQty else p.costPrice
            val lastPurchase = history.firstOrNull()
            val shownBatches = if (showEmptyBatches) batches else activeBatches

            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // ---------- Ảnh + tên ----------
                item {
                    Column {
                        ProductThumb(
                            imagePath = p.photo,
                            label = p.brand.ifBlank { p.name },
                            modifier = Modifier.fillMaxWidth().height(230.dp),
                            shape = MaterialTheme.shapes.extraLarge
                        )
                        Spacer(Modifier.height(14.dp))
                        if (p.brand.isNotBlank()) {
                            Text(p.brand.uppercase(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                        Text(p.name, style = MaterialTheme.typography.headlineSmall)
                        val sub = listOf(p.variant, p.origin).filter { it.isNotBlank() }.joinToString(" • ")
                        if (sub.isNotBlank()) Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Text(p.salePrice.vnd(), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Tag(if (p.trackExpiry) tr("Quản lý theo lô & HSD") else tr("Không quản lý HSD"), MaterialTheme.colorScheme.primary)
                            if (!p.active) Tag(tr("Ngừng bán"), ColorDanger)
                            if (p.active && p.stock <= p.minStock) Tag(tr("Sắp hết hàng"), ColorWarning)
                        }
                    }
                }

                // ---------- Tồn kho ----------
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MiniStat(tr("Tồn kho"), "$stockQty", MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                        if (p.trackExpiry) {
                            MiniStat(tr("Còn hạn, bán được"), "$sellable", ColorSuccess, Modifier.weight(1f))
                            MiniStat(tr("Đã hết hạn"), "$expiredQty", if (expiredQty > 0) ColorDanger else Color.Gray, Modifier.weight(1f))
                        } else {
                            MiniStat(tr("Số lô đang tồn"), "${activeBatches.size}", ColorCyan, Modifier.weight(1f))
                        }
                    }
                }

                // ---------- Khuyến mại & thanh lý (quản trị) ----------
                if (isAdmin) {
                    item {
                        val nowMs = System.currentTimeMillis()
                        val current = productDeals.filter { it.active && it.endAt >= nowMs }
                        SectionCard(tr("Khuyến mại & thanh lý")) {
                            if (current.isEmpty()) {
                                Text(
                                    tr("Sản phẩm đang bán giá thường. Chuyển sang khuyến mại hoặc thanh lý để áp giá ưu đãi tại quầy và hiện trên app khách."),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = {
                                        val day0 = DateUtils.startOfDay(nowMs)
                                        dealEditing = ProductDeal(
                                            productId = p.id, kind = DealKind.SALE, dealPrice = p.salePrice * 90 / 100 / 1000 * 1000,
                                            startAt = day0, endAt = day0 + 14 * 86_400_000L - 1
                                        )
                                    }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.LocalOffer, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(tr("Khuyến mại"))
                                    }
                                    OutlinedButton(onClick = {
                                        // Thanh lý: gợi ý giảm 30%, tiêu đề theo lô hết hạn gần nhất, chạy tới trước ngày hết hạn (tối đa 30 ngày)
                                        val day0 = DateUtils.startOfDay(nowMs)
                                        val nearest = activeBatches.mapNotNull { it.expiryDate }.filter { it >= today }.minOrNull()
                                        val endDay = nearest?.let { minOf(DateUtils.startOfDay(it) - 86_400_000L, day0 + 29 * 86_400_000L) }
                                            ?.coerceAtLeast(day0) ?: (day0 + 29 * 86_400_000L)
                                        dealEditing = ProductDeal(
                                            productId = p.id, kind = DealKind.CLEARANCE, dealPrice = p.salePrice * 70 / 100 / 1000 * 1000,
                                            title = nearest?.let { tr("Cận date %s", java.text.SimpleDateFormat("MM/yyyy", java.util.Locale.US).format(java.util.Date(it))) } ?: "",
                                            startAt = day0, endAt = endDay + 86_400_000L - 1
                                        )
                                    }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Sell, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(tr("Thanh lý"))
                                    }
                                }
                            } else {
                                current.forEach { d ->
                                    val running = d.runningAt(nowMs)
                                    val pct = if (p.salePrice > 0) Math.round((p.salePrice - d.dealPrice) * 100.0 / p.salePrice) else 0
                                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Tag(tr(DealKind.label(d.kind)), ColorDanger)
                                                Spacer(Modifier.width(6.dp))
                                                Tag(
                                                    when {
                                                        d.needsDecision -> tr("Hết suất")
                                                        running -> tr("Đang chạy")
                                                        else -> tr("Sắp diễn ra")
                                                    },
                                                    when {
                                                        d.needsDecision -> ColorDanger
                                                        running -> ColorSuccess
                                                        else -> ColorWarning
                                                    }
                                                )
                                            }
                                            Text("${d.dealPrice.vnd()}  (-$pct%)", color = ColorDanger, fontWeight = FontWeight.Bold)
                                            if (d.title.isNotBlank()) Text(d.title, style = MaterialTheme.typography.bodySmall)
                                            Text(
                                                "${d.startAt.date()} → ${d.endAt.date()}" +
                                                    (d.quantityLimit?.let { " • " + tr("còn %s / %s suất", d.remaining ?: 0, it) } ?: ""),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        TextButton(onClick = { dealEditing = d }) { Text(tr("Sửa")) }
                                        TextButton(onClick = { dealStopping = d }) { Text(tr("Dừng"), color = ColorDanger) }
                                    }
                                }
                            }
                        }
                    }
                }

                // ---------- Giá vốn & lợi nhuận (quản trị) ----------
                if (isAdmin) {
                    item {
                        SectionCard(tr("Giá vốn & lợi nhuận")) {
                            InfoRow(tr("Giá bán"), p.salePrice.vnd(), MaterialTheme.colorScheme.primary, bold = true)
                            InfoRow(tr("Giá vốn bình quân hàng đang tồn"), avgCost.vnd())
                            if (lastPurchase != null) {
                                InfoRow(
                                    tr("Giá nhập gần nhất"),
                                    tr("%s (%s, %s)", lastPurchase.unitCost.vnd(), lastPurchase.supplierName, lastPurchase.receivedAt.date())
                                )
                            }
                            InfoRow(
                                tr("Lãi dự kiến / sản phẩm"),
                                tr("%s (%s%%)", (p.salePrice - avgCost).vnd(), "%.1f".format(marginPercent(p.salePrice - avgCost, p.salePrice))),
                                if (p.salePrice >= avgCost) ColorSuccess else ColorDanger
                            )
                            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            Text(tr("Kết quả bán thực tế (từ trước đến nay)"), style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(4.dp))
                            InfoRow(tr("Đã bán"), "${sales.qty}")
                            InfoRow(tr("Doanh thu thuần (sau giảm giá)"), sales.netRevenue.vnd())
                            InfoRow(tr("Giá vốn hàng bán"), sales.cost.vnd())
                            InfoRow(
                                tr("Lãi gộp thực tế"),
                                tr("%s (%s%%)", sales.profit.vnd(), "%.1f".format(marginPercent(sales.profit, sales.netRevenue))),
                                if (sales.profit >= 0) ColorSuccess else ColorDanger,
                                bold = true
                            )
                        }
                    }
                }

                // ---------- Thông tin ----------
                item {
                    SectionCard(tr("Thông tin")) {
                        InfoRow(tr("Mã SKU"), p.sku)
                        if (p.barcode.isNotBlank()) InfoRow(tr("Mã vạch"), p.barcode)
                        InfoRow(tr("Danh mục"), CatTree(categories).path(p.categoryId))
                        InfoRow(tr("Đơn vị tính"), tr(p.unit))
                        InfoRow(tr("Ngưỡng cảnh báo"), "${p.minStock}")
                        if (p.description.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(p.description, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                if (isAdmin && !p.trackExpiry) {
                    item {
                        OutlinedButton(onClick = { showAdjust = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Inventory, null)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Kiểm kê / điều chỉnh tồn kho"))
                        }
                    }
                }

                // ---------- Lô hàng ----------
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            tr("Lô hàng đang tồn (%s)", activeBatches.size),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        if (batches.size > activeBatches.size) {
                            TextButton(onClick = { showEmptyBatches = !showEmptyBatches }) {
                                Text(if (showEmptyBatches) tr("Ẩn lô đã hết hàng") else tr("Hiện lô đã hết hàng"))
                            }
                        }
                    }
                }
                if (shownBatches.isEmpty()) item { EmptyState(tr("Chưa có lô hàng. Tạo phiếu nhập kho để thêm hàng.")) }
                items(shownBatches, key = { it.id }) { b ->
                    BatchCard(
                        b = b,
                        today = today,
                        warnDays = warnDays,
                        isAdmin = isAdmin,
                        onAdjust = { adjustingBatch = b },
                        onDispose = { disposingBatch = b },
                        onOpenReceipt = { rid -> nav.navigate("receipt/$rid") }
                    )
                }

                // ---------- So sánh giá nhà cung cấp + lịch sử nhập (quản trị) ----------
                if (isAdmin && history.isNotEmpty()) {
                    item {
                        val bySupplier = history.groupBy { it.supplierName }
                        val bestLast = bySupplier.values.minOfOrNull { it.first().unitCost }
                        SectionCard(tr("So sánh giá nhập theo nhà cung cấp")) {
                            bySupplier.entries.forEachIndexed { i, (name, list) ->
                                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                val last = list.first()
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(name, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            tr("%s lần nhập • %s sản phẩm", list.size, list.sumOf { it.quantity }),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            tr("Thấp nhất %s • Cao nhất %s", list.minOf { it.unitCost }.vnd(), list.maxOf { it.unitCost }.vnd()),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(last.unitCost.vnd(), fontWeight = FontWeight.Bold)
                                        Text(tr("Lần cuối %s", last.receivedAt.date()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (bySupplier.size > 1 && last.unitCost == bestLast) Tag(tr("Giá tốt nhất"), ColorSuccess)
                                    }
                                }
                            }
                        }
                    }
                    item {
                        SectionCard(tr("Lịch sử nhập hàng (%s lần)", history.size)) {
                            val shown = if (showAllHistory) history else history.take(5)
                            shown.forEachIndexed { i, h ->
                                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                Row(
                                    Modifier.fillMaxWidth().clickable { nav.navigate("receipt/${h.receiptId}") }.padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(h.supplierName, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            tr("%s • %s", h.receivedAt.date(), h.receiptCode) +
                                                (h.expiryDate?.let { tr(" • Lô %s HSD %s", h.lotNumber.ifBlank { "-" }, it.date()) } ?: ""),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(h.unitCost.vnd(), fontWeight = FontWeight.Bold)
                                        Text(tr("SL %s", h.quantity), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            if (history.size > 5) {
                                TextButton(onClick = { showAllHistory = !showAllHistory }) {
                                    Text(if (showAllHistory) tr("Thu gọn") else tr("Xem tất cả"))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdjust && p != null) StockAdjustDialog(p) { showAdjust = false }
    dealEditing?.let { d -> DealDialog(d, lockProduct = true) { dealEditing = null } }
    dealStopping?.let { d ->
        ConfirmDialog(
            title = tr("Dừng ưu đãi"),
            message = tr("Dừng %s cho sản phẩm này? Sản phẩm trở về giá bán thường ngay.", tr(DealKind.label(d.kind)).lowercase()),
            confirmText = tr("Dừng"),
            onConfirm = {
                scope.launch {
                    try { c.repo.stopDeal(d); ctx.toast(tr("Đã dừng ưu đãi")) } catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) }
                    dealStopping = null
                }
            },
            onDismiss = { dealStopping = null }
        )
    }
    adjustingBatch?.let { b -> BatchAdjustDialog(b) { adjustingBatch = null } }
    disposingBatch?.let { b ->
        ConfirmDialog(
            title = tr("Xuất hủy hàng hết hạn"),
            message = tr("Xuất hủy %s sản phẩm \"%s\" thuộc lô %s (HSD %s)? Tồn kho sẽ giảm tương ứng.",
                b.quantity, p?.name ?: "", b.lotNumber.ifBlank { "-" }, b.expiryDate?.date() ?: "-"),
            confirmText = tr("Xuất hủy"),
            onConfirm = {
                scope.launch {
                    try {
                        c.repo.adjustBatch(b.id, 0)
                        ctx.toast(tr("Đã xuất hủy"))
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    }
                }
            },
            onDismiss = { disposingBatch = null }
        )
    }
}

@Composable
private fun BatchCard(
    b: Batch,
    today: Long,
    warnDays: Int,
    isAdmin: Boolean,
    onAdjust: () -> Unit,
    onDispose: () -> Unit,
    onOpenReceipt: (Long) -> Unit
) {
    val exp = b.expiryDate
    val days = exp?.let { Expiry.daysLeft(it, today) }
    val color = when {
        b.quantity == 0 -> Color.Gray
        days == null -> MaterialTheme.colorScheme.primary
        else -> expiryColor(days, warnDays)
    }
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(Modifier.height(IntrinsicSize.Min).fillMaxWidth()) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(color))
            Column(Modifier.padding(14.dp).weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (b.lotNumber.isNotBlank()) tr("Lô %s", b.lotNumber) else tr("Lô nhập %s", b.createdAt.date()),
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    when {
                        b.quantity == 0 -> Tag(tr("Đã hết hàng"), Color.Gray)
                        days != null -> Tag(Expiry.label(days), color)
                    }
                }
                Spacer(Modifier.height(6.dp))
                // Nguồn gốc lô hàng
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Store, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        b.supplierName.ifBlank { tr("Tồn đầu kỳ / không rõ nguồn") },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                }
                InfoRow(tr("Ngày nhập"), b.createdAt.date())
                if (b.receiptCode.isNotBlank()) {
                    Row(Modifier.fillMaxWidth().clickable { b.receiptId?.let(onOpenReceipt) }) {
                        InfoRow(tr("Phiếu nhập"), b.receiptCode, MaterialTheme.colorScheme.primary)
                    }
                }
                if (exp != null) InfoRow(tr("Hạn sử dụng"), exp.date(), color, bold = true)
                b.manufactureDate?.let { InfoRow(tr("Ngày sản xuất"), it.date()) }
                InfoRow(tr("Còn lại / đã nhập"), "${b.quantity} / ${b.initialQuantity}")
                if (isAdmin) InfoRow(tr("Giá nhập"), b.costPrice.vnd(), bold = true)
                if (isAdmin && b.quantity > 0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onAdjust) {
                            Icon(Icons.Default.Edit, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(tr("Điều chỉnh"))
                        }
                        if (days != null && days < 0) {
                            TextButton(onClick = onDispose, colors = ButtonDefaults.textButtonColors(contentColor = ColorDanger)) {
                                Icon(Icons.Default.DeleteSweep, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(tr("Xuất hủy"))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BatchAdjustDialog(b: Batch, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var actual by remember { mutableStateOf(b.quantity) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Điều chỉnh lô %s", b.lotNumber.ifBlank { b.createdAt.date() })) },
        text = {
            Column {
                Text(tr("Số lượng trên hệ thống: %s", b.quantity))
                Text(
                    tr("Dùng khi kiểm kê lệch, hàng hư hỏng, móp méo hoặc trả nhà cung cấp."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                IntField(actual, { actual = it }, tr("Số lượng thực tế"))
                val diff = actual - b.quantity
                if (diff != 0) {
                    Text(
                        tr("Chênh lệch: %s%s", if (diff > 0) "+" else "", diff),
                        color = if (diff > 0) ColorSuccess else ColorDanger,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    try {
                        c.repo.adjustBatch(b.id, actual)
                        ctx.toast(tr("Đã cập nhật tồn kho"))
                        onDismiss()
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    }
                }
            }) { Text(tr("Cập nhật")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}

@Composable
private fun StockAdjustDialog(p: Product, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var actual by remember { mutableStateOf(p.stock) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Kiểm kê tồn kho")) },
        text = {
            Column {
                Text(p.displayName, fontWeight = FontWeight.SemiBold)
                Text(tr("Tồn trên hệ thống: %s", p.stock))
                Spacer(Modifier.height(8.dp))
                IntField(actual, { actual = it }, tr("Tồn thực tế đếm được"))
                val diff = actual - p.stock
                if (diff != 0) {
                    Text(
                        tr("Chênh lệch: %s%s", if (diff > 0) "+" else "", diff),
                        color = if (diff > 0) ColorSuccess else ColorDanger,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    try {
                        c.repo.adjustStock(p.id, actual)
                        ctx.toast(tr("Đã cập nhật tồn kho"))
                        onDismiss()
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    }
                }
            }) { Text(tr("Cập nhật")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}

// ============================ THÊM / SỬA ============================

@Composable
fun ProductEditScreen(nav: NavController, id: Long, initialBarcode: String = "") {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val categories by remember { c.repo.categoryDao.observeAll() }.collectAsState(initial = emptyList())

    var loaded by remember { mutableStateOf(id == 0L) }
    var original by remember { mutableStateOf<Product?>(null) }
    var name by remember { mutableStateOf("") }
    var sku by remember { mutableStateOf("") }
    var barcode by remember { mutableStateOf(initialBarcode) }
    var imagePath by remember { mutableStateOf("") }
    var imageUrl by remember { mutableStateOf("") }
    var importingImage by remember { mutableStateOf(false) }
    var uploadingImage by remember { mutableStateOf(false) }
    val cloud = c.cloud

    /** Chế độ máy chủ: đưa ảnh trong máy lên kho ảnh Supabase -> gán đường dẫn (web, app khách, máy khác đều thấy) */
    fun uploadPhoto(path: String) {
        val cs = cloud ?: return
        uploadingImage = true
        scope.launch {
            try {
                imageUrl = cs.uploadProductImage(path, sku.ifBlank { name })
                ctx.toast(tr("Đã đưa ảnh lên máy chủ. Bấm Lưu để áp dụng."))
            } catch (e: Exception) {
                ctx.toast(tr("Chưa đưa được ảnh lên máy chủ: %s. Ảnh vẫn giữ trong máy, có thể thử lại.", e.message ?: ""))
            } finally {
                uploadingImage = false
            }
        }
    }
    var brand by remember { mutableStateOf("") }
    var origin by remember { mutableStateOf("") }
    var variant by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("Chai") }
    var description by remember { mutableStateOf("") }
    var categoryId by remember { mutableStateOf<Long?>(null) }
    var costPrice by remember { mutableStateOf(0L) }
    var salePrice by remember { mutableStateOf(0L) }
    var minStock by remember { mutableStateOf(3) }
    var trackExpiry by remember { mutableStateOf(true) }
    var active by remember { mutableStateOf(true) }
    var initialStock by remember { mutableStateOf(0) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        if (id != 0L) {
            c.repo.productDao.get(id)?.let { p ->
                original = p
                name = p.name; sku = p.sku; barcode = p.barcode; imagePath = p.imagePath; imageUrl = p.imageUrl; brand = p.brand; origin = p.origin
                variant = p.variant; unit = p.unit; description = p.description; categoryId = p.categoryId
                costPrice = p.costPrice; salePrice = p.salePrice; minStock = p.minStock
                trackExpiry = p.trackExpiry; active = p.active
            }
            loaded = true
        }
    }

    val canToggleExpiry = original.let { it == null || it.stock == 0 }

    /** Dùng ảnh (chọn từ thư viện hoặc vừa chụp): thu nhỏ, nén, lưu vào máy; chế độ máy chủ thì đưa lên kho ảnh */
    fun useImage(uri: android.net.Uri, tempFile: java.io.File? = null) {
        importingImage = true
        scope.launch {
            try {
                val newPath = ProductImages.import(ctx, uri)
                // Ảnh vừa chọn trước đó (chưa lưu) thì xóa luôn
                if (imagePath.isNotBlank() && imagePath != original?.imagePath) ProductImages.delete(imagePath)
                imagePath = newPath
                uploadPhoto(newPath)
            } catch (e: Exception) {
                ctx.toast(e.message ?: tr("Không đọc được ảnh"))
            } finally {
                importingImage = false
                tempFile?.delete()          // ảnh chụp gốc (cỡ lớn) chỉ là file tạm
            }
        }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) useImage(uri)
    }

    // ----- Chụp ảnh bằng máy ảnh của điện thoại -----
    // File tạm trong cache/camera, chia sẻ cho ứng dụng máy ảnh qua FileProvider.
    // Giữ đường dẫn qua rememberSaveable: máy yếu có thể đóng app khi đang mở máy ảnh.
    var cameraPath by rememberSaveable { mutableStateOf("") }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraPath.takeIf { it.isNotBlank() }?.let { java.io.File(it) }
        cameraPath = ""
        if (ok && f != null && f.exists() && f.length() > 0) {
            useImage(androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f), f)
        } else {
            f?.delete()
        }
    }
    fun launchCamera() {
        try {
            val dir = java.io.File(ctx.cacheDir, "camera").apply { mkdirs() }
            dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 86_400_000L) it.delete() }  // dọn ảnh tạm cũ
            val f = java.io.File(dir, "chup-${System.currentTimeMillis()}.jpg")
            cameraPath = f.absolutePath
            takePhoto.launch(androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f))
        } catch (e: android.content.ActivityNotFoundException) {
            cameraPath = ""
            ctx.toast(tr("Không tìm thấy ứng dụng máy ảnh trên máy này"))
        }
    }
    // App có khai báo quyền máy ảnh (quét mã vạch) nên Android bắt buộc xin quyền trước khi mở máy ảnh hệ thống
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else ctx.toast(tr("Cần cho phép dùng máy ảnh để chụp ảnh sản phẩm"))
    }
    fun openCamera() {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) launchCamera() else cameraPermission.launch(android.Manifest.permission.CAMERA)
    }

    fun save() {
        saving = true
        scope.launch {
            try {
                val base = original ?: Product(sku = "", name = "")
                val p = base.copy(
                    name = name.trim(), sku = sku.trim().uppercase(), barcode = barcode.trim(), imagePath = imagePath, imageUrl = imageUrl.trim(), brand = brand.trim(),
                    origin = origin.trim(), variant = variant.trim(), unit = unit, categoryId = categoryId,
                    costPrice = costPrice, salePrice = salePrice, minStock = minStock, trackExpiry = trackExpiry,
                    description = description.trim(), active = active,
                    stock = if (original == null && !trackExpiry) initialStock else base.stock
                )
                c.repo.saveProduct(p)
                // Ảnh cũ đã được thay -> xóa file cũ cho gọn bộ nhớ
                val oldImage = original?.imagePath ?: ""
                if (oldImage.isNotBlank() && oldImage != imagePath) ProductImages.delete(oldImage)
                ctx.toast(tr("Đã lưu sản phẩm"))
                nav.popBackStack()
            } catch (e: Exception) {
                ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
            } finally {
                saving = false
            }
        }
    }

    AppScaffold(
        title = if (id == 0L) tr("Thêm sản phẩm") else tr("Sửa sản phẩm"),
        onBack = { nav.popBackStack() },
        actions = {
            IconButton(onClick = { save() }, enabled = loaded && !saving && !uploadingImage) { Icon(Icons.Default.Save, tr("Lưu")) }
        }
    ) { padding ->
        if (!loaded) {
            LoadingBox(Modifier.padding(padding))
        } else {
            Column(
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SectionCard(tr("Ảnh sản phẩm")) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(110.dp)) {
                            ProductThumb(imagePath.ifBlank { imageUrl.trim() }, brand.ifBlank { name.ifBlank { "?" } }, Modifier.fillMaxSize(), MaterialTheme.shapes.large)
                            if (importingImage) {
                                Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.3f), MaterialTheme.shapes.large), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(28.dp), color = Color.White)
                                }
                            }
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }, enabled = !importingImage) {
                                Icon(Icons.Default.AddPhotoAlternate, null)
                                Spacer(Modifier.width(6.dp))
                                Text(if (imagePath.isBlank()) tr("Chọn ảnh") else tr("Đổi ảnh"))
                            }
                            OutlinedButton(onClick = { openCamera() }, enabled = !importingImage) {
                                Icon(Icons.Default.PhotoCamera, null)
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Chụp ảnh"))
                            }
                            if (cloud != null && imagePath.isNotBlank() && imageUrl.isBlank()) {
                                OutlinedButton(onClick = { uploadPhoto(imagePath) }, enabled = !uploadingImage) {
                                    Icon(Icons.Default.CloudUpload, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr("Đưa ảnh lên máy chủ"))
                                }
                            }
                            if (uploadingImage) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(tr("Đang đưa ảnh lên máy chủ..."), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (imagePath.isNotBlank()) {
                                TextButton(onClick = {
                                    imagePath = ""
                                    // Ảnh do app vừa đưa lên kho ảnh của cửa hàng: bỏ luôn đường dẫn
                                    if (imageUrl.contains("/storage/v1/object/public/product-images/")) imageUrl = ""
                                }) {
                                    Icon(Icons.Default.Delete, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(tr("Bỏ ảnh"))
                                }
                            }
                            Text(
                                if (cloud != null) tr("Ảnh tự đưa lên máy chủ để hiện trên web và app khách. Ảnh vuông, nền sáng sẽ đẹp nhất.")
                                else tr("Chụp sản phẩm trên nền sáng, ảnh vuông sẽ đẹp nhất."),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = imageUrl,
                        onValueChange = { imageUrl = it.trim() },
                        label = { Text(tr("Đường dẫn ảnh trên web (không bắt buộc)")) },
                        placeholder = { Text("https://...") },
                        supportingText = {
                            Text(
                                if (imageUrl.isNotBlank() && !imageUrl.startsWith("http")) tr("Đường dẫn phải bắt đầu bằng http:// hoặc https://")
                                else tr("Ảnh này hiện trên app khách và bản web. Ảnh chụp trong máy được ưu tiên trên máy này."),
                                color = if (imageUrl.isNotBlank() && !imageUrl.startsWith("http")) ColorDanger else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                SectionCard(tr("Thông tin cơ bản")) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(name, { name = it }, label = { Text(tr("Tên sản phẩm *")) }, modifier = Modifier.fillMaxWidth())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(sku, { sku = it }, Modifier.weight(1f), label = { Text(tr("Mã SKU *")) }, singleLine = true)
                            TextButton(onClick = {
                                val prefix = brand.filter { it.isLetter() }.take(3).uppercase().ifBlank { "SP" }
                                sku = prefix + "-" + (System.currentTimeMillis() % 1_000_000L).toString().padStart(6, '0')
                            }) { Text(tr("Tạo mã")) }
                        }
                        OutlinedTextField(
                            value = barcode,
                            onValueChange = { barcode = it.trim() },
                            label = { Text(tr("Mã vạch (quét từ hộp sản phẩm)")) },
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Default.QrCode, null) },
                            trailingIcon = {
                                IconButton(onClick = { BarcodeScanner.scan(ctx) { code -> barcode = code; beep() } }) {
                                    Icon(Icons.Default.QrCodeScanner, tr("Quét mã vạch"), tint = MaterialTheme.colorScheme.primary)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(brand, { brand = it }, Modifier.weight(1f), label = { Text(tr("Thương hiệu")) }, singleLine = true)
                            OutlinedTextField(origin, { origin = it }, Modifier.weight(1f), label = { Text(tr("Xuất xứ")) }, singleLine = true)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                variant, { variant = it }, Modifier.weight(1.4f),
                                label = { Text(tr("Dung tích / màu")) },
                                placeholder = { Text(tr("VD: 50ml, Màu 06")) },
                                singleLine = true
                            )
                            SelectField(
                                label = tr("Đơn vị"),
                                options = ProductUnit.all,
                                selected = unit,
                                itemText = { tr(it) },
                                onSelect = { unit = it },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        SelectField(
                            label = tr("Danh mục"),
                            options = CatTree(categories).selectable(),
                            selected = categories.find { it.id == categoryId },
                            itemText = { CatTree(categories).path(it.id) },
                            onSelect = { cat ->
                                categoryId = cat.id
                                if (original == null) trackExpiry = !cat.name.contains("Dụng cụ", ignoreCase = true)
                            }
                        )
                    }
                }
                SectionCard(tr("Giá & kho")) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        MoneyField(costPrice, { costPrice = it }, tr("Giá vốn"))
                        MoneyField(salePrice, { salePrice = it }, tr("Giá bán *"))
                        if (salePrice in 1 until costPrice) {
                            Text(tr("Giá bán đang thấp hơn giá vốn"), color = ColorDanger, style = MaterialTheme.typography.bodySmall)
                        } else if (salePrice > 0 && costPrice > 0) {
                            Text(
                                tr("Lãi gộp: %s (%s%%)", (salePrice - costPrice).vnd(), "%.1f".format((salePrice - costPrice) * 100.0 / salePrice)),
                                color = ColorSuccess,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        IntField(minStock, { minStock = it }, tr("Cảnh báo khi tồn ≤"))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("Quản lý theo lô & hạn sử dụng"))
                                Text(
                                    if (canToggleExpiry) tr("Bật cho mỹ phẩm: mỗi lần nhập ghi số lô và HSD, bán lô hết hạn trước")
                                    else tr("Không thể đổi khi sản phẩm còn tồn kho"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = trackExpiry, onCheckedChange = { trackExpiry = it }, enabled = canToggleExpiry)
                        }
                        if (original == null && !trackExpiry) {
                            IntField(initialStock, { initialStock = it }, tr("Tồn kho ban đầu"))
                        }
                        if (original == null && trackExpiry) {
                            Text(
                                tr("Sau khi lưu, tạo phiếu nhập kho để nhập số lượng kèm số lô và hạn sử dụng."),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (original != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("Đang kinh doanh"), Modifier.weight(1f))
                                Switch(checked = active, onCheckedChange = { active = it })
                            }
                        }
                    }
                }
                SectionCard(tr("Mô tả")) {
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text(tr("Công dụng, thành phần, cách dùng...")) },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Button(onClick = { save() }, enabled = !saving && !uploadingImage, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    Text(tr("Lưu sản phẩm"))
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
