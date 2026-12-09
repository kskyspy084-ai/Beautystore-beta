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

/** Theo dõi hạn sử dụng toàn bộ lô hàng còn tồn */
@Composable
fun ExpiryScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isAdmin = LocalUser.current.role == Role.ADMIN
    val warnDays = c.settings.expiryWarningDays
    val today = remember { Expiry.today() }
    val all by remember { c.repo.batchDao.observeExpiringUntil(Long.MAX_VALUE) }.collectAsState(initial = emptyList())
    // 0: đã hết hạn, 1: trong ngưỡng cảnh báo, 2: ≤ 30 ngày, 3: tất cả lô
    var filter by rememberSaveable { mutableStateOf(1) }
    var disposing by remember { mutableStateOf<ExpiringBatch?>(null) }

    val withDays = all.map { it to Expiry.daysLeft(it.expiryDate, today) }
    val expiredCount = withDays.count { it.second < 0 }
    val soonCount = withDays.count { it.second in 0..warnDays }
    val shown = withDays.filter { (_, d) ->
        when (filter) {
            0 -> d < 0
            1 -> d in 0..warnDays
            2 -> d in 0..30
            else -> true
        }
    }
    val options = listOf(
        0 to tr("Đã hết hạn (%s)", expiredCount),
        1 to tr("Dưới %s ngày (%s)", warnDays, soonCount),
        2 to tr("Dưới 30 ngày"),
        3 to tr("Tất cả lô")
    )

    AppScaffold(title = tr("Hạn sử dụng"), onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatCard(tr("Đã hết hạn"), tr("%s lô", expiredCount), Icons.Default.EventBusy, ColorDanger, Modifier.weight(1f))
                    StatCard(tr("Sắp hết hạn"), tr("%s lô", soonCount), Icons.Default.Schedule, ColorWarning, Modifier.weight(1f))
                }
            }
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    items(options) { (key, label) ->
                        FilterChip(selected = filter == key, onClick = { filter = key }, label = { Text(label) })
                    }
                }
            }
            item {
                val qty = shown.sumOf { it.first.quantity }
                val costValue = shown.sumOf { it.first.costPrice * it.first.quantity }
                val saleValue = shown.sumOf { it.first.salePrice * it.first.quantity }
                SectionCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                    InfoRow(tr("Số lô"), "${shown.size}")
                    InfoRow(tr("Tổng số lượng"), "$qty")
                    InfoRow(tr("Giá trị theo giá bán"), saleValue.vnd(), bold = true)
                    if (isAdmin) InfoRow(tr("Giá trị theo giá vốn"), costValue.vnd())
                    if (filter == 0 && shown.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            tr("Hàng hết hạn không bán được. Hãy xuất hủy hoặc trả nhà cung cấp để tồn kho chính xác."),
                            style = MaterialTheme.typography.bodySmall,
                            color = ColorDanger
                        )
                    } else if (filter == 1 && shown.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            tr("Nên ưu tiên bán, chạy khuyến mãi hoặc đổi trả với nhà cung cấp trước khi hết hạn."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (shown.isEmpty()) item { EmptyState(tr("Không có lô hàng nào trong mục này")) }
            items(shown, key = { it.first.batchId }) { (b, d) ->
                Card(
                    Modifier.padding(horizontal = 16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Box(Modifier.padding(horizontal = 12.dp)) {
                        ExpiryBatchRow(b, today, warnDays, onClick = { nav.navigate("product_detail/${b.productId}") }) {
                            if (isAdmin && d < 0) {
                                IconButton(onClick = { disposing = b }) {
                                    Icon(Icons.Default.DeleteSweep, tr("Xuất hủy"), tint = ColorDanger)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    disposing?.let { b ->
        ConfirmDialog(
            title = tr("Xuất hủy hàng hết hạn"),
            message = tr("Xuất hủy %s sản phẩm \"%s\" thuộc lô %s (HSD %s)? Tồn kho sẽ giảm tương ứng.",
                b.quantity, b.productName, b.lotNumber.ifBlank { "-" }, b.expiryDate.date()),
            confirmText = tr("Xuất hủy"),
            onConfirm = {
                scope.launch {
                    try {
                        c.repo.adjustBatch(b.batchId, 0)
                        ctx.toast(tr("Đã xuất hủy"))
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    }
                }
            },
            onDismiss = { disposing = null }
        )
    }
}
