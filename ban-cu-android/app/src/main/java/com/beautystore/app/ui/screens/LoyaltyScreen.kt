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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ===================== TIỆN ÍCH HIỂN THỊ =====================

/** Màu nhãn hạng từ chuỗi #RRGGBB */
fun tierColor(hex: String): Color = try {
    Color(android.graphics.Color.parseColor(hex))
} catch (e: Exception) {
    Color(0xFF6B7280)
}

/** 1.5 -> "1.5", 2.0 -> "2" */
fun multText(m: Double): String = java.math.BigDecimal.valueOf(m).stripTrailingZeros().toPlainString()

private fun parseDecimal(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()

private val TIER_COLORS = listOf("#6B7280", "#94A3B8", "#D4A017", "#2B7BE4", "#9333EA", "#E11D48", "#16A34A", "#0F766E")
private const val DAY_MS = 86_400_000L

/** Nhãn hạng thành viên (nền màu của hạng) */
@Composable
fun TierBadge(tier: LoyaltyTier?) {
    if (tier == null) return
    Text(
        tier.name,
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        modifier = Modifier
            .background(tierColor(tier.color), RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 3.dp)
    )
}

/** Một dòng nhật ký điểm */
@Composable
fun PointTxRow(tx: PointTransaction, showCustomer: Boolean, onClick: (() -> Unit)? = null) {
    val positive = tx.points >= 0
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(36.dp).background((if (positive) ColorSuccess else ColorDanger).copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                when (tx.type) {
                    PointTxType.REDEEM_GIFT, PointTxType.GIFT_REFUND -> Icons.Default.CardGiftcard
                    PointTxType.ADJUST, PointTxType.OPENING -> Icons.Default.Tune
                    PointTxType.REVERSE -> Icons.Default.Undo
                    else -> Icons.Default.Star
                },
                null,
                tint = if (positive) ColorSuccess else ColorDanger,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (showCustomer) tx.customerName else tr(PointTxType.label(tx.type)),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                (if (showCustomer) tr(PointTxType.label(tx.type)) + " • " else "") + tx.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                tx.createdAt.dateTime() + if (tx.userName.isNotBlank()) " • ${tx.userName}" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                (if (positive) "+" else "") + tx.points,
                color = if (positive) ColorSuccess else ColorDanger,
                fontWeight = FontWeight.Bold
            )
            Text(tr("Còn %s", tx.balanceAfter), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ===================== MÀN HÌNH CHÍNH =====================

private val LOYALTY_TABS = listOf("Tổng quan", "Cấu hình", "Hạng", "Khuyến mại", "Quà tặng", "Lịch sử điểm")

@Composable
fun LoyaltyScreen(nav: NavController) {
    val c = LocalContainer.current
    var tab by rememberSaveable { mutableStateOf(0) }
    var openNewPromotion by remember { mutableStateOf(false) }
    val enabled = c.settings.loyaltyConfig.enabled

    AppScaffold(
        title = tr("Tích điểm & khuyến mại"),
        onBack = { nav.popBackStack() },
        actions = {
            Tag(if (enabled) tr("Đang bật") else tr("Đang tắt"), if (enabled) ColorSuccess else ColorDanger)
            Spacer(Modifier.width(12.dp))
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 12.dp) {
                LOYALTY_TABS.forEachIndexed { i, t ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(tr(t)) })
                }
            }
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> LoyaltyOverviewTab(nav) { tab = 3; openNewPromotion = true }
                    1 -> LoyaltyConfigTab()
                    2 -> LoyaltyTiersTab()
                    3 -> LoyaltyPromotionsTab(openNew = openNewPromotion) { openNewPromotion = false }
                    4 -> LoyaltyGiftsTab()
                    else -> LoyaltyHistoryTab(nav)
                }
            }
        }
    }
}

// ===================== TỔNG QUAN =====================

private data class TierStat(val tier: LoyaltyTier, val count: Int, val spend: Long)
private data class NearTier(val customer: CustomerSpend, val next: LoyaltyTier, val toNext: Long)
private class LoyaltyOverview(
    val circulating: Long,
    val earned30: Long,
    val used30: Long,
    val runningPromotions: Int,
    val tierStats: List<TierStat>,
    val nearNext: List<NearTier>,
    val withPoints: List<CustomerSpend>
)

