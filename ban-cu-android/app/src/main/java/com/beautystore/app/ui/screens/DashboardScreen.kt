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
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import com.beautystore.app.i18n.tr

@Composable
fun DashboardScreen(nav: NavController) {
    val c = LocalContainer.current
    val user = LocalUser.current
    val isAdmin = user.role == Role.ADMIN
    val today = remember { RangePreset.TODAY.range() }
    val month = remember { RangePreset.THIS_MONTH.range() }
    val todayStats by remember { c.repo.orderDao.summary(today.first, today.second) }
        .collectAsState(initial = SummaryStats(0, 0L, 0L))
    val monthStats by remember { c.repo.orderDao.summary(month.first, month.second) }
        .collectAsState(initial = SummaryStats(0, 0L, 0L))
    val lowStock by remember { c.repo.productDao.observeLowStock(5) }.collectAsState(initial = emptyList())
    val lowStockCount by remember { c.repo.productDao.observeLowStockCount() }.collectAsState(initial = 0)
    val recent by remember { c.repo.orderDao.observeRecent(5) }.collectAsState(initial = emptyList())
    val openReservations by remember { c.repo.reservationDao.observeOpenCount() }.collectAsState(initial = 0)
    val soldOutDeals by remember { c.repo.dealDao.observeSoldOut() }.collectAsState(initial = emptyList())
    val inventoryValue by remember { c.repo.productDao.observeInventoryValue() }.collectAsState(initial = 0L)
    val topProfit by remember { c.repo.orderDao.topProductProfit(month.first, month.second, 5) }.collectAsState(initial = emptyList())
    val warnDays = c.settings.expiryWarningDays
    val todayStart = remember { Expiry.today() }
    val expiring by remember(warnDays) { c.repo.batchDao.observeExpiringUntil(todayStart + warnDays * DateUtils.DAY) }
        .collectAsState(initial = emptyList())

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (c.isDemo) {
                item {
                    Card(
                        onClick = { nav.navigate("performance") },
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = ColorWarning.copy(alpha = 0.15f))
                    ) {
                        Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Science, null, tint = ColorWarning)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tr("Đang dùng DỮ LIỆU DEMO"), fontWeight = FontWeight.Bold)
                                Text(tr("Dữ liệu thật của cửa hàng không bị ảnh hưởng. Bấm để đo tốc độ hoặc thoát demo."), style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.Default.ChevronRight, null)
                        }
                    }
                }
            }
            // Đồng bộ với máy chủ đang lỗi: báo ngay (tự đồng bộ chạy ngầm nên lỗi dễ bị bỏ qua)
            c.cloud?.lastError?.let { err ->
                item {
                    AlertCard(
                        Icons.Default.SyncProblem, ColorDanger,
                        tr("Không đồng bộ được với máy chủ"),
                        err + " • " + tr("Bấm để xem / đồng bộ lại")
                    ) { nav.navigate("cloud") }
                }
            }
            if (c.isCloud && openReservations > 0) {
                item {
                    AlertCard(
                        Icons.Default.ShoppingBag, MaterialTheme.colorScheme.primary,
                        tr("%s đơn giữ hàng cần xử lý", openReservations),
                        tr("Khách giữ hàng / đặt hàng từ app. Bấm để nhận đơn hoặc xác nhận thanh toán.")
                    ) { nav.navigate("reservations") }
                }
            }
            if (isAdmin && soldOutDeals.isNotEmpty()) {
                item {
                    AlertCard(
                        Icons.Default.NotificationImportant, ColorDanger,
                        tr("%s ưu đãi đã bán hết suất", soldOutDeals.size),
                        soldOutDeals.take(3).joinToString(", ") { it.productName } + " • " + tr("Tiếp tục hay dừng chương trình?")
                    ) { nav.navigate("deals") }
                }
            }
            item {
                HeroCard(
                    userName = user.fullName,
                    subtitle = tr("Hôm nay %s • %s", System.currentTimeMillis().date(), Role.label(user.role)),
                    todayRevenue = todayStats.revenue,
                    todayOrders = todayStats.orderCount,
                    monthRevenue = monthStats.revenue,
                    monthProfit = if (isAdmin) monthStats.revenue - monthStats.cost else null
                )
            }

            item {
                ExpiryWarningCard(
                    expiring = expiring,
                    today = todayStart,
                    warnDays = warnDays,
                    showValue = isAdmin,
                    onOpenAll = { nav.navigate("expiry") },
                    onOpenProduct = { nav.navigate("product_detail/$it") }
                )
            }

            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickTile(tr("Bán hàng"), Icons.Default.PointOfSale, Modifier.weight(1f)) { nav.navigateTab("pos") }
                    QuickTile(tr("Nhập hàng"), Icons.Default.LocalShipping, Modifier.weight(1f)) { nav.navigate("receipt_new") }
                    QuickTile(tr("Hạn sử dụng"), Icons.Default.EventBusy, Modifier.weight(1f)) { nav.navigate("expiry") }
                    QuickTile(tr("Khách hàng"), Icons.Default.People, Modifier.weight(1f)) { nav.navigate("customers") }
                }
            }

            if (isAdmin) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatCard(tr("Giá trị tồn kho"), inventoryValue.vnd(), Icons.Default.Inventory, ColorCyan, Modifier.weight(1f))
                        StatCard(tr("Đơn tháng này"), "${monthStats.orderCount}", Icons.Default.Receipt, ColorPurple, Modifier.weight(1f))
                    }
                }
                if (topProfit.isNotEmpty()) {
                    item {
                        SectionCard(tr("Lãi cao nhất tháng này")) {
                            topProfit.take(5).forEachIndexed { i, pp ->
                                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                                Row(
                                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                        .clickable { nav.navigate("product_detail/${pp.productId}") }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ProductThumb(
                                        imagePath = pp.imagePath,
                                        label = pp.brand.ifBlank { pp.productName },
                                        modifier = Modifier.size(42.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(pp.productName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            tr("Đã bán %s • Tỷ suất %s%%", pp.qty, "%.1f".format(marginPercent(pp.profit, pp.netRevenue))),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(pp.profit.vnd(), fontWeight = FontWeight.Bold, color = ColorSuccess)
                                }
                            }
                            TextButton(onClick = { nav.navigate("reports") }) { Text(tr("Xem báo cáo lợi nhuận")) }
                        }
                    }
                }
            }

            item {
                SectionCard(tr("Sắp hết hàng (%s)", lowStockCount)) {
                    if (lowStock.isEmpty()) {
                        Text(tr("Tồn kho đang ổn định"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    lowStock.forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                                .clickable { nav.navigate("product_detail/${p.id}") }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ProductThumb(p.imagePath, p.brand.ifBlank { p.name }, Modifier.size(38.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(p.displayName, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.width(8.dp))
                            Tag(if (p.stock == 0) tr("Hết hàng") else tr("Còn %s", p.stock), if (p.stock == 0) ColorDanger else ColorWarning)
                        }
                    }
                    if (lowStockCount > 5) {
                        TextButton(onClick = { nav.navigateTab("products") }) { Text(tr("Xem tất cả")) }
                    }
                }
            }

            item {
                SectionCard(tr("Đơn hàng gần đây")) {
                    if (recent.isEmpty()) Text(tr("Chưa có đơn hàng"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    recent.forEach { o -> OrderRow(o) { nav.navigate("order/${o.id}") } }
                }
            }
        }
    }
}

/** Thẻ gradient đầu trang: lời chào + doanh thu */
@Composable
private fun HeroCard(
    userName: String,
    subtitle: String,
    todayRevenue: Long,
    todayOrders: Int,
    monthRevenue: Long,
    monthProfit: Long?
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.linearGradient(LocalBrandGradient.current))
    ) {
        // Họa tiết vòng tròn trang trí
        Canvas(Modifier.matchParentSize()) {
            drawCircle(Color.White.copy(alpha = 0.10f), radius = size.height * 0.75f, center = Offset(size.width * 0.95f, size.height * 0.05f))
            drawCircle(Color.White.copy(alpha = 0.08f), radius = size.height * 0.45f, center = Offset(size.width * 0.78f, size.height * 1.05f))
        }
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Xin chào, %s", userName), color = Color.White, style = MaterialTheme.typography.titleLarge)
                    Text(subtitle, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall)
                }
                Box(
                    Modifier.size(44.dp).background(Color.White.copy(alpha = 0.22f), CircleShape),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Spa, null, tint = Color.White) }
            }
            Spacer(Modifier.height(18.dp))
            Text(tr("Doanh thu hôm nay"), color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelLarge)
            Text(todayRevenue.vnd(), color = Color.White, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.16f), MaterialTheme.shapes.medium).padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                HeroMetric(tr("Đơn hôm nay"), "$todayOrders")
                HeroMetric(tr("Doanh thu tháng"), monthRevenue.vnd())
                if (monthProfit != null) HeroMetric(tr("Lãi gộp tháng"), monthProfit.vnd())
            }
        }
    }
}

