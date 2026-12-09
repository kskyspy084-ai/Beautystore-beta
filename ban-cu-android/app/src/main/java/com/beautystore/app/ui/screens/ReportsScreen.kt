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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.beautystore.app.i18n.tr

@Composable
fun ReportsScreen(nav: NavController) {
    var preset by rememberSaveable { mutableStateOf(RangePreset.THIS_MONTH) }
    var tab by rememberSaveable { mutableStateOf(0) }
    val range = remember(preset) { preset.range() }

    AppScaffold(
        title = tr("Báo cáo kinh doanh"),
        onBack = { nav.popBackStack() },
        actions = {
            TextButton(onClick = { nav.navigate("tax_book") }) {
                Icon(Icons.Default.Description, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(tr("Sổ thuế"))
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            RangeChips(
                preset,
                listOf(RangePreset.TODAY, RangePreset.LAST7, RangePreset.THIS_MONTH, RangePreset.LAST_MONTH, RangePreset.THIS_YEAR)
            ) { preset = it }
            Spacer(Modifier.height(8.dp))
            TabRow(
                selectedTabIndex = tab,
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.primary
            ) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(tr("Tổng quan")) })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(tr("Theo sản phẩm")) })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text(tr("Theo NCC")) })
            }
            when (tab) {
                0 -> OverviewTab(range)
                1 -> ProductProfitTab(range) { nav.navigate("product_detail/$it") }
                else -> SupplierProfitTab(range) { nav.navigate("supplier/$it") }
            }
        }
    }
}

// ============================ TỔNG QUAN ============================

