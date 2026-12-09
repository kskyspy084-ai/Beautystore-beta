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
fun SupplierDetailScreen(nav: NavController, id: Long) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val isAdmin = LocalUser.current.role == Role.ADMIN
    val supplier by remember(id) { c.repo.supplierDao.observe(id) }.collectAsState(initial = null)
    val receipts by remember(id) { c.repo.purchaseDao.observeBySupplier(id) }.collectAsState(initial = emptyList())
    val supplied by remember(id) { c.repo.purchaseDao.observeSuppliedProducts(id) }.collectAsState(initial = emptyList())
    val stock by remember(id) { c.repo.batchDao.observeSupplierStock(id) }.collectAsState(initial = StockValue(0, 0L))
    val sales by remember(id) { c.repo.orderDao.supplierSales(id) }.collectAsState(initial = SalesStats(0, 0L, 0L, 0L))
    val products by remember { c.repo.productDao.observeAll() }.collectAsState(initial = emptyList())
    val productMap = remember(products) { products.associateBy { it.id } }
    var editing by remember { mutableStateOf(false) }
    var showAllReceipts by remember { mutableStateOf(false) }
    val s = supplier

    AppScaffold(
        title = tr("Nhà cung cấp"),
        onBack = { nav.popBackStack() },
        actions = {
            if (s != null && s.phone.isNotBlank()) {
                IconButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${s.phone}"))) }) {
                    Icon(Icons.Default.Phone, tr("Gọi điện"))
                }
            }
            if (s != null) IconButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, tr("Sửa")) }
        }
    ) { padding ->
        if (s == null) {
            LoadingBox(Modifier.padding(padding))
        } else {
            LazyColumn(
                Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // ---------- Thông tin ----------
                item {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .background(Brush.linearGradient(LocalBrandGradient.current), MaterialTheme.shapes.extraLarge)
                            .padding(20.dp)
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(48.dp).background(Color.White.copy(alpha = 0.25f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) { Icon(Icons.Default.Store, null, tint = Color.White) }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(s.name, color = Color.White, style = MaterialTheme.typography.titleLarge)
                                    if (s.phone.isNotBlank()) Text(s.phone, color = Color.White.copy(alpha = 0.9f))
                                }
                            }
                            if (s.address.isNotBlank() || s.note.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                if (s.address.isNotBlank()) Text(s.address, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall)
                                if (s.note.isNotBlank()) Text(s.note, color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.bodySmall)
                            }
                            Spacer(Modifier.height(14.dp))
                            Row(
                                Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.16f), MaterialTheme.shapes.medium).padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                WhiteFigure(tr("Phiếu nhập"), "${receipts.size}")
                                WhiteFigure(tr("Sản phẩm"), "${supplied.size}")
                                if (isAdmin) WhiteFigure(tr("Tổng tiền nhập"), receipts.sumOf { it.total }.vnd())
                            }
                        }
                    }
                }

                // ---------- Hiệu quả kinh doanh ----------
                item {
                    SectionCard(tr("Hàng của nhà cung cấp này")) {
                        InfoRow(tr("Còn tồn trong kho"), tr("%s sản phẩm", stock.qty), bold = true)
                        if (isAdmin) InfoRow(tr("Giá trị tồn (giá nhập)"), stock.value.vnd())
                        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        InfoRow(tr("Đã bán"), tr("%s sản phẩm", sales.qty))
                        InfoRow(tr("Doanh thu thuần"), sales.netRevenue.vnd())
                        if (isAdmin) {
                            InfoRow(tr("Giá vốn hàng bán"), sales.cost.vnd())
                            InfoRow(
                                tr("Lãi gộp"),
                                tr("%s (%s%%)", sales.profit.vnd(), "%.1f".format(marginPercent(sales.profit, sales.netRevenue))),
                                if (sales.profit >= 0) ColorSuccess else ColorDanger,
                                bold = true
                            )
                        }
                    }
                }

                // ---------- Sản phẩm đã cung cấp ----------
                item { Text(tr("Sản phẩm đã cung cấp (%s)", supplied.size), style = MaterialTheme.typography.titleMedium) }
                if (supplied.isEmpty()) item { EmptyState(tr("Chưa nhập hàng từ nhà cung cấp này")) }
                items(supplied, key = { it.productId }) { sp ->
                    val prod = productMap[sp.productId]
                    Card(
                        onClick = { nav.navigate("product_detail/${sp.productId}") },
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(Modifier.padding(12.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            ProductThumb(prod?.photo ?: "", prod?.brand?.ifBlank { null } ?: sp.productName, Modifier.size(50.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(sp.productName, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    tr("Đã nhập %s • lần cuối %s", sp.qty, sp.lastDate.date()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (isAdmin && sp.minCost != sp.maxCost) {
                                    Text(
                                        tr("Giá từ %s đến %s", sp.minCost.vnd(), sp.maxCost.vnd()),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (isAdmin) {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(sp.lastCost.vnd(), fontWeight = FontWeight.Bold)
                                    Text(tr("giá gần nhất"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }

                // ---------- Phiếu nhập ----------
                item { Text(tr("Phiếu nhập (%s)", receipts.size), style = MaterialTheme.typography.titleMedium) }
                if (receipts.isEmpty()) item { EmptyState(tr("Chưa có phiếu nhập")) }
                val shownReceipts = if (showAllReceipts) receipts else receipts.take(5)
                items(shownReceipts, key = { "r" + it.id }) { r ->
                    Card(
                        onClick = { nav.navigate("receipt/${r.id}") },
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.LocalShipping, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(r.code, fontWeight = FontWeight.SemiBold)
                                Text(r.createdAt.dateTime(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (isAdmin) Text(r.total.vnd(), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                if (receipts.size > 5) {
                    item {
                        TextButton(onClick = { showAllReceipts = !showAllReceipts }) {
                            Text(if (showAllReceipts) tr("Thu gọn") else tr("Xem tất cả"))
                        }
                    }
                }
            }
        }
    }

    if (editing && s != null) SupplierDialog(s) { editing = false }
}

@Composable
private fun WhiteFigure(label: String, value: String) {
    Column {
        Text(label, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}
