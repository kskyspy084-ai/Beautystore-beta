@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.beautystore.customer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.beautystore.customer.appState
import com.beautystore.customer.data.*
import com.beautystore.customer.openTab
import com.beautystore.customer.ui.components.*
import com.beautystore.customer.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(nav: NavHostController) {
    val st = appState()
    val scope = rememberCoroutineScope()
    val account = st.account
    val newest = rememberLoad { st.repo.catalog(newest = true, limit = 12).filter { it.inStock } }
    val best = rememberLoad { st.repo.bestSellers(12) }
    val categories = rememberLoad { st.repo.categories() }
    val groups = remember(categories.data) { CategoryTree(categories.data.orEmpty()).groups }
    val promos = rememberLoad { st.repo.promotions() }
    // Ô thông báo: bài gửi riêng cho khách (mọi loại) + banner chung
    val banners = rememberLoad { st.repo.posts().filter { it.personal || it.kind == "BANNER" } }
    val deals = rememberLoad { st.repo.deals() }
    val gifts = rememberLoad { st.repo.gifts() }
    var refreshing by remember { mutableStateOf(false) }

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            scope.launch {
                try { st.refreshAccount() } catch (e: Exception) { /* giữ dữ liệu cũ */ }
                newest.reload(); best.reload(); promos.reload(); banners.reload(); deals.reload()
                refreshing = false
            }
        }
    ) {
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Xin chào,", color = Muted, style = MaterialTheme.typography.bodyMedium)
                        Text(account?.displayName?.ifBlank { null } ?: "Quý khách", style = MaterialTheme.typography.titleLarge)
                    }
                    HoldCartButton(nav)
                }
            }
            item { MemberCard(account) { nav.openTab(if (account?.linked == true) "member" else "member") } }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    // Shop chưa có quà để đổi: không hiện ô Đổi quà (tránh màn hình trống), thay bằng Đơn hàng
                    if (gifts.data.orEmpty().isNotEmpty()) QuickTile(Icons.Outlined.CardGiftcard, "Đổi quà") { nav.navigate("gifts") }
                    else QuickTile(Icons.Outlined.ReceiptLong, "Đơn hàng") { nav.navigate("orders") }
                    QuickTile(Icons.Outlined.LocalOffer, "Ưu đãi") { nav.openTab("offers") }
                    QuickTile(Icons.Outlined.QrCode2, "Mã thẻ") { nav.openTab("member") }
                    QuickTile(Icons.Outlined.ChatBubbleOutline, "Hỏi shop") { nav.navigate("chat") }
                }
            }
            // Mini game Tiến lên (trang web /game): chơi với máy hoặc với khách hàng khác, có bảng xếp hạng
            item {
                Card(
                    onClick = { nav.navigate("game") },
                    shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = AccentSoft), modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("🃏", style = MaterialTheme.typography.headlineMedium)
                        Column(Modifier.weight(1f)) {
                            Text("Mini game Tiến lên", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Chơi với máy hoặc mời bạn bè • bảng xếp hạng tuần", style = MaterialTheme.typography.bodySmall, color = Muted)
                        }
                        Text("Chơi ›", color = Accent, fontWeight = FontWeight.Bold)
                    }
                }
            }
            // Danh mục: nhóm lớn dạng ô tròn có biểu tượng, chạm để mở thẻ Sản phẩm lọc sẵn nhóm đó
            if (groups.isNotEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Danh mục", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.weight(1f))
                        TextButton(onClick = { nav.openTab("catalog") }) { Text("Xem tất cả", color = Accent) }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(groups, key = { it.id }) { g ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(72.dp)
                                .clickable { st.catalogGroup = g.id; nav.openTab("catalog") }) {
                                Box(Modifier.size(58.dp).background(AccentSoft, CircleShape), contentAlignment = Alignment.Center) {
                                    Text(g.icon?.ifBlank { null } ?: g.name.orEmpty().take(1), style = MaterialTheme.typography.headlineSmall)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(g.name.orEmpty(), style = MaterialTheme.typography.labelSmall, maxLines = 2, textAlign = TextAlign.Center, color = Ink)
                            }
                        }
                    }
                }
            }
            // Ô thông báo tự chuyển: bài riêng (trước) + banner chung + khuyến mại tích điểm đang chạy
            val now = System.currentTimeMillis()
            val notices = buildList {
                banners.data.orEmpty().forEach { b ->
                    add(Notice(if (b.personal) "DÀNH RIÊNG CHO BẠN" else "ĐANG DIỄN RA", b.title.orEmpty(), b.body.orEmpty().take(120),
                        if (b.personal) "🎁" else "Mới", b.personal))
                }
                promos.data.orEmpty().filter { now in it.startAt..it.endAt }.forEach { pr ->
                    add(Notice("ĐANG DIỄN RA", pr.name.orEmpty(), promoText(pr),
                        if (pr.multiplier > 1) "x" + pr.multiplier.mult() else "+" + pr.bonusPoints, false))
                }
            }
            if (notices.isNotEmpty()) {
                item { NoticeCarousel(notices) { nav.openTab("offers") } }
            }
            // Hàng đang khuyến mại / giảm giá / thanh lý
            val dealList = deals.data.orEmpty()
            if (dealList.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Đang giảm giá", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { nav.openTab("offers") }) { Text("Xem tất cả") }
                    }
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(dealList.take(10), key = { "d" + it.id }) { d -> DealTile(d) { nav.navigate("product/${d.productId}") } }
                    }
                }
            }
            // Bán chạy (60 ngày gần nhất): ẩn nếu chưa có dữ liệu
            val bestList = best.data.orEmpty()
            if (bestList.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("🔥 Bán chạy", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { nav.openTab("catalog") }) { Text("Xem tất cả") }
                    }
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(bestList, key = { _, p -> "b" + p.id }) { i, p -> HomeProductTile(p, rank = i + 1) { nav.navigate("product/${p.id}") } }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("✨ Sản phẩm mới về", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { nav.openTab("catalog") }) { Text("Xem tất cả") }
                }
            }
            item {
                val list = newest.data
                when {
                    list == null && newest.error != null -> ErrorBox(newest.error!!, { newest.reload() })
                    list == null -> LoadingBox()
                    list.isEmpty() -> EmptyBox("Chưa có sản phẩm")
                    else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(list, key = { it.id }) { p -> HomeProductTile(p, rank = null) { nav.navigate("product/${p.id}") } }
                    }
                }
            }
        }
    }
}

