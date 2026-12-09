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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.beautystore.app.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

private const val XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

/** Ô nhập số thập phân (tỷ lệ %), chấp nhận cả dấu phẩy */
@Composable
private fun PercentField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { s -> onChange(s.filter { it.isDigit() || it == '.' || it == ',' }.take(6)) },
        label = { Text(label) },
        suffix = { Text("%") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier
    )
}

private fun parsePercent(s: String): Double? = s.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..100.0 }

@Composable
fun TaxBookScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = c.settings
    val today = remember { LocalDate.now() }

    // Thông tin hộ kinh doanh
    var name by remember { mutableStateOf(settings.storeInfo.name) }
    var address by remember { mutableStateOf(settings.storeInfo.address) }
    var taxCode by remember { mutableStateOf(settings.storeInfo.taxCode) }
    var location by remember { mutableStateOf(settings.storeInfo.location) }
    var representative by remember { mutableStateOf(settings.storeInfo.representative) }
    var showInfo by remember { mutableStateOf(settings.storeInfo.name.isBlank()) }

    // Kỳ kê khai
    var year by rememberSaveable { mutableStateOf(today.year) }
    var type by rememberSaveable { mutableStateOf(TaxPeriodType.YEAR) }
    var quarter by rememberSaveable { mutableStateOf((today.monthValue - 1) / 3 + 1) }
    var month by rememberSaveable { mutableStateOf(today.monthValue) }
    var untilToday by rememberSaveable { mutableStateOf(false) }

    // Cách tính
    var methods by remember { mutableStateOf(settings.taxMethods) }
    var vatText by remember { mutableStateOf(BigDecimalText(settings.vatPercent)) }
    var pitText by remember { mutableStateOf(BigDecimalText(settings.pitPercent)) }
    var pitThreshold by remember { mutableStateOf(settings.pitThreshold) }
    val vat = parsePercent(vatText)
    val pit = parsePercent(pitText)
    val rule = TaxRule(vat ?: 0.0, pit ?: 0.0, pitThreshold)

    val period = TaxPeriod(type, year, if (type == TaxPeriodType.QUARTER) quarter else month)
    val periodRunning = !period.end.isBefore(today) && !period.start.isAfter(today)

    var days by remember { mutableStateOf<List<TaxBookDay>>(emptyList()) }
    var priorRevenue by remember { mutableStateOf(0L) }
    var loading by remember { mutableStateOf(true) }
    var showDays by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }

    LaunchedEffect(period, methods, untilToday) {
        loading = true
        days = c.repo.taxBookDays(period, methods, untilToday && periodRunning)
        priorRevenue = c.repo.taxRevenueBeforePeriod(period, methods)
        loading = false
    }
    val totals = TaxBook.totals(days, rule, priorRevenue)

    fun saveSettings() {
        settings.updateStoreInfo(StoreInfo(name.trim(), address.trim(), taxCode.trim(), location.trim(), representative.trim()))
        if (vat != null && pit != null) settings.updateTaxConfig(vat, pit, pitThreshold, methods)
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX)) { uri ->
        if (uri != null && vat != null && pit != null) {
            exporting = true
            scope.launch {
                try {
                    saveSettings()
                    withContext(Dispatchers.IO) {
                        val sheet = TaxBook.buildSheet(settings.storeInfo, period, days, TaxRule(vat, pit, pitThreshold), priorRevenue, LocalDate.now())
                        ctx.contentResolver.openOutputStream(uri, "wt")?.use { sheet.write(it) } ?: error(tr("Không mở được file để ghi"))
                    }
                    ctx.toast(tr("Đã xuất sổ doanh thu %s", period.label))
                } catch (e: Exception) {
                    ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                } finally {
                    exporting = false
                }
            }
        }
    }

    AppScaffold(title = tr("Sổ doanh thu thuế (S2a-HKD)"), onBack = { saveSettings(); nav.popBackStack() }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ---------- Thông tin hộ kinh doanh ----------
            item {
                SectionCard(tr("Thông tin hộ kinh doanh")) {
                    if (!showInfo) {
                        Text(name.ifBlank { "-" }, fontWeight = FontWeight.SemiBold)
                        Text(
                            listOf(tr("MST: %s", taxCode.ifBlank { "-" }), address).filter { it.isNotBlank() }.joinToString(" • "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { showInfo = true }) { Text(tr("Sửa thông tin")) }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(name, { name = it }, label = { Text(tr("Hộ, cá nhân kinh doanh")) }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(address, { address = it }, label = { Text(tr("Địa chỉ")) }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(
                                taxCode, { taxCode = it.filter { ch -> ch.isDigit() || ch == '-' }.take(14) },
                                label = { Text(tr("Mã số thuế")) }, singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(location, { location = it }, label = { Text(tr("Địa điểm kinh doanh")) }, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(representative, { representative = it }, label = { Text(tr("Người đại diện (ký tên)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Button(onClick = {
                                saveSettings()
                                showInfo = false
                                ctx.toast(tr("Đã lưu"))
                            }) { Text(tr("Lưu thông tin")) }
                        }
                    }
                }
            }

            // ---------- Kỳ kê khai ----------
            item {
                SectionCard(tr("Kỳ kê khai")) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { year-- }) { Icon(Icons.Default.ChevronLeft, tr("Năm trước")) }
                        Text(tr("Năm %s", year), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                        IconButton(onClick = { year++ }, enabled = year < today.year) { Icon(Icons.Default.ChevronRight, tr("Năm sau")) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = type == TaxPeriodType.YEAR, onClick = { type = TaxPeriodType.YEAR }, label = { Text(tr("Cả năm")) })
                        FilterChip(selected = type == TaxPeriodType.QUARTER, onClick = { type = TaxPeriodType.QUARTER }, label = { Text(tr("Theo quý")) })
                        FilterChip(selected = type == TaxPeriodType.MONTH, onClick = { type = TaxPeriodType.MONTH }, label = { Text(tr("Theo tháng")) })
                    }
                    if (type == TaxPeriodType.QUARTER) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("I", "II", "III", "IV").forEachIndexed { i, q ->
                                FilterChip(selected = quarter == i + 1, onClick = { quarter = i + 1 }, label = { Text(tr("Quý %s", q)) })
                            }
                        }
                    }
                    if (type == TaxPeriodType.MONTH) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (1..12).forEach { m ->
                                FilterChip(selected = month == m, onClick = { month = m }, label = { Text("T$m") })
                            }
                        }
                    }
                    if (periodRunning) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tr("Chỉ liệt kê đến hôm nay"))
                                Text(
                                    tr("Tắt: liệt kê đủ mọi ngày trong kỳ, ngày chưa tới ghi \"Không có doanh thu\""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = untilToday, onCheckedChange = { untilToday = it })
                        }
                    }
                }
            }

            // ---------- Cách tính ----------
            item {
                SectionCard(tr("Cách tính")) {
                    Text(tr("Số tiền mỗi ngày gồm các hóa đơn thanh toán bằng:"), style = MaterialTheme.typography.bodyMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PaymentMethod.all.forEach { m ->
                            FilterChip(
                                selected = m in methods,
                                onClick = { methods = if (m in methods) methods - m else methods + m },
                                label = { Text(tr(m)) }
                            )
                        }
                    }
                    if (methods.isEmpty()) Text(tr("Hãy chọn ít nhất một hình thức thanh toán"), color = ColorDanger, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PercentField(vatText, { vatText = it }, tr("Thuế GTGT"), Modifier.weight(1f))
                        PercentField(pitText, { pitText = it }, tr("Thuế TNCN"), Modifier.weight(1f))
                    }
                    if (vat == null || pit == null) Text(tr("Tỷ lệ thuế không hợp lệ"), color = ColorDanger, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    MoneyField(pitThreshold, { pitThreshold = it }, tr("Ngưỡng doanh thu cả năm miễn thuế TNCN"))
                    Text(
                        tr("Thuế TNCN = (Tổng doanh thu cả năm − ngưỡng) × tỷ lệ TNCN; bằng 0 nếu không vượt ngưỡng. Sổ theo quý / tháng tính phần thuế phát sinh trong kỳ dựa trên doanh thu lũy kế từ đầu năm."),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        tr("Hóa đơn đã hủy không được tính. Thuế làm tròn đến đồng."),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ---------- Xem trước ----------
            item {
                SectionCard(tr("Xem trước: %s", period.label)) {
                    if (loading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        InfoRow(tr("Số ngày trong sổ"), "${totals.days}")
                        InfoRow(tr("Ngày có doanh thu"), "${totals.daysWithRevenue}")
                        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        InfoRow(tr("Tổng cộng"), totals.total.vnd(), MaterialTheme.colorScheme.primary, bold = true)
                        InfoRow(tr("Thuế GTGT (%s%%)", vatText.ifBlank { "0" }), totals.vat.vnd())
                        if (period.type != TaxPeriodType.YEAR) {
                            InfoRow(tr("Doanh thu từ đầu năm đến trước kỳ"), priorRevenue.vnd())
                            InfoRow(tr("Lũy kế từ đầu năm đến hết kỳ"), totals.yearToDate.vnd())
                        }
                        val over = (totals.yearToDate - pitThreshold).coerceAtLeast(0L)
                        InfoRow(
                            tr("Thuế TNCN (%s%% phần vượt %s)", pitText.ifBlank { "0" }, pitThreshold.vnd()),
                            totals.pit.vnd()
                        )
                        Text(
                            if (over == 0L) tr("Doanh thu lũy kế chưa vượt ngưỡng, chưa phải nộp thuế TNCN. Còn %s nữa mới tới ngưỡng.", (pitThreshold - totals.yearToDate).coerceAtLeast(0L).vnd())
                            else tr("Doanh thu lũy kế đã vượt ngưỡng %s.", over.vnd()),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (over == 0L) ColorSuccess else ColorWarning
                        )
                        InfoRow(tr("Tổng thuế phải nộp"), (totals.vat + totals.pit).vnd(), ColorDanger, bold = true)
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { exportLauncher.launch("So_doanh_thu_S2a-HKD_${period.fileSuffix}.xlsx") },
                            enabled = !exporting && days.isNotEmpty() && methods.isNotEmpty() && vat != null && pit != null,
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            if (exporting) CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                            else {
                                Icon(Icons.Default.Download, null)
                                Spacer(Modifier.width(8.dp))
                                Text(tr("Xuất file Excel"))
                            }
                        }
                        TextButton(onClick = { showDays = !showDays }) {
                            Text(if (showDays) tr("Ẩn chi tiết từng ngày") else tr("Xem chi tiết từng ngày"))
                        }
                    }
                }
            }
            if (showDays && !loading) {
                itemsIndexed(days, key = { _, d -> d.date.toString() }) { i, d ->
                    Row(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(TaxBook.voucherNo(i + 1, period.year), style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(72.dp))
                        Text(d.date.dayOfMonth.toString().padStart(2, '0') + "/" + d.date.monthValue.toString().padStart(2, '0'), style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(52.dp))
                        Text(
                            if (d.amount > 0) tr(TaxBook.DESC_REVENUE) else tr(TaxBook.DESC_NONE),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (d.amount > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Text(d.amount.vnd(), style = MaterialTheme.typography.bodySmall, fontWeight = if (d.amount > 0) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

/** 1.5 -> "1.5", 0.5 -> "0.5", 1.0 -> "1" */
private fun BigDecimalText(d: Double): String = java.math.BigDecimal.valueOf(d).stripTrailingZeros().toPlainString()