private suspend fun loadOverview(repo: StoreRepository, tiers: List<LoyaltyTier>): LoyaltyOverview = withContext(Dispatchers.IO) {
    val dao = repo.loyaltyDao
    val now = System.currentTimeMillis()
    val since30 = now - 30 * DAY_MS
    val spends = dao.customerSpends(repo.tierSince(now))
    val groups = LinkedHashMap<Long, MutableList<CustomerSpend>>()
    tiers.forEach { groups[it.id] = ArrayList() }
    val near = ArrayList<NearTier>()
    for (cs in spends) {
        val st = LoyaltyRules.standing(cs.spend, tiers)
        st.tier?.let { groups[it.id]?.add(cs) }
        val next = st.next
        // Còn cách hạng tiếp theo không quá 30% mức chi tiêu của hạng đó
        if (next != null && cs.spend > 0 && st.toNext <= next.minSpend * 3 / 10) near += NearTier(cs, next, st.toNext)
    }
    LoyaltyOverview(
        circulating = dao.circulatingPoints(),
        earned30 = dao.earnedSince(since30),
        used30 = dao.usedSince(since30),
        runningPromotions = dao.countRunning(now),
        tierStats = tiers.map { t -> val list = groups[t.id].orEmpty(); TierStat(t, list.size, list.sumOf { it.spend }) },
        nearNext = near.sortedBy { it.toNext },
        withPoints = spends.filter { it.points > 0 }.sortedByDescending { it.points }
    )
}