/** Ô hàng ưu đãi (cuộn ngang) */
@Composable
fun DealTile(d: DealItem, onClick: () -> Unit) {
    Column(Modifier.width(150.dp).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            ProductArt(d.name, Modifier.size(150.dp), imageUrl = d.imageUrl)
            DealBadge(d.percentOff, dealKindLabel(d.kind), Modifier.align(Alignment.TopStart).padding(8.dp))
        }
        Text(d.productTitle, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!d.title.isNullOrBlank()) Text(d.title, color = Danger, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        d.remaining?.let { Text("Còn $it suất", color = Danger, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall) }
        PriceText(d.dealPrice, d.salePrice)
    }
}

/** Một nội dung trong ô thông báo trang chủ */
data class Notice(val label: String, val title: String, val body: String, val badge: String, val personal: Boolean)

/**
 * Ô thông báo trang chủ: tự chuyển lần lượt các thông báo (riêng + chung) mỗi 5 giây,
 * vuốt ngang để xem nhanh; đang chạm / vuốt thì tạm dừng. Chỉ 1 thông báo thì đứng yên.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun NoticeCarousel(items: List<Notice>, onClick: () -> Unit) {
    val pager = androidx.compose.foundation.pager.rememberPagerState { items.size }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(items.size, dragged) {
        if (items.size <= 1 || dragged) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(5_000)
            if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % items.size)
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.pager.HorizontalPager(state = pager, pageSpacing = 10.dp) { page ->
            val n = items[page]
            Row(
                Modifier.fillMaxWidth().height(104.dp)
                    .background(if (n.personal) AccentSoft.copy(alpha = 0.45f) else Color.White, RoundedCornerShape(18.dp))
                    .border(1.dp, if (n.personal) Accent.copy(alpha = 0.35f) else Line, RoundedCornerShape(18.dp))
                    .clickable(onClick = onClick).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(n.label, color = Accent, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                    Text(n.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(n.body, color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(12.dp))
                Box(Modifier.size(64.dp).background(if (n.personal) Color.White else AccentSoft, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    Text(n.badge, color = Accent, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        if (items.size > 1) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(items.size) { i ->
                    val on = i == pager.currentPage
                    Box(
                        Modifier.height(6.dp).width(if (on) 18.dp else 6.dp)
                            .background(if (on) Accent else Line, RoundedCornerShape(50))
                    )
                }
            }
        }
    }
}

/** Mô tả ngắn một khuyến mại điểm */
fun promoText(p: PromotionItem): String = buildList {
    if (p.multiplier > 1.0) add("Nhân x" + p.multiplier.mult() + " điểm")
    if (p.bonusPoints > 0) add("Thưởng +" + p.bonusPoints + " điểm")
    if (p.minOrder > 0) add("đơn từ " + p.minOrder.vnd())
    add("đến " + p.endAt.date())
}.joinToString(" · ")