@Composable
private fun HeroMetric(label: String, value: String) {
    Column {
        Text(label, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun QuickTile(label: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(44.dp).background(Brush.linearGradient(LocalBrandGradient.current), CircleShape),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp)) }
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

/** Khung cảnh báo hạn sử dụng ở trang đầu */
@Composable
private fun ExpiryWarningCard(
    expiring: List<ExpiringBatch>,
    today: Long,
    warnDays: Int,
    showValue: Boolean,
    onOpenAll: () -> Unit,
    onOpenProduct: (Long) -> Unit
) {
    val expired = expiring.filter { Expiry.daysLeft(it.expiryDate, today) < 0 }
    val soon = expiring.filter { Expiry.daysLeft(it.expiryDate, today) >= 0 }
    if (expiring.isEmpty()) {
        Card(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = ColorSuccess.copy(alpha = 0.10f))
        ) {
            Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Verified, null, tint = ColorSuccess)
                Spacer(Modifier.width(10.dp))
                Text(tr("Không có sản phẩm nào hết hạn hoặc còn hạn dưới %s ngày", warnDays), style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }
    val accent = if (expired.isNotEmpty()) ColorDanger else ColorWarning
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.45f))
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).background(accent.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Warning, null, tint = accent, modifier = Modifier.size(20.dp)) }
                Spacer(Modifier.width(10.dp))
                Text(
                    tr("Cảnh báo hạn sử dụng"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onOpenAll) { Text(tr("Xem tất cả")) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (expired.isNotEmpty()) Tag(tr("%s lô đã hết hạn", expired.size), ColorDanger)
                if (soon.isNotEmpty()) Tag(tr("%s lô còn dưới %s ngày", soon.size, warnDays), ColorWarning)
            }
            if (showValue) {
                Spacer(Modifier.height(6.dp))
                Text(
                    tr("Giá trị hàng bị ảnh hưởng (giá vốn): %s", expiring.sumOf { it.costPrice * it.quantity }.vnd()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(4.dp))
            expiring.take(5).forEach { b ->
                ExpiryBatchRow(b, today, warnDays, onClick = { onOpenProduct(b.productId) })
            }
            if (expiring.size > 5) {
                Text(
                    tr("và %s lô khác...", expiring.size - 5),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onOpenAll).padding(vertical = 4.dp)
                )
            }
        }
    }
}

/** Thẻ cảnh báo cần xử lý (đơn giữ hàng, ưu đãi hết suất...) */
@Composable
private fun AlertCard(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, title: String, subtitle: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.12f))
    ) {
        Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Default.ChevronRight, null)
        }
    }
}
