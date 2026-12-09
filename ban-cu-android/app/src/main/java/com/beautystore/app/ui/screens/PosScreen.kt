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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction

/**
 * Số lượng có thể bán của từng sản phẩm = tổng các lô còn hàng và còn hạn
 * (sản phẩm không có HSD: tất cả các lô còn hàng)
 */
class Availability(private val map: Map<Long, SellableStock>) {
    fun qty(p: Product): Int = map[p.id]?.qty ?: 0
    fun nearestExpiry(p: Product): Long? = if (p.trackExpiry) map[p.id]?.nearestExpiry else null
}

@Composable
fun rememberAvailability(): Availability {
    val c = LocalContainer.current
    val today = remember { Expiry.today() }
    val list by remember { c.repo.batchDao.observeSellable(today) }.collectAsState(initial = emptyList())
    return remember(list) { Availability(list.associateBy { it.productId }) }
}

@Composable
fun PosScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cart = c.cart
    val warnDays = c.settings.expiryWarningDays
    val products by remember { c.repo.productDao.observeActive() }.collectAsState(initial = emptyList())
    val categories by remember { c.repo.categoryDao.observeAll() }.collectAsState(initial = emptyList())
    val availability = rememberAvailability()
    // Hàng đang khuyến mại / giảm giá / thanh lý: giá ưu đãi thấp nhất đang chạy của từng sản phẩm
    val activeDeals by remember { c.repo.dealDao.observeActive() }.collectAsState(initial = emptyList())
    val deals = remember(activeDeals) {
        val now = System.currentTimeMillis()
        activeDeals.filter { it.applicableAt(now) }.groupBy { it.productId }.mapValues { (_, list) -> list.minBy { it.dealPrice } }
    }
    var dealOnly by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var catGroup by rememberSaveable { mutableStateOf<Long?>(null) }
    var catChild by rememberSaveable { mutableStateOf<Long?>(null) }
    val catTree = remember(categories) { CatTree(categories) }
    var continuous by rememberSaveable { mutableStateOf(false) }
    var nearExpiryOnly by rememberSaveable { mutableStateOf(false) }
    val today = remember { Expiry.today() }
    val user = LocalUser.current
    // ----- Đơn tạm -----
    var showDrafts by remember { mutableStateOf(false) }
    var drafts by remember { mutableStateOf<List<PosDraft>?>(null) }
    var draftCount by remember { mutableStateOf(0) }
    fun reloadDrafts() {
        scope.launch {
            try { c.drafts.list(user).also { drafts = it; draftCount = it.size } } catch (e: Exception) { drafts = emptyList(); ctx.toast(e.message ?: tr("Có lỗi xảy ra")) }
        }
    }
    LaunchedEffect(Unit) { try { draftCount = c.drafts.list(user).size } catch (_: Exception) { } }

    val filtered = remember(products, query, catGroup, catChild, catTree, nearExpiryOnly, availability, dealOnly, deals) {
        val q = query.trim()
        products.filter { p ->
            // Có chữ tìm kiếm: tìm trên toàn bộ sản phẩm; không có: lọc theo danh mục
            (q.isNotBlank() || catTree.matches(catGroup, catChild, p.categoryId)) &&
                (!dealOnly || deals.containsKey(p.id)) &&
                (!nearExpiryOnly || availability.nearestExpiry(p)?.let { Expiry.daysLeft(it, today) <= warnDays } == true) &&
                (q.isBlank() || p.name.contains(q, true) || p.sku.contains(q, true) ||
                    p.brand.contains(q, true) || p.variant.contains(q, true) || p.barcode.contains(q))
        }
    }

    /** Thêm 1 sản phẩm vào giỏ. Trả về true nếu thêm được */
    fun addProduct(p: Product, notify: Boolean): Boolean {
        val max = availability.qty(p)
        val inCart = cart.quantityOf(p.id)
        return when {
            !p.active -> {
                ctx.toast(tr("%s đã ngừng kinh doanh", p.name))
                false
            }
            max - inCart <= 0 -> {
                ctx.toast(if (p.trackExpiry && p.stock > 0) tr("Hết hàng còn hạn sử dụng") else tr("Sản phẩm đã hết hàng"))
                false
            }
            else -> {
                // Đang có ưu đãi còn suất (trừ số đã cho vào giỏ): dòng giá ưu đãi; hết suất: dòng giá thường
                val deal = deals[p.id]?.takeIf { d ->
                    d.dealPrice < p.salePrice && (d.remaining == null || d.remaining!! - cart.dealQuantity(d.id) > 0)
                }
                if (deal != null) cart.add(p.copy(salePrice = deal.dealPrice), max, deal.id) else cart.add(p, max)
                if (deal == null && deals[p.id] != null && notify) ctx.toast(tr("Đã hết suất ưu đãi, tính giá thường"))
                if (notify) {
                    beep()
                    ctx.toast(tr("Đã thêm: %s", p.displayName))
                }
                true
            }
        }
    }

    /** Xử lý mã từ camera hoặc máy quét cầm tay */
    fun handleCode(code: String, fromCamera: Boolean) {
        scope.launch {
            // Thẻ thành viên trên app khách hàng: BSC:<số điện thoại>
            if (code.startsWith("BSC:", ignoreCase = true)) {
                val phone = code.substring(4).filter { it.isDigit() }
                val found = c.repo.customerDao.findByPhone(phone)
                if (found != null) {
                    c.cart.customer = found
                    beep()
                    ctx.toast(tr("Đã chọn khách %s (%s điểm)", found.name, found.points))
                } else {
                    ctx.toast(tr("Không tìm thấy khách có số %s", phone))
                }
                query = ""
                return@launch
            }
            var added = false
            when (val r = c.repo.findByCode(code)) {
                is ScanResult.Found -> {
                    added = addProduct(r.product, true)
                    query = ""
                }
                is ScanResult.NotFound -> {
                    // Gõ tên rồi bấm Enter: nếu chỉ còn đúng 1 sản phẩm khớp thì thêm luôn
                    val single = if (fromCamera) null else filtered.singleOrNull()
                    if (single != null) {
                        added = addProduct(single, true)
                        query = ""
                    } else if (fromCamera || filtered.isEmpty()) {
                        query = r.code
                        ctx.toast(tr("Không tìm thấy sản phẩm có mã %s", r.code))
                    }
                }
            }
            if (added && fromCamera && continuous) {
                BarcodeScanner.scan(ctx) { handleCode(it, true) }
            }
        }
    }

    AppScaffold(
        title = tr("Bán hàng"),
        actions = {
            IconButton(onClick = { drafts = null; showDrafts = true; reloadDrafts() }) {
                BadgedBox(badge = { if (draftCount > 0) Badge { Text("$draftCount") } }) {
                    Icon(Icons.Default.PendingActions, tr("Đơn tạm"))
                }
            }
            if (cart.lines.isNotEmpty()) {
                IconButton(onClick = { cart.clear() }) { Icon(Icons.Default.RemoveShoppingCart, tr("Xóa giỏ hàng")) }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { BarcodeScanner.scan(ctx) { handleCode(it, true) } },
                icon = { Icon(Icons.Default.QrCodeScanner, null) },
                text = { Text(tr("Quét mã")) }
            )
        },
        bottomBar = {
            if (cart.lines.isNotEmpty()) CartBar(cart.totalQuantity, cart.subtotal) { nav.navigate("checkout") }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (cart.draftId != null) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        tr("Đang tiếp tục đơn tạm %s", cart.draftCode) + (cart.draftOwner?.let { " " + tr("của %s", it) } ?: ""),
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold
                    )
                }
            }
            SearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = tr("Tìm tên, thương hiệu, SKU, mã vạch..."),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                onScan = { BarcodeScanner.scan(ctx) { handleCode(it, true) } },
                onSearch = { if (query.isNotBlank()) handleCode(query.trim(), false) }
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp)
            ) {
                item {
                    FilterChip(
                        selected = continuous,
                        onClick = { continuous = !continuous },
                        label = { Text(tr("Quét liên tục")) },
                        leadingIcon = { Icon(Icons.Default.Repeat, null, Modifier.size(16.dp)) }
                    )
                }
                if (deals.isNotEmpty()) {
                    item {
                        FilterChip(
                            selected = dealOnly,
                            onClick = { dealOnly = !dealOnly },
                            label = { Text(tr("Ưu đãi (%s)", deals.size)) },
                            leadingIcon = { Icon(Icons.Default.LocalOffer, null, Modifier.size(16.dp)) }
                        )
                    }
                }
                item {
                    FilterChip(
                        selected = nearExpiryOnly,
                        onClick = { nearExpiryOnly = !nearExpiryOnly },
                        label = { Text(tr("Cận date")) },
                        leadingIcon = { Icon(Icons.Default.EventBusy, null, Modifier.size(16.dp)) }
                    )
                }
            }
            if (query.isBlank() && categories.isNotEmpty()) {
                CategoryTreeChips(catTree, products.map { it.categoryId }, catGroup, catChild, { g, ch -> catGroup = g; catChild = ch },
                    Modifier.padding(bottom = 4.dp))
            }
            if (filtered.isEmpty()) EmptyState(tr("Không tìm thấy sản phẩm phù hợp"))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 158.dp),
                contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(filtered, key = { it.id }) { p ->
                    val inCart = cart.quantityOf(p.id)
                    val nearest = availability.nearestExpiry(p)
                    PosProductCard(
                        p = p,
                        inCart = inCart,
                        available = availability.qty(p),
                        daysLeft = nearest?.let { Expiry.daysLeft(it, today) },
                        warnDays = warnDays,
                        deal = deals[p.id]?.takeIf { it.dealPrice < p.salePrice },
                        dealLeft = deals[p.id]?.remaining?.let { it - cart.dealQuantity(deals[p.id]!!.id) }
                    ) { addProduct(p, false) }
                }
            }
        }
    }

    if (showDrafts) {
        DraftListDialog(
            drafts = drafts,
            currentId = cart.draftId,
            onResume = { d ->
                scope.launch {
                    try {
                        // Giỏ đang bán dở (khác đơn này) -> lưu thành đơn tạm trước để không mất
                        if (cart.lines.isNotEmpty() && cart.draftId != d.id) {
                            val code = c.drafts.save(cart.draftId, cart.lines.toList(), cart.customer, cart.extras, cart.subtotal, user)
                            ctx.toast(tr("Giỏ đang bán dở đã được lưu thành đơn tạm %s", code))
                        }
                        val notes = loadDraftIntoCart(c, d)
                        showDrafts = false
                        ctx.toast(if (notes.isEmpty()) tr("Đã mở đơn tạm %s", d.code) else tr("Đã mở đơn tạm %s. Lưu ý: %s", d.code, notes.joinToString("; ")))
                        if (cart.lines.isNotEmpty()) nav.navigate("checkout")
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    }
                }
            },
            onDelete = { d ->
                scope.launch {
                    try {
                        c.drafts.delete(d.id)
                        if (cart.draftId == d.id) { cart.draftId = null; cart.draftCode = ""; cart.draftOwner = null }
                        ctx.toast(tr("Đã xóa đơn tạm %s", d.code))
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    }
                    reloadDrafts()
                }
            },
            onDismiss = { showDrafts = false }
        )
    }
}