/** Thẻ thành viên nền tối trên trang chủ */
@Composable
fun MemberCard(account: Account?, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Ink, RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("THẺ THÀNH VIÊN", color = OnDark, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            if (account?.linked == true) TierChip(account.tier?.name, account.tier?.multiplier)
        }
        Spacer(Modifier.height(12.dp))
        when {
            account == null -> Text("Đang tải...", color = OnDark)
            !account.linked -> {
                Text("Xác minh tài khoản tại shop", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text("Đưa mã xác minh cho nhân viên lần tới mua hàng để xem điểm và đổi quà", color = OnDark, style = MaterialTheme.typography.bodySmall)
            }
            else -> {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(account.points.num(), color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.headlineSmall.copy(fontSize = MaterialTheme.typography.headlineSmall.fontSize * 1.5f))
                    Spacer(Modifier.width(8.dp))
                    Text("điểm ≈ " + (account.points * account.pointValue).vnd(), color = OnDark, modifier = Modifier.padding(bottom = 6.dp))
                }
                val next = account.nextTier
                if (next != null && next.minSpend > 0) {
                    val progress = (account.spend.toFloat() / next.minSpend).coerceIn(0f, 1f)
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = { progress }, modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = Color(0xFFE8B4C8), trackColor = Color(0xFF4A3640), drawStopIndicator = {}
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Còn " + account.toNext.vnd() + " để lên hạng " + next.name, color = OnDark, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** Trang mini game (web BeautyStore) */
const val GAME_URL = "https://mploanphuong.netlify.app/game/"

@Composable
private fun QuickTile(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.width(76.dp).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(52.dp).background(AccentSoft, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Accent)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun OffersScreen(nav: NavHostController) {
    val st = appState()
    val promos = rememberLoad { st.repo.promotions() }
    val posts = rememberLoad { st.repo.posts().filter { it.kind != "BANNER" } }
    var dealKind by remember { mutableStateOf<String?>(null) }
    val deals = rememberLoad(dealKind) { st.repo.deals(dealKind) }
    val now = System.currentTimeMillis()
    Column(Modifier.fillMaxSize()) {
        AppHeader("Ưu đãi")
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { SectionTitle("Hàng khuyến mại, giảm giá, thanh lý") }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val kinds = listOf(null to "Tất cả", "SALE" to "Khuyến mại", "DISCOUNT" to "Giảm giá", "CLEARANCE" to "Thanh lý")
                    items(kinds, key = { it.first ?: "all" }) { (k, label) ->
                        FilterChip(selected = dealKind == k, onClick = { dealKind = k }, label = { Text(label) })
                    }
                }
            }
            val dl = deals.data
            when {
                dl == null && deals.error != null -> item { ErrorBox(deals.error!!, { deals.reload() }) }
                dl == null -> item { LoadingBox() }
                dl.isEmpty() -> item { EmptyBox("Hiện chưa có hàng ưu đãi") }
                else -> items(dl, key = { "deal" + it.id }) { d ->
                    Row(
                        Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp)).border(1.dp, Line, RoundedCornerShape(16.dp))
                            .clickable { nav.navigate("product/${d.productId}") }.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box {
                            ProductArt(d.name, Modifier.size(84.dp), 12.dp, d.imageUrl)
                            DealBadge(d.percentOff, modifier = Modifier.align(Alignment.TopStart).padding(4.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            StatusTag(dealKindLabel(d.kind), Danger, Color(0xFFFDE8EC))
                            Text(d.productTitle, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (!d.title.isNullOrBlank()) Text(d.title, color = Danger, style = MaterialTheme.typography.bodySmall)
                            d.remaining?.let { Text("Còn $it / ${d.quantityLimit ?: it} suất ưu đãi", color = Danger, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall) }
                            Text(
                                (if (d.inStock) "Còn hàng" else "Tạm hết") + " · đến " + d.endAt.date() +
                                    (if (d.kind == "CLEARANCE") d.nearestExpiry?.let { " · HSD " + it.date() } ?: "" else ""),
                                color = Muted, style = MaterialTheme.typography.labelSmall
                            )
                        }
                        PriceText(d.dealPrice, d.salePrice)
                    }
                }
            }
            item { SectionTitle("Tích điểm đang ưu đãi", Modifier.padding(top = 6.dp)) }
            val list = promos.data
            when {
                list == null && promos.error != null -> item { ErrorBox(promos.error!!, { promos.reload() }) }
                list == null -> item { LoadingBox() }
                list.isEmpty() -> item { EmptyBox("Hiện chưa có chương trình tích điểm ưu đãi") }
                else -> items(list, key = { "p" + it.id }) { p ->
                    val runningNow = now in p.startAt..p.endAt
                    LineCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(52.dp).background(AccentSoft, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                                Text(if (p.multiplier > 1) "x" + p.multiplier.mult() else "+" + p.bonusPoints,
                                    color = Accent, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleMedium)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(p.name.orEmpty(), style = MaterialTheme.typography.titleSmall)
                                Text(promoText(p), color = Muted, style = MaterialTheme.typography.bodySmall)
                                if (runningNow) StatusTag("Đang diễn ra · đến " + p.endAt.date(), Success, SuccessBg)
                                else StatusTag("Sắp diễn ra · từ " + p.startAt.date(), Warning, WarningBg)
                            }
                        }
                        if (!p.note.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(p.note, color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item { SectionTitle("Tin từ shop", Modifier.padding(top = 6.dp)) }
            val pl = posts.data
            when {
                pl == null && posts.error != null -> item { ErrorBox(posts.error!!, { posts.reload() }) }
                pl == null -> item { LoadingBox() }
                pl.isEmpty() -> item { EmptyBox("Chưa có tin mới") }
                else -> items(pl, key = { "n" + it.id }) { post ->
                    var expanded by remember { mutableStateOf(false) }
                    LineCard(Modifier.clickable { expanded = !expanded }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(post.createdAt.date(), color = Muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                            if (post.personal) StatusTag("Dành riêng cho bạn", Accent, AccentSoft)
                        }
                        Text(post.title.orEmpty(), style = MaterialTheme.typography.titleSmall)
                        if (!post.body.isNullOrBlank()) {
                            Text(post.body, color = Muted, style = MaterialTheme.typography.bodyMedium,
                                maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
                            Text(if (expanded) "Thu gọn" else "Xem chi tiết", color = Accent, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

/** Ô sản phẩm ngang ở trang chủ; [rank]: thứ hạng bán chạy (#1, #2...) */
@Composable
private fun HomeProductTile(p: CatalogItem, rank: Int?, onClick: () -> Unit) {
    Column(Modifier.width(150.dp).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box {
            ProductArt(p.name, Modifier.size(150.dp), imageUrl = p.imageUrl)
            DealBadge(p.percentOff, modifier = Modifier.align(Alignment.TopStart).padding(8.dp))
            if (rank != null) {
                Text("#$rank", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                        .background(if (rank <= 3) Accent else Ink.copy(alpha = 0.75f), RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 2.dp))
            }
        }
        Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        PriceText(p.price, if (p.onDeal) p.salePrice else null)
    }
}
