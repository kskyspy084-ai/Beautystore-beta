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
import android.net.Uri
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import com.beautystore.customer.data.CategoryTree
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlin.math.floor

@Composable
fun CatalogScreen(nav: NavHostController) {
    val st = appState()
    var query by remember { mutableStateOf("") }
    var searchTerm by remember { mutableStateOf("") }
    var group by remember { mutableStateOf<Long?>(null) }
    var child by remember { mutableStateOf<Long?>(null) }
    // Bộ lọc: mặc định chỉ hiện hàng còn bán (gần một nửa sản phẩm đang hết hàng), thương hiệu, sắp xếp
    var inStockOnly by remember { mutableStateOf(true) }
    var brand by remember { mutableStateOf<String?>(null) }
    var sortIdx by remember { mutableStateOf(0) }
    var brandMenu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    val brands = rememberLoad { st.repo.brands() }
    LaunchedEffect(query) { delay(350); searchTerm = query }
    // Mở từ trang chủ: chọn sẵn nhóm
    LaunchedEffect(st.catalogGroup) { st.catalogGroup?.let { group = it; child = null; st.catalogGroup = null } }
    val categories = rememberLoad { st.repo.categories() }
    val tree = remember(categories.data) { CategoryTree(categories.data.orEmpty()) }

    // ----- Danh sách sản phẩm: tải 40 sản phẩm mỗi lần, cuộn gần cuối thì tải tiếp -----
    val shown = remember { mutableStateListOf<CatalogItem>() }
    var total by remember { mutableStateOf<Int?>(null) }
    var loading by remember { mutableStateOf(false) }
    var reachedEnd by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val filterKey = "$searchTerm|$group|$child|${tree.groups.size}|$inStockOnly|$brand|$sortIdx"
    // Mỗi bộ lọc một trạng thái cuộn mới (luôn từ đầu danh sách).
    // KHÔNG gọi gridState.scrollToItem(0) lúc danh sách đang trống: lưới chưa hiện nên lệnh cuộn chờ mãi,
    // làm lần tải đầu không bao giờ chạy (màn Sản phẩm quay "đang tải" không dừng).
    val gridState = remember(filterKey) { LazyGridState() }
    val currentKey by rememberUpdatedState(filterKey)
    val scope = rememberCoroutineScope()

    suspend fun loadPage(key: String) {
        if (loading || reachedEnd) return
        loading = true; error = null
        try {
            val (page, t) = st.repo.catalogPage(group?.let { tree.ids(it, child) }, searchTerm, tree.isOther(group), shown.size,
                inStockOnly = inStockOnly, brand = brand, order = Repo.SORTS[sortIdx].second)
            if (key != currentKey) return          // bộ lọc đã đổi trong lúc tải: bỏ kết quả cũ
            shown.addAll(page.filter { p -> shown.none { it.id == p.id } })
            if (t != null) total = t
            if (page.size < 40) reachedEnd = true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e                                // đổi bộ lọc: lần tải cũ bị hủy, không phải lỗi
        } catch (e: Exception) {
            error = e.message ?: "Không tải được sản phẩm"
        } finally { loading = false }
    }
    // Đổi bộ lọc / tìm kiếm: tải lại từ đầu
    LaunchedEffect(filterKey) {
        shown.clear(); total = null; reachedEnd = false; loading = false
        loadPage(filterKey)
    }
    // Cuộn gần cuối: tải tiếp
    LaunchedEffect(gridState, filterKey) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last -> if (shown.isNotEmpty() && last >= shown.size - 8) loadPage(filterKey) }
    }

    Column(Modifier.fillMaxSize()) {
        AppHeader("Sản phẩm") { HoldCartButton(nav) }
        OutlinedTextField(
            query, { query = it }, placeholder = { Text("Tìm tên, thương hiệu...") },
            leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Color.White, focusedContainerColor = Color.White),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
        )
        if (searchTerm.isBlank()) {
            LazyRow(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { CategoryChip("Tất cả", "", group == null) { group = null; child = null } }
                items(tree.groups, key = { it.id }) { g -> CategoryChip(g.name.orEmpty(), g.icon.orEmpty(), group == g.id) { group = g.id; child = null } }
            }
            val kids = group?.let { tree.children[it] }.orEmpty()
            AnimatedVisibility(kids.size > 1) {
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { SubChip("Tất cả", child == null) { child = null } }
                    items(kids, key = { it.id }) { k -> SubChip(k.name.orEmpty(), child == k.id) { child = k.id } }
                }
            }
            Spacer(Modifier.height(6.dp))
        } else Spacer(Modifier.height(12.dp))
        // Hàng nút lọc: Còn hàng · Thương hiệu · Sắp xếp
        Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterPill(if (inStockOnly) "✓ Còn hàng" else "Còn hàng", inStockOnly) { inStockOnly = !inStockOnly }
            // Chỉ hiện lọc thương hiệu khi sản phẩm có nhập thương hiệu
            if (brands.data.orEmpty().isNotEmpty() || brand != null) Box {
                FilterPill((brand ?: "Thương hiệu") + " ▾", brand != null) { brandMenu = true }
                DropdownMenu(expanded = brandMenu, onDismissRequest = { brandMenu = false }, modifier = Modifier.heightIn(max = 420.dp)) {
                    DropdownMenuItem(text = { Text("Tất cả thương hiệu") }, onClick = { brand = null; brandMenu = false })
                    brands.data.orEmpty().forEach { b ->
                        DropdownMenuItem(text = { Text("${b.brand} (${b.productCount})") }, onClick = { brand = b.brand; brandMenu = false })
                    }
                }
            }
            Box {
                FilterPill((if (sortIdx == 0) "Sắp xếp" else Repo.SORTS[sortIdx].first) + " ▾", sortIdx != 0) { sortMenu = true }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    Repo.SORTS.forEachIndexed { i, s -> DropdownMenuItem(text = { Text(s.first) }, onClick = { sortIdx = i; sortMenu = false }) }
                }
            }
        }
        when {
            shown.isEmpty() && error != null -> ErrorBox(error!!, { scope.launch { loadPage(filterKey) } })
            shown.isEmpty() && (loading || total == null && !reachedEnd) -> LoadingBox()
            shown.isEmpty() -> EmptyBox("Không tìm thấy sản phẩm phù hợp")
            else -> {
                Text("${String.format("%,d", total ?: shown.size).replace(',', '.')} sản phẩm", color = Muted, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 20.dp, bottom = 8.dp))
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(2), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(shown, key = { it.id }) { p -> ProductCard(p) { nav.navigate("product/${p.id}") } }
                    item(span = { GridItemSpan(2) }) {
                        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                            when {
                                loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = Accent)
                                error != null -> TextButton(onClick = { scope.launch { loadPage(filterKey) } }) { Text("Tải lại", color = Accent) }
                                reachedEnd -> Text("Đã xem hết ${shown.size} sản phẩm", color = Muted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Chip nhóm lớn: biểu tượng + tên; đang chọn thì nền đậm */
@Composable
private fun CategoryChip(label: String, icon: String, on: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .background(if (on) Ink else Color.White, RoundedCornerShape(50))
            .border(1.dp, if (on) Ink else Line, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        if (icon.isNotBlank()) Text(icon, style = MaterialTheme.typography.labelLarge)
        Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge, color = if (on) Color.White else Ink)
    }
}

/** Nút lọc (còn hàng / thương hiệu / sắp xếp) */
@Composable
private fun FilterPill(label: String, on: Boolean, onClick: () -> Unit) {
    Text(
        label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1,
        color = if (on) Accent else Ink,
        modifier = Modifier
            .background(if (on) AccentSoft else Color.White, RoundedCornerShape(50))
            .border(1.dp, if (on) Accent else Line, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    )
}

/** Chip danh mục con: nhỏ, nền hồng nhạt khi chọn */
@Composable
private fun SubChip(label: String, on: Boolean, onClick: () -> Unit) {
    Text(
        label, style = MaterialTheme.typography.labelMedium, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
        color = if (on) Accent else Ink,
        modifier = Modifier
            .background(if (on) AccentSoft else Color.Transparent, RoundedCornerShape(50))
            .border(1.dp, if (on) Accent else Line, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
private fun ProductCard(p: CatalogItem, onClick: () -> Unit) {
    Column(
        Modifier.background(Color.White, RoundedCornerShape(16.dp)).border(1.dp, Line, RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box {
            ProductArt(p.name, Modifier.fillMaxWidth().aspectRatio(1f), 12.dp, p.imageUrl)
            DealBadge(p.percentOff, if (p.onDeal) dealKindLabel(p.dealKind) else null, Modifier.align(Alignment.TopStart).padding(6.dp))
        }
        if (!p.brand.isNullOrBlank()) Text(p.brand.uppercase(), color = Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.heightIn(min = 40.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PriceText(p.price, if (p.onDeal) p.salePrice else null, Modifier.weight(1f))
            Text(stockText(p), color = if (!p.inStock || p.stockHint <= 3) Warning else Success, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun stockText(p: CatalogItem) = when {
    !p.inStock -> "Hết hàng"
    p.stockHint <= 3 -> "Còn " + p.stockHint
    else -> "Còn hàng"
}

@Composable
fun ProductScreen(nav: NavHostController, id: Long) {
    val st = appState()
    val ctx = LocalContext.current
    val product = rememberLoad(id) { st.repo.product(id) }
    val similar = rememberLoad(product.data?.id) { product.data?.let { st.repo.similar(it) }.orEmpty() }
    val account = st.account
    val p = product.data

    Column(Modifier.fillMaxSize().background(Color.White)) {
        when {
            p == null && product.error != null -> { AppHeader("Sản phẩm", onBack = { nav.popBackStack() }); ErrorBox(product.error!!, { product.reload() }) }
            p == null && product.loading -> { AppHeader("Sản phẩm", onBack = { nav.popBackStack() }); LoadingBox() }
            p == null -> { AppHeader("Sản phẩm", onBack = { nav.popBackStack() }); EmptyBox("Sản phẩm không còn kinh doanh") }
            else -> {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Box {
                        ProductArt(p.name, Modifier.fillMaxWidth().height(300.dp), 0.dp, p.imageUrl)
                        IconButton(
                            onClick = { nav.popBackStack() },
                            modifier = Modifier.padding(12.dp).background(Color.White, CircleShape)
                        ) { Icon(Icons.Default.ArrowBack, contentDescription = "Quay lại", tint = Ink) }
                        Box(Modifier.align(Alignment.TopEnd).padding(12.dp).background(Color.White, CircleShape)) { HoldCartButton(nav) }
                    }
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column {
                            Text(listOfNotNull(p.brand?.ifBlank { null }, p.origin?.ifBlank { null }).joinToString(" · ").uppercase(),
                                color = Muted, style = MaterialTheme.typography.labelMedium)
                            Text(p.name.orEmpty(), style = MaterialTheme.typography.titleLarge)
                        }
                        if (p.onDeal) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                DealBadge(p.percentOff, dealKindLabel(p.dealKind))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    listOfNotNull(
                                        p.dealTitle?.ifBlank { null },
                                        p.dealRemaining?.let { "còn $it suất" },
                                        p.dealEndAt?.let { "đến " + it.date() }
                                    ).joinToString(" · "),
                                    color = Danger, style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PriceText(p.price, if (p.onDeal) p.salePrice else null, big = true)
                            Spacer(Modifier.width(10.dp))
                            // Điểm dự kiến theo hạng của khách
                            if (account?.linked == true && account.loyaltyEnabled && account.earnStep > 0) {
                                val mult = account.tier?.multiplier ?: 1.0
                                val pts = floor(p.price * mult / account.earnStep).toInt()
                                if (pts > 0) {
                                    Row(Modifier.background(GoldBg, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Star, null, tint = GoldInk, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("+$pts điểm" + (account.tier?.name?.let { " (hạng $it)" } ?: ""), color = GoldInk,
                                            style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                        if (!p.variant.isNullOrBlank()) {
                            Text("Phân loại: ${p.variant}" + (p.unit?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodyMedium)
                        }
                        Row(
                            Modifier.fillMaxWidth().background(if (p.inStock) SuccessBg else WarningBg, RoundedCornerShape(14.dp)).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Storefront, null, tint = if (p.inStock) Success else Warning)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                (if (p.inStock) "Còn hàng tại shop" else "Tạm hết hàng") +
                                    (p.nearestExpiry?.let { " · HSD đến " + it.date() } ?: ""),
                                color = if (p.inStock) Success else Warning, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        if (!p.description.isNullOrBlank()) {
                            Text("Mô tả", style = MaterialTheme.typography.titleSmall)
                            Text(p.description, color = Muted, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    // Sản phẩm cùng loại (cùng danh mục, còn hàng)
                    val sims = similar.data.orEmpty()
                    if (sims.isNotEmpty()) {
                        Text("Sản phẩm cùng loại", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Ink,
                            modifier = Modifier.padding(start = 20.dp, bottom = 10.dp))
                        LazyRow(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(sims, key = { it.id }) { s ->
                                Column(Modifier.width(140.dp).clickable { nav.navigate("product/${s.id}") }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    ProductArt(s.name, Modifier.size(140.dp), 12.dp, s.imageUrl)
                                    Text(s.title, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, color = Ink)
                                    PriceText(s.price, if (s.onDeal) s.salePrice else null)
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = {
                        // Hỏi về đúng sản phẩm này: chép sẵn câu hỏi kèm tên sản phẩm rồi mở Zalo của shop
                        val phone = st.store.phone.filter { it.isDigit() }
                        if (phone.isBlank()) nav.navigate("chat") else {
                            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("BeautyStore", "Shop ơi, tư vấn giúp mình sản phẩm: ${p.title}"))
                            ctx.toast("Đã chép tên sản phẩm, dán vào tin nhắn Zalo")
                            try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://zalo.me/$phone"))) } catch (e: Exception) { nav.navigate("chat") }
                        }
                    }, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Outlined.ChatBubbleOutline, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Hỏi shop")
                    }
                    Button(
                        enabled = p.inStock,
                        onClick = {
                            // Tối đa: tồn kho (đã trừ hàng đang được giữ); hàng ưu đãi thêm giới hạn số suất
                            val stockMax = p.stockHint.coerceAtLeast(1)
                            val max = if (p.onDeal) minOf(stockMax, p.dealRemaining ?: stockMax) else stockMax
                            val added = st.addToHold(
                                HoldItem(
                                    productId = p.id, name = p.title, price = p.price, originalPrice = p.salePrice,
                                    dealId = if (p.onDeal) p.dealId else null, quantity = 1, max = max, imageUrl = p.imageUrl
                                )
                            )
                            ctx.toast(if (added) "Đã thêm vào giỏ giữ hàng" else "Đã đạt số lượng tối đa có thể giữ")
                        },
                        modifier = Modifier.weight(1.4f).height(50.dp), shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Outlined.ShoppingBag, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (p.inStock) "Thêm vào giỏ giữ hàng" else "Tạm hết hàng")
                    }
                }
            }
        }
    }
}

/** Liên hệ shop (chat trực tiếp trong app sẽ có ở bản sau) */
@Composable
fun ChatScreen(onBack: (() -> Unit)? = null) {
    val st = appState()
    val ctx = LocalContext.current
    val store = st.store
    val phone = store.phone.filter { it.isDigit() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Quay lại", tint = Ink) }
                Spacer(Modifier.width(4.dp))
            }
            Box(Modifier.size(42.dp).background(AccentSoft, CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Storefront, null, tint = Accent) }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(store.name.ifBlank { "Shop" }, style = MaterialTheme.typography.titleMedium)
                if (store.address.isNotBlank()) Text(store.address, color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LineCard {
                Text("Hỏi shop về sản phẩm, giữ hàng, tư vấn chăm sóc da", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text("Chat trực tiếp trong ứng dụng sẽ có ở bản cập nhật tới. Hiện bạn có thể nhắn Zalo hoặc gọi cho shop:",
                    color = Muted, style = MaterialTheme.typography.bodyMedium)
            }
            Button(
                onClick = {
                    if (phone.isBlank()) ctx.toast("Shop chưa cập nhật số điện thoại")
                    else ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://zalo.me/$phone")))
                },
                modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Outlined.ChatBubbleOutline, null)
                Spacer(Modifier.width(8.dp))
                Text("Nhắn Zalo cho shop")
            }
            OutlinedButton(
                onClick = {
                    if (phone.isBlank()) ctx.toast("Shop chưa cập nhật số điện thoại")
                    else ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                },
                modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.Call, null)
                Spacer(Modifier.width(8.dp))
                Text(if (phone.isBlank()) "Gọi shop" else "Gọi ${store.phone}")
            }
        }
    }
}