@Composable
private fun OverviewTab(range: Pair<Long, Long>) {
    val c = LocalContainer.current
    val dao = c.repo.orderDao
    val summary by remember(range) { dao.summary(range.first, range.second) }.collectAsState(initial = SummaryStats(0, 0L, 0L))
    val daily by remember(range) { dao.dailyRevenue(range.first, range.second) }.collectAsState(initial = emptyList())
    val payments by remember(range) { dao.paymentStats(range.first, range.second) }.collectAsState(initial = emptyList())
    val profit = summary.revenue - summary.cost
    val avg = if (summary.orderCount > 0) summary.revenue / summary.orderCount else 0L

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard(tr("Doanh thu thuần"), summary.revenue.vnd(), Icons.Default.AttachMoney, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                    StatCard(tr("Lãi gộp"), profit.vnd(), Icons.Default.TrendingUp, ColorSuccess, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard(tr("Giá vốn hàng bán"), summary.cost.vnd(), Icons.Default.Inventory, ColorWarning, Modifier.weight(1f))
                    StatCard(tr("Số đơn"), "${summary.orderCount}", Icons.Default.Receipt, ColorPurple, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard(tr("Giá trị TB / đơn"), avg.vnd(), Icons.Default.ShoppingBag, ColorCyan, Modifier.weight(1f))
                    StatCard(tr("Tỷ suất lãi gộp"), "%.1f%%".format(marginPercent(profit, summary.revenue)), Icons.Default.BarChart, ColorSuccess, Modifier.weight(1f))
                }
            }
        }
        item {
            SectionCard(tr("Doanh thu theo ngày")) {
                if (daily.isEmpty()) Text(tr("Chưa có dữ liệu trong khoảng thời gian này"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else RevenueBarChart(daily)
            }
        }
        item {
            SectionCard(tr("Theo phương thức thanh toán")) {
                if (payments.isEmpty()) Text(tr("Chưa có dữ liệu"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                payments.forEach { ps ->
                    val pct = if (summary.revenue > 0) ps.amount.toFloat() / summary.revenue else 0f
                    Column(Modifier.padding(vertical = 4.dp)) {
                        InfoRow(tr("%s (%s đơn)", tr(ps.method), ps.cnt), ps.amount.vnd(), bold = true)
                        LinearProgressIndicator(
                            progress = { pct },
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// ============================ THEO SẢN PHẨM ============================

@Composable
private fun ProductProfitTab(range: Pair<Long, Long>, onOpen: (Long) -> Unit) {
    val c = LocalContainer.current
    val list by remember(range) { c.repo.orderDao.productProfit(range.first, range.second) }.collectAsState(initial = emptyList())
    // 0: lãi cao, 1: doanh thu, 2: số lượng, 3: tỷ suất thấp nhất
    var sort by rememberSaveable { mutableStateOf(0) }
    val sorted = remember(list, sort) {
        when (sort) {
            1 -> list.sortedByDescending { it.netRevenue }
            2 -> list.sortedByDescending { it.qty }
            3 -> list.sortedBy { marginPercent(it.profit, it.netRevenue) }
            else -> list.sortedByDescending { it.profit }
        }
    }
    val totalNet = list.sumOf { it.netRevenue }
    val totalProfit = list.sumOf { it.profit }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            SectionCard {
                InfoRow(tr("Số sản phẩm đã bán"), "${list.size}")
                InfoRow(tr("Doanh thu thuần"), totalNet.vnd())
                InfoRow(tr("Giá vốn"), list.sumOf { it.cost }.vnd())
                InfoRow(
                    tr("Lãi gộp"),
                    tr("%s (%s%%)", totalProfit.vnd(), "%.1f".format(marginPercent(totalProfit, totalNet))),
                    ColorSuccess,
                    bold = true
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    tr("Lãi = tiền bán - giảm giá phân bổ - giá vốn thực tế của từng lô đã xuất."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(tr("Lãi cao nhất"), tr("Doanh thu"), tr("Số lượng"), tr("Tỷ suất thấp nhất")).forEachIndexed { i, label ->
                    FilterChip(selected = sort == i, onClick = { sort = i }, label = { Text(label) })
                }
            }
        }
        if (sorted.isEmpty()) item { EmptyState(tr("Chưa có dữ liệu trong khoảng thời gian này")) }
        items(sorted, key = { it.productId }) { pp ->
            val margin = marginPercent(pp.profit, pp.netRevenue)
            Card(
                onClick = { onOpen(pp.productId) },
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ProductThumb(pp.imagePath, pp.brand.ifBlank { pp.productName }, Modifier.size(46.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(pp.productName, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(tr("Đã bán %s", pp.qty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(pp.profit.vnd(), fontWeight = FontWeight.Bold, color = if (pp.profit >= 0) ColorSuccess else ColorDanger)
                            Tag("%.1f%%".format(margin), marginColor(margin))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        SmallFigure(tr("Doanh thu"), pp.revenue.vnd())
                        SmallFigure(tr("Giảm giá"), if (pp.discount > 0) "-" + pp.discount.vnd() else "0")
                        SmallFigure(tr("Giá vốn"), pp.cost.vnd())
                    }
                }
            }
        }
    }
}

// ============================ THEO NHÀ CUNG CẤP ============================

@Composable
private fun SupplierProfitTab(range: Pair<Long, Long>, onOpen: (Long) -> Unit) {
    val c = LocalContainer.current
    val list by remember(range) { c.repo.orderDao.supplierProfit(range.first, range.second) }.collectAsState(initial = emptyList())
    val totalNet = list.sumOf { it.netRevenue }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                tr("Hàng đã bán được tính theo nhà cung cấp của lô hàng xuất ra, nên biết chính xác nguồn hàng nào mang lại lợi nhuận."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (list.isEmpty()) item { EmptyState(tr("Chưa có dữ liệu trong khoảng thời gian này")) }
        items(list, key = { it.supplierName }) { sp ->
            val margin = marginPercent(sp.profit, sp.netRevenue)
            val share = if (totalNet > 0) sp.netRevenue.toFloat() / totalNet else 0f
            val sid = sp.supplierId
            Card(
                onClick = { if (sid != null) onOpen(sid) },
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(42.dp).background(Brush.linearGradient(LocalBrandGradient.current), CircleShape),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Default.Store, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(sp.supplierName.ifBlank { tr("Tồn đầu kỳ / không rõ nguồn") }, fontWeight = FontWeight.SemiBold)
                            Text(
                                tr("%s sản phẩm • đã bán %s", sp.productCount, sp.qty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(sp.profit.vnd(), fontWeight = FontWeight.Bold, color = if (sp.profit >= 0) ColorSuccess else ColorDanger)
                            Tag("%.1f%%".format(margin), marginColor(margin))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        SmallFigure(tr("Doanh thu thuần"), sp.netRevenue.vnd())
                        SmallFigure(tr("Giá vốn"), sp.cost.vnd())
                        SmallFigure(tr("Tỷ trọng"), "%.0f%%".format(share * 100))
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { share },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }
        }
    }
}

// ============================ THÀNH PHẦN DÙNG CHUNG ============================

fun marginColor(margin: Double): Color = when {
    margin < 0 -> ColorDanger
    margin < 15 -> ColorWarning
    else -> ColorSuccess
}

@Composable
fun SmallFigure(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RevenueBarChart(data: List<DailyRevenue>) {
    val gradient = LocalBrandGradient.current
    val maxRevenue = data.maxOf { it.revenue }
    val maxV = maxRevenue.coerceAtLeast(1L).toFloat()
    fun label(d: DailyRevenue) = if (d.day.length >= 10) d.day.substring(8, 10) + "/" + d.day.substring(5, 7) else d.day

    Column {
        Text(tr("Cao nhất: %s", maxRevenue.vnd()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxWidth().height(180.dp)) {
            val slot = size.width / data.size
            val barW = slot * 0.65f
            data.forEachIndexed { i, d ->
                val h = size.height * (d.revenue / maxV)
                val x = i * slot + (slot - barW) / 2f
                drawRoundRect(
                    brush = Brush.verticalGradient(gradient, startY = size.height - h, endY = size.height),
                    topLeft = Offset(x, size.height - h),
                    size = Size(barW, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 3f, barW / 3f)
                )
                val ph = size.height * (d.profit.coerceAtLeast(0L) / maxV)
                drawRoundRect(
                    color = ColorSuccess,
                    topLeft = Offset(x + barW * 0.3f, size.height - ph),
                    size = Size(barW * 0.4f, ph),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 5f, barW / 5f)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label(data.first()), style = MaterialTheme.typography.labelSmall)
            if (data.size > 2) Text(label(data[data.size / 2]), style = MaterialTheme.typography.labelSmall)
            if (data.size > 1) Text(label(data.last()), style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).background(Brush.verticalGradient(gradient), CircleShape))
            Text(" " + tr("Doanh thu") + "   ", style = MaterialTheme.typography.labelSmall)
            Box(Modifier.size(10.dp).background(ColorSuccess, CircleShape))
            Text(" " + tr("Lãi gộp"), style = MaterialTheme.typography.labelSmall)
        }
    }
}