@Composable
private fun PosProductCard(
    p: Product,
    inCart: Int,
    available: Int,
    daysLeft: Int?,
    warnDays: Int,
    deal: ProductDeal?,
    dealLeft: Int?,
    onClick: () -> Unit
) {
    val remaining = available - inCart
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = if (inCart > 0) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(1.15f)) {
                ProductThumb(
                    imagePath = p.photo,
                    label = p.brand.ifBlank { p.name },
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(0.dp)
                )
                if (daysLeft != null && daysLeft <= warnDays) {
                    Text(
                        tr("HSD %s ngày", daysLeft),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .background(if (daysLeft <= 30) ColorDanger else ColorWarning, RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                if (deal != null) {
                    val pct = Math.round((p.salePrice - deal.dealPrice) * 100.0 / p.salePrice)
                    Text(
                        tr(DealKind.label(deal.kind)) + " -$pct%" + (dealLeft?.let { " • " + tr("còn %s suất", it.coerceAtLeast(0)) } ?: ""),
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                            .background(ColorDanger, RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                if (inCart > 0) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(28.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("$inCart", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (remaining <= 0) {
                    Box(
                        Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center
                    ) { Text(tr("Hết hàng"), color = Color.White, fontWeight = FontWeight.Bold) }
                }
            }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                if (p.brand.isNotBlank()) {
                    Text(
                        p.brand.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                if (p.variant.isNotBlank()) {
                    Text(p.variant, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (deal != null) {
                        Column(Modifier.weight(1f)) {
                            Text(deal.dealPrice.vnd(), color = ColorDanger, fontWeight = FontWeight.Bold)
                            Text(
                                p.salePrice.vnd(),
                                style = MaterialTheme.typography.labelSmall.copy(textDecoration = TextDecoration.LineThrough),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(p.salePrice.vnd(), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    }
                    if (remaining > 0) {
                        Text(
                            tr("Còn %s", remaining),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (remaining <= p.minStock) ColorWarning else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CartBar(count: Int, total: Long, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .background(Brush.linearGradient(LocalBrandGradient.current))
                .clickable(onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(36.dp).background(Color.White.copy(alpha = 0.22f), CircleShape),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Default.ShoppingBag, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(tr("Giỏ hàng: %s sản phẩm", count), color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.labelMedium)
                Text(total.vnd(), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            }
            Text(tr("Thanh toán"), color = Color.White, fontWeight = FontWeight.Bold)
            Icon(Icons.Default.ChevronRight, null, tint = Color.White)
        }
    }
}
