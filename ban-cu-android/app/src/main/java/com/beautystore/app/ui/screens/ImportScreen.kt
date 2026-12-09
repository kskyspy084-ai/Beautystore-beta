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
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.vector.ImageVector
import com.beautystore.app.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

private fun ImportType.icon(): ImageVector = when (this) {
    ImportType.PRODUCTS -> Icons.Default.Inventory
    ImportType.SUPPLIERS -> Icons.Default.Store
    ImportType.CUSTOMERS -> Icons.Default.People
    ImportType.ORDERS -> Icons.Default.Receipt
}

private fun ImportType.description(): String = when (this) {
    ImportType.PRODUCTS -> tr("Thêm mới hoặc cập nhật sản phẩm theo mã SKU. Có thể nhập kho luôn kèm số lô, hạn sử dụng, nhà cung cấp (tạo phiếu nhập và lô hàng).")
    ImportType.SUPPLIERS -> tr("Thêm mới hoặc cập nhật nhà cung cấp theo tên.")
    ImportType.CUSTOMERS -> tr("Thêm mới hoặc cập nhật khách hàng theo số điện thoại, kèm điểm tích lũy.")
    ImportType.ORDERS -> tr("Mỗi dòng là một sản phẩm, các dòng cùng mã gộp thành một hóa đơn. Đồng bộ với sản phẩm, tồn kho và khách hàng. Hóa đơn đã có sẽ được bỏ qua.")
}