@Composable
private fun LoyaltyOverviewTab(nav: NavController, onCreatePromotion: () -> Unit) {
    val c = LocalContainer.current
    val cfg = c.settings.loyaltyConfig
    val tiers by remember { c.repo.loyaltyDao.observeTiers() }.collectAsState(initial = emptyList())
    var data by remember { mutableStateOf<LoyaltyOverview?>(null) }
    var listing by remember { mutableStateOf<Int?>(null) }   // 1 = sắp lên hạng, 2 = còn điểm

    LaunchedEffect(tiers, cfg) {
        if (tiers.isNotEmpty()) data = loadOverview(c.repo, tiers)
    }
    val d = data
    if (d == null) { LoadingBox(); return }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard(tr("Điểm đang lưu hành"), "%,d".format(d.circulating).replace(',', '.'), Icons.Default.Stars, MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                StatCard(tr("Đã tích (30 ngày)"), "+" + "%,d".format(d.earned30).replace(',', '.'), Icons.Default.TrendingUp, ColorSuccess, Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatCard(tr("Đã dùng (30 ngày)"), "%,d".format(d.used30).replace(',', '.'), Icons.Default.Redeem, ColorDanger, Modifier.weight(1f))
                StatCard(tr("Khuyến mại đang chạy"), "${d.runningPromotions}", Icons.Default.Campaign, ColorPurple, Modifier.weight(1f))
            }
        }
        item {
            Text(
                tr("Điểm lưu hành ≈ %s • Đã dùng ≈ %s", (d.circulating * cfg.pointValue).vnd(), (d.used30 * cfg.pointValue).vnd()),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            SectionCard(tr("Phân bố hạng thành viên")) {
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    Text(tr("Hạng"), Modifier.weight(2.2f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(tr("Số khách"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
                    Text(tr("Tổng chi tiêu"), Modifier.weight(1.6f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
                    Text(tr("TB / khách"), Modifier.weight(1.4f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
                }
                HorizontalDivider()
                d.tierStats.forEach { s ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(2.2f)) {
                            TierBadge(s.tier)
                            Text(
                                tr("từ %s • x%s", s.tier.minSpend.vnd(), multText(s.tier.multiplier)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("${s.count}", Modifier.weight(1f), textAlign = TextAlign.End)
                        Text("%,d".format(s.spend).replace(',', '.'), Modifier.weight(1.6f), textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
                        Text(
                            if (s.count > 0) "%,d".format(s.spend / s.count).replace(',', '.') else "-",
                            Modifier.weight(1.4f), textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                Text(
                    if (cfg.tierMonths > 0) tr("Hạng tính theo chi tiêu %s tháng gần nhất", cfg.tierMonths) else tr("Hạng tính theo tổng chi tiêu từ trước tới nay"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
        item {
            SectionCard(tr("Gợi ý khuyến mại từ dữ liệu của bạn")) {
                SuggestionRow(
                    tr("%s khách chỉ còn cách hạng tiếp theo không quá 30%% mức chi tiêu", d.nearNext.size),
                    tr("Nên có khuyến mại \"nhân điểm\" hoặc quà khi lên hạng để kích thích mua thêm."),
                    enabled = d.nearNext.isNotEmpty()
                ) { listing = 1 }
                SuggestionRow(
                    tr("%s khách đang có điểm chưa dùng (tổng %s điểm)", d.withPoints.size, d.withPoints.sumOf { it.points.toLong() }),
                    tr("Nhắc khách đổi điểm hoặc tạo đợt \"nhân điểm\" để khách quay lại tiêu điểm."),
                    enabled = d.withPoints.isNotEmpty()
                ) { listing = 2 }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onCreatePromotion, modifier = Modifier.align(Alignment.End)) {
                    Text(tr("Tạo khuyến mại"))
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.ArrowForward, null, Modifier.size(18.dp))
                }
            }
        }
    }

    listing?.let { which ->
        AlertDialog(
            onDismissRequest = { listing = null },
            title = { Text(if (which == 1) tr("Khách sắp lên hạng") else tr("Khách còn điểm chưa dùng")) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    if (which == 1) {
                        items(d.nearNext.take(300), key = { it.customer.customerId }) { n ->
                            CustomerLine(n.customer, tr("Còn %s để lên %s", n.toNext.vnd(), n.next.name)) {
                                listing = null; nav.navigate("customer/${n.customer.customerId}")
                            }
                        }
                    } else {
                        items(d.withPoints.take(300), key = { it.customerId }) { cs ->
                            CustomerLine(cs, tr("%s điểm ≈ %s", cs.points, (cs.points * cfg.pointValue).vnd())) {
                                listing = null; nav.navigate("customer/${cs.customerId}")
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { listing = null }) { Text(tr("Đóng")) } }
        )
    }
}

@Composable
private fun SuggestionRow(title: String, subtitle: String, enabled: Boolean, onView: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = onView, enabled = enabled) { Text(tr("Xem")) }
    }
}

@Composable
private fun CustomerLine(cs: CustomerSpend, detail: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(cs.name, 34.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(cs.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${cs.phone} • $detail", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ===================== CẤU HÌNH =====================

@Composable
private fun LoyaltyConfigTab() {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val cfg = c.settings.loyaltyConfig
    var enabled by remember { mutableStateOf(cfg.enabled) }
    var earnStep by remember { mutableStateOf(cfg.earnStep) }
    var pointValue by remember { mutableStateOf(cfg.pointValue) }
    var minRedeem by remember { mutableStateOf(cfg.minRedeemPoints) }
    var maxPercent by remember { mutableStateOf(cfg.maxRedeemPercent) }
    var tierMonths by remember { mutableStateOf(cfg.tierMonths) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            SectionCard(tr("Tích điểm")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Bật tích điểm"), fontWeight = FontWeight.SemiBold)
                        Text(tr("Tắt: không cộng điểm, không cho dùng điểm khi thanh toán, không đổi quà."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                Spacer(Modifier.height(8.dp))
                MoneyField(earnStep, { earnStep = it }, tr("Chi tiêu bao nhiêu được 1 điểm"))
                Text(tr("Tính trên tiền khách trả (sau giảm giá, sau trừ điểm), rồi nhân hệ số hạng và khuyến mại."), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            SectionCard(tr("Dùng điểm khi thanh toán")) {
                MoneyField(pointValue, { pointValue = it }, tr("Giá trị 1 điểm"))
                Spacer(Modifier.height(8.dp))
                IntField(minRedeem, { minRedeem = it }, tr("Số điểm tối thiểu mỗi lần dùng (0 = không giới hạn)"))
                Spacer(Modifier.height(8.dp))
                IntField(maxPercent, { maxPercent = it.coerceAtMost(100) }, tr("Tối đa % giá trị đơn được trả bằng điểm"))
            }
        }
        item {
            SectionCard(tr("Cách tính hạng")) {
                Text(tr("Chi tiêu dùng để xét hạng:"), style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to tr("Toàn thời gian"), 6 to tr("6 tháng"), 12 to tr("12 tháng"), 24 to tr("24 tháng")).forEach { (m, label) ->
                        FilterChip(selected = tierMonths == m, onClick = { tierMonths = m }, label = { Text(label) })
                    }
                }
            }
        }
        item {
            SectionCard(tr("Ví dụ")) {
                val sample = 500_000L
                val pts = if (earnStep > 0) sample / earnStep else 0
                Text(tr("Đơn %s → hạng thường được %s điểm.", sample.vnd(), pts))
                Text(tr("100 điểm dùng được %s.", (100 * pointValue).vnd()))
                if (earnStep > 0) {
                    Text(
                        tr("Tỷ lệ hoàn lại cho khách ≈ %s%% giá trị đơn (hạng thường).", "%.2f".format(pointValue * 100.0 / earnStep)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item {
            Button(
                onClick = {
                    when {
                        earnStep <= 0 -> ctx.toast(tr("Mức chi tiêu để được 1 điểm phải lớn hơn 0"))
                        pointValue <= 0 -> ctx.toast(tr("Giá trị 1 điểm phải lớn hơn 0"))
                        maxPercent !in 1..100 -> ctx.toast(tr("Tỷ lệ tối đa phải từ 1 đến 100%"))
                        else -> {
                            c.settings.updateLoyaltyConfig(LoyaltyConfig(enabled, earnStep, pointValue, minRedeem, maxPercent, tierMonths))
                            ctx.toast(tr("Đã lưu cấu hình tích điểm"))
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) { Text(tr("Lưu cấu hình")) }
        }
    }
}

// ===================== HẠNG =====================

@Composable
private fun LoyaltyTiersTab() {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tiers by remember { c.repo.loyaltyDao.observeTiers() }.collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<LoyaltyTier?>(null) }
    var deleting by remember { mutableStateOf<LoyaltyTier?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(
                tr("Khách đạt mức chi tiêu của hạng nào thì được nhân điểm theo hệ số của hạng đó. Hạng thấp nhất nên có mức 0đ."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(tiers, key = { it.id }) { t ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.fillMaxWidth().clickable { editing = t }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        TierBadge(t)
                        Spacer(Modifier.height(4.dp))
                        Text(tr("Chi tiêu từ %s", t.minSpend.vnd()))
                        Text(tr("Nhân điểm x%s", multText(t.multiplier)), style = MaterialTheme.typography.bodySmall, color = ColorSuccess)
                    }
                    IconButton(onClick = { deleting = t }) { Icon(Icons.Default.Delete, tr("Xóa")) }
                }
            }
        }
        item {
            OutlinedButton(onClick = { editing = LoyaltyTier(name = "", minSpend = 0) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(6.dp))
                Text(tr("Thêm hạng"))
            }
        }
    }

    editing?.let { t -> TierDialog(t) { editing = null } }
    deleting?.let { t ->
        ConfirmDialog(
            title = tr("Xóa hạng"),
            message = tr("Xóa hạng \"%s\"? Khách sẽ được xếp lại theo các hạng còn lại.", t.name),
            confirmText = tr("Xóa"),
            onConfirm = {
                scope.launch {
                    try { c.repo.deleteTier(t) } catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) }
                    deleting = null
                }
            },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun TierDialog(initial: LoyaltyTier, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial.name) }
    var minSpend by remember { mutableStateOf(initial.minSpend) }
    var mult by remember { mutableStateOf(multText(initial.multiplier)) }
    var color by remember { mutableStateOf(initial.color) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) tr("Thêm hạng") else tr("Sửa hạng")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(tr("Tên hạng")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                MoneyField(minSpend, { minSpend = it }, tr("Chi tiêu tối thiểu"))
                OutlinedTextField(
                    mult, { s -> mult = s.filter { it.isDigit() || it == '.' || it == ',' }.take(5) },
                    label = { Text(tr("Hệ số nhân điểm")) }, prefix = { Text("x") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
                )
                Text(tr("Màu nhãn"), style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TIER_COLORS.forEach { hex ->
                        Box(
                            Modifier
                                .size(32.dp)
                                .background(tierColor(hex), CircleShape)
                                .then(if (hex == color) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                                .clickable { color = hex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val m = parseDecimal(mult)
                if (m == null) { ctx.toast(tr("Hệ số nhân điểm không hợp lệ")); return@TextButton }
                scope.launch {
                    try {
                        c.repo.saveTier(initial.copy(name = name, minSpend = minSpend, multiplier = m, color = color))
                        onDismiss()
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    }
                }
            }) { Text(tr("Lưu")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}

// ===================== KHUYẾN MẠI =====================

@Composable
private fun LoyaltyPromotionsTab(openNew: Boolean, onOpened: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val promotions by remember { c.repo.loyaltyDao.observePromotions() }.collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<Promotion?>(null) }
    var deleting by remember { mutableStateOf<Promotion?>(null) }

    fun blank(): Promotion {
        val today = DateUtils.startOfDay(System.currentTimeMillis())
        return Promotion(name = "", multiplier = 2.0, startAt = today, endAt = today + 7 * DAY_MS - 1)
    }
    LaunchedEffect(openNew) {
        if (openNew) { editing = blank(); onOpened() }
    }

    val now = System.currentTimeMillis()
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Button(onClick = { editing = blank() }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(6.dp))
                Text(tr("Tạo khuyến mại"))
            }
        }
        if (promotions.isEmpty()) item { EmptyState(tr("Chưa có khuyến mại. Tạo đợt \"nhân điểm\" để kích thích khách mua thêm.")) }
        items(promotions, key = { it.id }) { p ->
            val (label, color) = when {
                !p.active -> tr("Đã tắt") to MaterialTheme.colorScheme.onSurfaceVariant
                now < p.startAt -> tr("Sắp diễn ra") to ColorWarning
                now > p.endAt -> tr("Đã kết thúc") to MaterialTheme.colorScheme.onSurfaceVariant
                else -> tr("Đang chạy") to ColorSuccess
            }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.fillMaxWidth().clickable { editing = p }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(8.dp))
                            Tag(label, color)
                        }
                        Text(
                            listOfNotNull(
                                if (p.multiplier > 1.0) tr("Nhân điểm x%s", multText(p.multiplier)) else null,
                                if (p.bonusPoints > 0) tr("Thưởng +%s điểm", p.bonusPoints) else null,
                                if (p.minOrder > 0) tr("Đơn từ %s", p.minOrder.vnd()) else null
                            ).joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = ColorSuccess
                        )
                        Text("${p.startAt.date()} → ${p.endAt.date()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { deleting = p }) { Icon(Icons.Default.Delete, tr("Xóa")) }
                }
            }
        }
    }

    editing?.let { p -> PromotionDialog(p) { editing = null } }
    deleting?.let { p ->
        ConfirmDialog(
            title = tr("Xóa khuyến mại"),
            message = tr("Xóa \"%s\"? Điểm khách đã được cộng trước đó không thay đổi.", p.name),
            confirmText = tr("Xóa"),
            onConfirm = {
                scope.launch {
                    try { c.repo.deletePromotion(p) } catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) }
                    deleting = null
                }
            },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun PromotionDialog(initial: Promotion, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial.name) }
    var mult by remember { mutableStateOf(multText(initial.multiplier)) }
    var bonus by remember { mutableStateOf(initial.bonusPoints) }
    var minOrder by remember { mutableStateOf(initial.minOrder) }
    var start by remember { mutableStateOf<Long?>(DateUtils.startOfDay(initial.startAt)) }
    var end by remember { mutableStateOf<Long?>(DateUtils.startOfDay(initial.endAt)) }
    var active by remember { mutableStateOf(initial.active) }
    var note by remember { mutableStateOf(initial.note) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) tr("Tạo khuyến mại") else tr("Sửa khuyến mại")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(tr("Tên khuyến mại")) }, placeholder = { Text(tr("VD: Tuần lễ nhân đôi điểm")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    mult, { s -> mult = s.filter { it.isDigit() || it == '.' || it == ',' }.take(5) },
                    label = { Text(tr("Nhân điểm (1 = không nhân)")) }, prefix = { Text("x") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth()
                )
                IntField(bonus, { bonus = it }, tr("Thưởng thêm điểm mỗi đơn"))
                MoneyField(minOrder, { minOrder = it }, tr("Áp dụng cho đơn từ (0 = mọi đơn)"))
                DateField(tr("Từ ngày"), start, { start = it })
                DateField(tr("Đến hết ngày"), end, { end = it })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Đang bật"), Modifier.weight(1f))
                    Switch(checked = active, onCheckedChange = { active = it })
                }
                OutlinedTextField(note, { note = it }, label = { Text(tr("Ghi chú")) }, modifier = Modifier.fillMaxWidth())
                Text(
                    tr("Nhiều khuyến mại cùng chạy: lấy hệ số nhân cao nhất, cộng dồn điểm thưởng. Hệ số khuyến mại nhân thêm với hệ số hạng."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val m = parseDecimal(mult)
                val s0 = start
                val e0 = end
                if (m == null) { ctx.toast(tr("Hệ số nhân điểm không hợp lệ")); return@TextButton }
                if (s0 == null || e0 == null) { ctx.toast(tr("Vui lòng chọn thời gian áp dụng")); return@TextButton }
                scope.launch {
                    try {
                        c.repo.savePromotion(
                            initial.copy(
                                name = name, multiplier = m, bonusPoints = bonus, minOrder = minOrder,
                                startAt = s0, endAt = e0 + DAY_MS - 1, active = active, note = note.trim()
                            )
                        )
                        onDismiss()
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    }
                }
            }) { Text(tr("Lưu")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}

// ===================== QUÀ TẶNG =====================

@Composable
private fun LoyaltyGiftsTab() {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val user = LocalUser.current
    val scope = rememberCoroutineScope()
    val gifts by remember { c.repo.loyaltyDao.observeGifts() }.collectAsState(initial = emptyList())
    val redemptions by remember { c.repo.loyaltyDao.observeRedemptions(100) }.collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<Gift?>(null) }
    var redeeming by remember { mutableStateOf(false) }
    var cancelling by remember { mutableStateOf<GiftRedemption?>(null) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { redeeming = true }, modifier = Modifier.weight(1f), enabled = gifts.any { it.active }) {
                    Icon(Icons.Default.Redeem, null)
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Đổi quà cho khách"))
                }
                OutlinedButton(onClick = { editing = Gift(name = "", pointsCost = 100, stock = 10) }) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(4.dp))
                    Text(tr("Thêm quà"))
                }
            }
        }
        if (gifts.isEmpty()) item { EmptyState(tr("Chưa có quà tặng. Thêm quà để khách đổi bằng điểm.")) }
        items(gifts, key = { "g" + it.id }) { g ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.fillMaxWidth().clickable { editing = g }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.CardGiftcard, null, tint = MaterialTheme.colorScheme.primary) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(g.name, fontWeight = FontWeight.SemiBold)
                        if (g.description.isNotBlank()) Text(g.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        Text(
                            if (g.unlimited) tr("Không giới hạn số lượng") else tr("Còn %s", g.stock),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (!g.unlimited && g.stock == 0) ColorDanger else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(tr("%s điểm", g.pointsCost), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        if (!g.active) Tag(tr("Ngừng đổi"), MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (redemptions.isNotEmpty()) {
            item { Text(tr("Phiếu đổi quà gần đây"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
            items(redemptions, key = { "r" + it.id }) { r ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${r.quantity} × ${r.giftName}", fontWeight = FontWeight.SemiBold)
                            Text("${r.customerName} • ${r.customerPhone}", style = MaterialTheme.typography.bodySmall)
                            r.code?.let { code ->
                                Text(
                                    tr("Mã phiếu %s", code) + (r.expiresAt?.takeIf { r.status == RedemptionStatus.PENDING }?.let { " • " + tr("hạn %s", it.date()) } ?: ""),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(r.createdAt.dateTime() + " • " + r.userName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("-${r.points}", color = ColorDanger, fontWeight = FontWeight.Bold)
                            when (r.status) {
                                RedemptionStatus.CANCELLED -> Tag(tr("Đã hủy"), ColorDanger)
                                RedemptionStatus.EXPIRED -> Tag(tr("Quá hạn"), MaterialTheme.colorScheme.onSurfaceVariant)
                                else -> {
                                    if (r.status == RedemptionStatus.PENDING) Tag(tr("Chờ nhận"), ColorWarning)
                                    if (user.role == Role.ADMIN) TextButton(onClick = { cancelling = r }) { Text(tr("Hủy")) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { g -> GiftDialog(g) { editing = null } }
    if (redeeming) RedeemGiftDialog(null) { redeeming = false }
    cancelling?.let { r ->
        ConfirmDialog(
            title = tr("Hủy phiếu đổi quà"),
            message = tr("Hoàn %s điểm cho %s và trả %s quà về kho?", r.points, r.customerName, r.quantity),
            confirmText = tr("Hủy phiếu"),
            onConfirm = {
                scope.launch {
                    try { c.repo.cancelRedemption(r.id, user); ctx.toast(tr("Đã hủy phiếu đổi quà")) } catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) }
                    cancelling = null
                }
            },
            onDismiss = { cancelling = null }
        )
    }
}

@Composable
private fun GiftDialog(initial: Gift, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial.name) }
    var description by remember { mutableStateOf(initial.description) }
    var cost by remember { mutableStateOf(initial.pointsCost) }
    var stock by remember { mutableStateOf(initial.stock) }
    var unlimited by remember { mutableStateOf(initial.unlimited) }
    var active by remember { mutableStateOf(initial.active) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) tr("Thêm quà") else tr("Sửa quà")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(tr("Tên quà")) }, placeholder = { Text(tr("VD: Mặt nạ dưỡng ẩm")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it }, label = { Text(tr("Mô tả")) }, modifier = Modifier.fillMaxWidth())
                IntField(cost, { cost = it }, tr("Số điểm cần để đổi"))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Không giới hạn số lượng"), Modifier.weight(1f))
                    Switch(checked = unlimited, onCheckedChange = { unlimited = it })
                }
                if (!unlimited) IntField(stock, { stock = it }, tr("Số lượng quà còn"))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Cho phép đổi"), Modifier.weight(1f))
                    Switch(checked = active, onCheckedChange = { active = it })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    try {
                        c.repo.saveGift(initial.copy(name = name, description = description.trim(), pointsCost = cost, stock = stock, unlimited = unlimited, active = active))
                        onDismiss()
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    }
                }
            }) { Text(tr("Lưu")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}

/** Đổi quà cho khách. [initialCustomer] = null: chọn khách trong hộp thoại */
@Composable
fun RedeemGiftDialog(initialCustomer: Customer?, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val user = LocalUser.current
    val scope = rememberCoroutineScope()
    var customerId by remember { mutableStateOf(initialCustomer?.id) }
    val customer by remember(customerId) {
        customerId?.let { c.repo.customerDao.observe(it) } ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsState(initial = initialCustomer)
    val gifts by remember { c.repo.loyaltyDao.observeGifts() }.collectAsState(initial = emptyList())
    var giftId by remember { mutableStateOf<Long?>(null) }
    var quantity by remember { mutableStateOf(1) }
    var note by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val cu = customer
    val gift = gifts.firstOrNull { it.id == giftId }
    val cost = (gift?.pointsCost ?: 0) * quantity

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Đổi quà")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (cu == null) {
                    OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.PersonSearch, null)
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Chọn khách hàng"))
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(cu.name, 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(cu.name, fontWeight = FontWeight.SemiBold)
                            Text(tr("%s • %s điểm", cu.phone, cu.points), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        if (initialCustomer == null) TextButton(onClick = { picking = true }) { Text(tr("Đổi")) }
                    }
                }
                HorizontalDivider()
                Text(tr("Chọn quà"), style = MaterialTheme.typography.labelLarge)
                gifts.filter { it.active }.forEach { g ->
                    val enough = cu != null && cu.points >= g.pointsCost
                    val inStock = g.unlimited || g.stock > 0
                    val ok = enough && inStock
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = ok) { giftId = g.id; quantity = 1 }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = giftId == g.id, onClick = { if (ok) { giftId = g.id; quantity = 1 } }, enabled = ok)
                        Column(Modifier.weight(1f)) {
                            Text(g.name, color = if (ok) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                tr("%s điểm", g.pointsCost) + when {
                                    !inStock -> " • " + tr("hết quà")
                                    !g.unlimited -> " • " + tr("còn %s", g.stock)
                                    else -> ""
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (gift != null) {
                    IntField(quantity, { quantity = it.coerceAtLeast(1) }, tr("Số lượng"))
                    OutlinedTextField(note, { note = it }, label = { Text(tr("Ghi chú")) }, modifier = Modifier.fillMaxWidth())
                    InfoRow(tr("Điểm cần trừ"), "$cost", MaterialTheme.colorScheme.primary, bold = true)
                    if (cu != null) InfoRow(tr("Điểm còn lại"), "${cu.points - cost}", if (cu.points >= cost) ColorSuccess else ColorDanger)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && cu != null && gift != null && cost > 0 && (cu.points >= cost),
                onClick = {
                    val cid = cu?.id ?: return@TextButton
                    val gid = gift?.id ?: return@TextButton
                    busy = true
                    scope.launch {
                        try {
                            c.repo.redeemGift(cid, gid, quantity, note, user)
                            ctx.toast(tr("Đã đổi quà"))
                            onDismiss()
                        } catch (e: Exception) {
                            ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                        } finally {
                            busy = false
                        }
                    }
                }
            ) { Text(tr("Xác nhận đổi")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
    if (picking) {
        CustomerPickerDialog(onPick = { customerId = it.id; giftId = null; picking = false }, onDismiss = { picking = false })
    }
}

/** Điều chỉnh điểm thủ công (quản trị) */
@Composable
fun AdjustPointsDialog(customer: Customer, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val user = LocalUser.current
    val scope = rememberCoroutineScope()
    var add by remember { mutableStateOf(true) }
    var amount by remember { mutableStateOf(0) }
    var reason by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Điều chỉnh điểm")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("%s hiện có %s điểm", customer.name, customer.points))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = add, onClick = { add = true }, label = { Text(tr("Cộng điểm")) })
                    FilterChip(selected = !add, onClick = { add = false }, label = { Text(tr("Trừ điểm")) })
                }
                IntField(amount, { amount = it }, tr("Số điểm"))
                OutlinedTextField(reason, { reason = it }, label = { Text(tr("Lý do (bắt buộc)")) }, modifier = Modifier.fillMaxWidth())
                if (amount > 0) {
                    InfoRow(tr("Sau điều chỉnh"), "${customer.points + if (add) amount else -amount}", bold = true)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    try {
                        c.repo.adjustPoints(customer.id, if (add) amount else -amount, reason, user)
                        ctx.toast(tr("Đã điều chỉnh điểm"))
                        onDismiss()
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    }
                }
            }) { Text(tr("Lưu")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}

// ===================== LỊCH SỬ ĐIỂM =====================

@Composable
private fun LoyaltyHistoryTab(nav: NavController) {
    val c = LocalContainer.current
    var type by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    val txs by remember(type, query) { c.repo.loyaltyDao.observeTx(type, query.trim(), 300) }.collectAsState(initial = emptyList())

    Column(Modifier.fillMaxSize()) {
        SearchField(query, { query = it }, tr("Tìm theo tên khách, ghi chú, mã hóa đơn"), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = type == "", onClick = { type = "" }, label = { Text(tr("Tất cả")) })
            PointTxType.all.forEach { t ->
                FilterChip(selected = type == t, onClick = { type = t }, label = { Text(tr(PointTxType.label(t))) })
            }
        }
        LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            if (txs.isEmpty()) item { EmptyState(tr("Chưa có giao dịch điểm")) }
            items(txs, key = { it.id }) { tx ->
                PointTxRow(tx, showCustomer = true) {
                    val oid = tx.orderId
                    if (oid != null) nav.navigate("order/$oid") else nav.navigate("customer/${tx.customerId}")
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}