@Composable
fun ImportScreen(nav: NavController) {
    val c = LocalContainer.current
    val user = LocalUser.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val importer = remember { ExcelImporter(c.repo, c.db) }

    var type by rememberSaveable { mutableStateOf(ImportType.PRODUCTS) }
    var updateExisting by rememberSaveable { mutableStateOf(true) }
    var deductStock by rememberSaveable { mutableStateOf(true) }
    var createCustomers by rememberSaveable { mutableStateOf(true) }
    var showColumns by remember { mutableStateOf(false) }

    var fileName by remember { mutableStateOf<String?>(null) }
    var plan by remember { mutableStateOf<ImportPlan?>(null) }
    var result by remember { mutableStateOf<ImportResult?>(null) }
    var checking by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }

    val inputFile = remember { File(ctx.cacheDir, "excel_import_input") }
    fun options() = ImportOptions(updateExisting = updateExisting, orderDeductStock = deductStock, createCustomers = createCustomers)

    fun reset() {
        plan = null; result = null; error = null; fileName = null
    }

    fun runPlan() {
        val name = fileName ?: return
        checking = true; error = null; plan = null; result = null
        scope.launch {
            try {
                plan = importer.plan(type, inputFile, name, options())
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                checking = false
            }
        }
    }

    val templateLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX_MIME)) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        ctx.assets.open(type.templateAsset).use { input ->
                            ctx.contentResolver.openOutputStream(uri)?.use { input.copyTo(it) } ?: error(tr("Không mở được file để ghi"))
                        }
                    }
                    ctx.toast(tr("Đã lưu file mẫu. Mở bằng Excel / Google Sheets để điền dữ liệu."))
                } catch (e: Exception) {
                    ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                }
            }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val name = withContext(Dispatchers.IO) {
                        ctx.contentResolver.openInputStream(uri)?.use { input -> inputFile.outputStream().use { input.copyTo(it) } }
                            ?: error(tr("Không mở được file"))
                        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                            if (cur.moveToFirst()) cur.getString(0) else null
                        } ?: "file"
                    }
                    fileName = name
                    runPlan()
                } catch (e: Exception) {
                    error = e.message ?: tr("Có lỗi xảy ra")
                }
            }
        }
    }

    fun runApply() {
        val p = plan ?: return
        applying = true; progress = 0f; error = null
        scope.launch {
            try {
                result = importer.apply(p, options(), user) { done, total ->
                    scope.launch(Dispatchers.Main) { progress = if (total > 0) done.toFloat() / total else 0f }
                }
                plan = null
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                applying = false
            }
        }
    }

    val busy = checking || applying

    AppScaffold(title = tr("Nhập dữ liệu từ Excel"), onBack = { if (!applying) nav.popBackStack() }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (c.isCloud) {
                item {
                    SectionCard(tr("Chưa hỗ trợ ở chế độ máy chủ")) {
                        Text(
                            tr("Nhập Excel hiện chỉ dùng ở chế độ chỉ trong máy. Ở chế độ máy chủ: nhập dữ liệu vào máy khi chưa bật máy chủ rồi dùng \"Đẩy dữ liệu lên\", hoặc chờ bản cập nhật tiếp theo."),
                            style = MaterialTheme.typography.bodySmall,
                            color = ColorWarning
                        )
                    }
                }
            }
            // ---------- Chọn loại dữ liệu ----------
            item {
                val types = ImportType.entries
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    types.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { t ->
                                val selected = t == type
                                Card(
                                    onClick = { if (!busy) { type = t; reset() } },
                                    modifier = Modifier.weight(1f),
                                    shape = MaterialTheme.shapes.large,
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
                                    ),
                                    border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
                                ) {
                                    Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            Modifier.size(38.dp).background(
                                                if (selected) Brush.linearGradient(LocalBrandGradient.current)
                                                else Brush.linearGradient(listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceVariant)),
                                                CircleShape
                                            ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(t.icon(), null, tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Text(tr(t.label), fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ---------- Bước 1: file mẫu ----------
            item {
                SectionCard(tr("Bước 1: Chuẩn bị file")) {
                    Text(type.description(), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { templateLauncher.launch(type.templateName) }, enabled = !busy) {
                            Icon(Icons.Default.Download, null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Tải file Excel mẫu"))
                        }
                        TextButton(onClick = { showColumns = !showColumns }) {
                            Text(if (showColumns) tr("Ẩn các cột") else tr("Xem các cột"))
                        }
                    }
                    if (showColumns) {
                        Spacer(Modifier.height(6.dp))
                        ExcelImporter.columns.getValue(type).forEach { col ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                Text(
                                    tr(col.title) + if (col.required) " *" else "",
                                    fontWeight = if (col.required) FontWeight.Bold else FontWeight.Normal,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.width(140.dp)
                                )
                                Text(tr(col.hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(
                            tr("* bắt buộc. Có thể đổi thứ tự hoặc bỏ bớt cột không bắt buộc. Chỉ đọc trang tính đầu tiên."),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // ---------- Bước 2: tùy chọn ----------
            item {
                SectionCard(tr("Bước 2: Tùy chọn")) {
                    if (type == ImportType.ORDERS) {
                        Text(tr("Cách ghi hóa đơn"), style = MaterialTheme.typography.labelLarge)
                        ModeOption(
                            selected = deductStock,
                            title = tr("Trừ tồn kho (như bán thật)"),
                            subtitle = tr("Dùng cho đơn bán bên ngoài ứng dụng. Trừ kho theo lô (hết hạn trước xuất trước), giá vốn theo lô, cộng điểm khách. Cần đủ hàng còn hạn tại ngày bán."),
                            enabled = !busy
                        ) { deductStock = true; plan = null }
                        ModeOption(
                            selected = !deductStock,
                            title = tr("Chỉ lưu lịch sử (không trừ kho)"),
                            subtitle = tr("Dùng khi chuyển dữ liệu từ phần mềm cũ và tồn kho hiện tại đã được nhập qua file hàng hóa. Không trừ kho, không cộng điểm."),
                            enabled = !busy
                        ) { deductStock = false; plan = null }
                        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        SwitchRow(tr("Tự tạo khách hàng mới theo SĐT"), createCustomers, !busy) { createCustomers = it; plan = null }
                    } else {
                        SwitchRow(
                            when (type) {
                                ImportType.PRODUCTS -> tr("Cập nhật sản phẩm đã có (trùng mã SKU)")
                                ImportType.SUPPLIERS -> tr("Cập nhật nhà cung cấp đã có (trùng tên)")
                                else -> tr("Cập nhật khách hàng đã có (trùng SĐT)")
                            },
                            updateExisting, !busy
                        ) { updateExisting = it; plan = null }
                        Text(
                            tr("Tắt: dòng trùng sẽ được bỏ qua, chỉ thêm dữ liệu mới."),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // ---------- Bước 3: chọn file ----------
            item {
                SectionCard(tr("Bước 3: Chọn file và kiểm tra")) {
                    Button(
                        onClick = {
                            openLauncher.launch(arrayOf(XLSX_MIME, "application/vnd.ms-excel", "text/csv", "text/comma-separated-values", "application/octet-stream", "*/*"))
                        },
                        enabled = !busy && !c.isCloud,
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Default.UploadFile, null)
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Chọn file Excel (.xlsx) hoặc .csv"))
                    }
                    fileName?.let { name ->
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (plan == null && !busy && result == null) {
                                TextButton(onClick = { runPlan() }) { Text(tr("Kiểm tra lại")) }
                            }
                        }
                    }
                    if (checking) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(tr("Đang đọc và kiểm tra file..."), style = MaterialTheme.typography.bodySmall)
                    }
                    error?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = ColorDanger, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        tr("File .xls đời cũ: mở bằng Excel rồi lưu lại dạng .xlsx. Tối đa 100.000 dòng mỗi file."),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }

            // ---------- Xem trước ----------
            plan?.let { p ->
                item {
                    SectionCard(tr("Kết quả kiểm tra")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Tag(tr("%s dòng dữ liệu", "%,d".format(p.dataRows)), MaterialTheme.colorScheme.primary)
                            if (p.errorCount > 0 || p.totalIssues > p.issues.size) Tag(tr("%s lỗi", "%,d".format(p.errorCount)), ColorDanger)
                            else Tag(tr("Không có lỗi"), ColorSuccess)
                        }
                        Spacer(Modifier.height(8.dp))
                        p.summary.forEach { (k, v) -> InfoRow(k, v, bold = true) }
                        if (p.skipCount > 0) InfoRow(tr("Bỏ qua (đã có)"), "%,d".format(p.skipCount))
                        if (p.issues.isNotEmpty()) {
                            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            Text(
                                if (p.totalIssues > p.issues.size) tr("Chi tiết (%s / %s mục đầu tiên)", p.issues.size, "%,d".format(p.totalIssues))
                                else tr("Chi tiết"),
                                style = MaterialTheme.typography.labelLarge
                            )
                            IssueList(p.issues)
                            Text(
                                tr("Dòng lỗi sẽ bị bỏ qua. Có thể sửa file rồi chọn lại để kiểm tra."),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { confirm = true },
                            enabled = !busy && p.readyCount > 0,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Default.Check, null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (p.type == ImportType.ORDERS) tr("Nhập %s hóa đơn", "%,d".format(p.readyCount))
                                else tr("Nhập %s dòng hợp lệ", "%,d".format(p.readyCount))
                            )
                        }
                    }
                }
            }

            if (applying) {
                item {
                    SectionCard(tr("Đang nhập dữ liệu")) {
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(8.dp))
                        Spacer(Modifier.height(6.dp))
                        Text(tr("%s%% - đừng rời màn hình này", (progress * 100).toInt()), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // ---------- Kết quả ----------
            result?.let { r ->
                item {
                    SectionCard(tr("Đã nhập xong")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (r.failed == 0) Tag(tr("Thành công"), ColorSuccess) else Tag(tr("%s mục lỗi", r.failed), ColorWarning)
                            Tag("%.1f s".format(r.seconds), MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.height(8.dp))
                        InfoRow(tr("Thêm mới"), "%,d".format(r.created), ColorSuccess, bold = true)
                        if (r.updated > 0) InfoRow(tr("Cập nhật"), "%,d".format(r.updated), bold = true)
                        if (r.skipped > 0) InfoRow(tr("Bỏ qua"), "%,d".format(r.skipped))
                        if (r.failed > 0) InfoRow(tr("Lỗi khi ghi"), "%,d".format(r.failed), ColorDanger, bold = true)
                        if (r.issues.isNotEmpty()) IssueList(r.issues)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { reset() }) { Text(tr("Nhập file khác")) }
                            val route = when (type) {
                                ImportType.PRODUCTS -> "products"
                                ImportType.SUPPLIERS -> "suppliers"
                                ImportType.CUSTOMERS -> "customers"
                                ImportType.ORDERS -> "orders"
                            }
                            Button(onClick = {
                                if (route == "products" || route == "orders") nav.navigateTab(route) else nav.navigate(route)
                            }) { Text(tr("Xem dữ liệu")) }
                        }
                    }
                }
            }
        }
    }

    if (confirm) {
        val p = plan
        AlertDialog(
            onDismissRequest = { confirm = false },
            icon = { Icon(Icons.Default.UploadFile, null) },
            title = { Text(tr("Xác nhận nhập dữ liệu")) },
            text = {
                Column {
                    p?.summary?.forEach { (k, v) -> InfoRow(k, v) }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        tr("Nên sao lưu dữ liệu trước khi nhập số lượng lớn (Thêm › Sao lưu & khôi phục)."),
                        style = MaterialTheme.typography.bodySmall,
                        color = ColorWarning
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    runApply()
                }) { Text(tr("Nhập")) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(tr("Hủy")) } }
        )
    }
}

@Composable
private fun ModeOption(selected: Boolean, title: String, subtitle: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled)
        Column(Modifier.padding(top = 10.dp)) {
            Text(title, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun IssueList(issues: List<ImportIssue>) {
    var expanded by remember { mutableStateOf(false) }
    val shown = if (expanded) issues else issues.take(15)
    shown.forEach { i ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
            Icon(
                if (i.warning) Icons.Default.Info else Icons.Default.Error,
                null,
                tint = if (i.warning) ColorWarning else ColorDanger,
                modifier = Modifier.size(16.dp).padding(top = 2.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                (if (i.row > 0) tr("Dòng %s: ", i.row) else "") + i.message,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
    if (issues.size > 15) {
        TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) tr("Thu gọn") else tr("Xem tất cả %s mục", issues.size))
        }
    }
}
