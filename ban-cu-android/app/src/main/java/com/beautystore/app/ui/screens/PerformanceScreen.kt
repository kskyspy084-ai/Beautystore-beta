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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.beautystore.app.util.AppRestarter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File

private data class BenchResult(val name: String, val ms: Double, val rows: Int)

/** Đo thời gian các thao tác chính, dùng đúng các truy vấn ứng dụng đang chạy */
private suspend fun runBenchmark(c: com.beautystore.app.AppContainer, user: User, onStep: (String) -> Unit): List<BenchResult> {
    val repo = c.repo
    val out = mutableListOf<BenchResult>()
    suspend fun timed(name: String, block: suspend () -> Int) {
        onStep(name)
        val t = System.nanoTime()
        val n = block()
        out += BenchResult(name, (System.nanoTime() - t) / 1_000_000.0, n)
    }
    val today = RangePreset.TODAY.range()
    val month = RangePreset.THIS_MONTH.range()
    val year = RangePreset.THIS_YEAR.range()
    val todayStart = Expiry.today()
    val all = 0L to Long.MAX_VALUE

    var products: List<Product> = emptyList()
    var sellable: List<SellableStock> = emptyList()
    timed(tr("Trang đầu: doanh thu hôm nay")) { repo.orderDao.summary(today.first, today.second).first(); 1 }
    timed(tr("Trang đầu: doanh thu tháng")) { repo.orderDao.summary(month.first, month.second).first(); 1 }
    timed(tr("Trang đầu: top 5 lãi tháng")) { repo.orderDao.topProductProfit(month.first, month.second, 5).first().size }
    timed(tr("Trang đầu: cảnh báo HSD")) {
        repo.batchDao.observeExpiringUntil(todayStart + c.settings.expiryWarningDays * DateUtils.DAY).first().size
    }
    timed(tr("Trang đầu: giá trị tồn kho")) { repo.productDao.observeInventoryValue().first(); 1 }
    timed(tr("Trang đầu: sắp hết hàng")) { repo.productDao.observeLowStock(6).first().size }
    timed(tr("Bán hàng: danh sách sản phẩm")) { products = repo.productDao.observeActive().first(); products.size }
    timed(tr("Bán hàng: tồn còn hạn")) { sellable = repo.batchDao.observeSellable(todayStart).first(); sellable.size }
    val sample = products.getOrNull(products.size / 2)
    if (sample != null) {
        timed(tr("Bán hàng: tìm theo mã vạch")) { if (repo.productDao.findByBarcode(sample.barcode) != null) 1 else 0 }
        timed(tr("Thanh toán: chọn lô xuất kho")) { repo.batchDao.sellable(sample.id, todayStart).size }
        timed(tr("Chi tiết SP: lịch sử nhập")) { repo.purchaseDao.observeHistory(sample.id).first().size }
        timed(tr("Chi tiết SP: lãi thực tế")) { repo.orderDao.productSales(sample.id).first(); 1 }
    }
    timed(tr("Đơn hàng: tháng này (trang đầu)")) { repo.orderDao.observePage(month.first, month.second, "", 200).first().size }
    timed(tr("Đơn hàng: tổng hợp tất cả")) { repo.orderDao.observeListSummary(all.first, all.second, "").first().totalCount }
    timed(tr("Đơn hàng: tìm SĐT trong tất cả")) { repo.orderDao.observePage(all.first, all.second, "0901", 200).first().size }
    timed(tr("Khách hàng: danh sách")) { repo.customerDao.observeAll().first().size }
    val supplier = repo.supplierDao.observeAll().first().firstOrNull()
    if (supplier != null) {
        timed(tr("Chi tiết NCC: sản phẩm đã cung cấp")) { repo.purchaseDao.observeSuppliedProducts(supplier.id).first().size }
        timed(tr("Chi tiết NCC: lãi từ hàng NCC")) { repo.orderDao.supplierSales(supplier.id).first(); 1 }
    }
    timed(tr("Báo cáo năm: theo ngày")) { repo.orderDao.dailyRevenue(year.first, year.second).first().size }
    timed(tr("Báo cáo năm: lãi theo sản phẩm")) { repo.orderDao.productProfit(year.first, year.second).first().size }
    timed(tr("Báo cáo năm: lãi theo NCC")) { repo.orderDao.supplierProfit(year.first, year.second).first().size }

    // Chỉ ở chế độ demo: thử thanh toán thật một đơn (có ghi dữ liệu)
    if (c.isDemo) {
        val avail = sellable.filter { it.qty > 0 }.map { it.productId }.toSet()
        val lines = products.filter { it.id in avail }.take(2).map { CartLine(it, 1) }
        if (lines.isNotEmpty()) {
            timed(tr("Thanh toán 1 đơn (ghi dữ liệu)")) {
                repo.checkout(lines, null, 0, 0, PaymentMethod.CASH, 0, "Benchmark", user); lines.size
            }
        }
    }
    return out
}

@Composable
fun PerformanceScreen(nav: NavController) {
    val c = LocalContainer.current
    val user = LocalUser.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val counts by remember { c.repo.orderDao.observeCounts() }.collectAsState(initial = DataCounts(0, 0, 0, 0, 0))
    var dbSizeMb by remember { mutableStateOf(0.0) }
    var results by remember { mutableStateOf<List<BenchResult>>(emptyList()) }
    var running by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf("") }

    var products by remember { mutableStateOf(3000) }
    var stock by remember { mutableStateOf(4000) }
    var orders by remember { mutableStateOf(300_000) }
    var years by remember { mutableStateOf(5) }
    var customers by remember { mutableStateOf(15_000) }
    var confirmGenerate by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }

    var stressCount by remember { mutableStateOf(200) }
    var stressRunning by remember { mutableStateOf(false) }
    var stressDone by remember { mutableStateOf(0) }
    var stressResult by remember { mutableStateOf<StressResult?>(null) }
    var integrityRunning by remember { mutableStateOf(false) }
    var integrityStep by remember { mutableStateOf("") }
    var integrityProgress by remember { mutableStateOf(0f) }
    var integrityResults by remember { mutableStateOf<List<IntegrityResult>>(emptyList()) }
    var pendingImport by remember { mutableStateOf<android.net.Uri?>(null) }

    suspend fun runIntegrity() {
        integrityRunning = true
        integrityResults = emptyList()
        try {
            integrityResults = LoadTester.integrityCheck(c.db) { i, n, label ->
                c.appScope.launch(Dispatchers.Main) {
                    integrityStep = label
                    integrityProgress = i.toFloat() / n
                }
            }
        } catch (e: Exception) {
            ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
        } finally {
            integrityRunning = false
        }
    }

    LaunchedEffect(counts) {
        dbSizeMb = withContext(Dispatchers.IO) {
            val f = ctx.getDatabasePath(c.dbName)
            (f.length() + File(f.path + "-wal").length()) / 1_048_576.0
        }
    }

    /** Chạy một tác vụ tạo database demo ở nền, xong thì bật chế độ demo và khởi động lại */
    fun runDemoJob(doneMessage: String, work: suspend (android.content.Context, (Float, String) -> Unit) -> Unit) {
        val appCtx = ctx.applicationContext
        DemoJob.running = true
        DemoJob.error = null
        DemoJob.progress = 0f
        val wasDemo = c.isDemo
        if (wasDemo) {
            // Đang mở chính database demo -> đóng lại trước khi tạo mới
            c.logout()
            c.db.close()
        }
        c.appScope.launch {
            try {
                work(appCtx) { p, m ->
                    c.appScope.launch(Dispatchers.Main) {
                        DemoJob.progress = p
                        DemoJob.message = m
                    }
                }
                c.settings.setDemoMode(true)
                withContext(Dispatchers.Main) { appCtx.toast(doneMessage) }
                delay(1200)
                AppRestarter.restart(appCtx)
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    DemoJob.running = false
                    DemoJob.error = e.message ?: e.javaClass.simpleName
                }
                if (wasDemo) AppRestarter.restart(appCtx)
            }
        }
    }

    fun startGenerate() {
        val cfg = DemoConfig(products = products.coerceIn(10, 20_000), stockUnits = stock.coerceAtLeast(0),
            orders = orders.coerceIn(100, 2_000_000), years = years.coerceIn(1, 10), customers = customers.coerceIn(10, 200_000))
        runDemoJob(tr("Đã tạo dữ liệu demo. Ứng dụng sẽ khởi động lại.")) { appCtx, progress ->
            DemoDataGenerator.generate(appCtx, cfg, progress)
        }
    }

    fun startImport(uri: android.net.Uri) {
        runDemoJob(tr("Đã nhập database. Ứng dụng sẽ khởi động lại.")) { appCtx, progress ->
            DemoDataGenerator.importDatabase(appCtx, uri, progress)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingImport = uri
    }

    AppScaffold(title = tr("Kiểm tra hiệu năng"), onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ---------- Dữ liệu hiện tại ----------
            item {
                SectionCard(tr("Dữ liệu đang dùng")) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Chế độ"), modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (c.isDemo) Tag(tr("DỮ LIỆU DEMO"), ColorWarning) else Tag(tr("Dữ liệu thật"), ColorSuccess)
                    }
                    InfoRow(tr("Sản phẩm"), "%,d".format(counts.products))
                    InfoRow(tr("Khách hàng"), "%,d".format(counts.customers))
                    InfoRow(tr("Hóa đơn"), "%,d".format(counts.orders))
                    InfoRow(tr("Dòng hàng đã bán"), "%,d".format(counts.orderItems))
                    InfoRow(tr("Lô hàng"), "%,d".format(counts.batches))
                    InfoRow(tr("Dung lượng database"), "%.1f MB".format(dbSizeMb), bold = true)
                }
            }

            // ---------- Đo tốc độ ----------
            item {
                SectionCard(tr("Đo tốc độ trên máy này")) {
                    Text(
                        tr("Chạy đúng các truy vấn ứng dụng dùng khi mở từng màn hình. Kết quả phản ánh tốc độ thật trên điện thoại này (nên đo bằng bản Release)."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            running = true
                            results = emptyList()
                            scope.launch {
                                try {
                                    results = runBenchmark(c, user) { step = it }
                                } catch (e: Exception) {
                                    ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                                } finally {
                                    running = false
                                }
                            }
                        },
                        enabled = !running && !DemoJob.running,
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Default.Speed, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (running) tr("Đang đo...") else tr("Chạy đo tốc độ"))
                    }
                    if (running) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(step, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (results.isNotEmpty()) {
                item {
                    val slow = results.count { it.ms >= 600 }
                    val ok = results.count { it.ms in 150.0..599.99 }
                    SectionCard(tr("Kết quả")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Tag(tr("%s rất nhanh", results.size - slow - ok), ColorSuccess)
                            if (ok > 0) Tag(tr("%s ổn", ok), ColorWarning)
                            if (slow > 0) Tag(tr("%s chậm", slow), ColorDanger)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            tr("Dưới 150 ms: tức thì • 150–600 ms: hơi trễ nhưng chấp nhận được • Trên 600 ms: chậm"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        results.forEachIndexed { i, r ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            val color = when {
                                r.ms < 150 -> ColorSuccess
                                r.ms < 600 -> ColorWarning
                                else -> ColorDanger
                            }
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(r.name, style = MaterialTheme.typography.bodyMedium)
                                    Text(tr("%s dòng", "%,d".format(r.rows)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text("%.0f ms".format(r.ms), fontWeight = FontWeight.Bold, color = color)
                            }
                        }
                    }
                }
            }

            // ---------- Kiểm tra toàn vẹn dữ liệu ----------
            item {
                SectionCard(tr("Kiểm tra toàn vẹn dữ liệu")) {
                    Text(
                        tr("Đối chiếu 14 quy tắc nghiệp vụ trên toàn bộ dữ liệu: tồn kho khớp các lô, tiền hóa đơn khớp các dòng, giảm giá phân bổ đúng, giá vốn đúng lô đã xuất... Chỉ đọc, không thay đổi dữ liệu."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { scope.launch { runIntegrity() } },
                        enabled = !integrityRunning && !stressRunning && !DemoJob.running,
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Default.FactCheck, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (integrityRunning) tr("Đang kiểm tra...") else tr("Kiểm tra toàn vẹn"))
                    }
                    if (integrityRunning) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(progress = { integrityProgress }, modifier = Modifier.fillMaxWidth())
                        Text(integrityStep, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (integrityResults.isNotEmpty()) {
                        val failed = integrityResults.count { !it.ok }
                        Spacer(Modifier.height(10.dp))
                        if (failed == 0) Tag(tr("Tất cả %s quy tắc đều đạt", integrityResults.size), ColorSuccess)
                        else Tag(tr("%s quy tắc không đạt", failed), ColorDanger)
                        Spacer(Modifier.height(6.dp))
                        integrityResults.forEach { r ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    if (r.ok) Icons.Default.CheckCircle else Icons.Default.Error,
                                    null,
                                    tint = if (r.ok) ColorSuccess else ColorDanger,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(r.name, style = MaterialTheme.typography.bodyMedium)
                                    if (!r.ok) {
                                        Text(tr("%s bản ghi sai", "%,d".format(r.violations)), style = MaterialTheme.typography.labelSmall, color = ColorDanger)
                                    }
                                }
                                Text("%.0f ms".format(r.ms), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (failed > 0) {
                            Text(
                                tr("Hãy chụp màn hình này gửi cho người phát triển để tìm lỗi."),
                                style = MaterialTheme.typography.bodySmall,
                                color = ColorDanger
                            )
                        }
                    }
                }
            }

            // ---------- Bán thử tự động ----------
            item {
                SectionCard(tr("Bán thử tự động (kiểm tra chịu tải)")) {
                    Text(
                        tr("Tạo liên tiếp nhiều đơn bằng đúng chức năng thanh toán của ứng dụng (1–3 sản phẩm, có giảm giá, tích/đổi điểm), cứ 10 đơn hủy 1 đơn để kiểm tra hoàn kho. Xong tự kiểm tra toàn vẹn."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    if (!c.isDemo) {
                        Text(
                            tr("Chỉ chạy ở chế độ demo vì sẽ tạo đơn hàng thật. Hãy tạo hoặc nhập dữ liệu demo trước."),
                            style = MaterialTheme.typography.bodySmall,
                            color = ColorWarning
                        )
                    } else {
                        IntField(stressCount, { stressCount = it.coerceAtMost(5000) }, tr("Số đơn bán thử (tối đa 5.000)"))
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                stressRunning = true
                                stressResult = null
                                stressDone = 0
                                scope.launch {
                                    try {
                                        stressResult = LoadTester.stressSales(c.repo, user, stressCount.coerceAtLeast(1)) { n ->
                                            c.appScope.launch(Dispatchers.Main) { stressDone = n }
                                        }
                                        runIntegrity()
                                    } catch (e: Exception) {
                                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                                    } finally {
                                        stressRunning = false
                                    }
                                }
                            },
                            enabled = !stressRunning && !integrityRunning && stressCount > 0,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (stressRunning) tr("Đang bán thử %s / %s...", stressDone, stressCount) else tr("Bắt đầu bán thử"))
                        }
                        if (stressRunning) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { if (stressCount > 0) stressDone.toFloat() / stressCount else 0f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        stressResult?.let { r ->
                            Spacer(Modifier.height(10.dp))
                            InfoRow(tr("Đơn thành công"), "${r.succeeded} / ${r.requested}", if (r.errors == 0) ColorSuccess else ColorWarning, bold = true)
                            InfoRow(tr("Đơn đã hủy (kiểm tra hoàn kho)"), "${r.cancelled}")
                            InfoRow(tr("Thời gian thanh toán trung bình"), "%.0f ms".format(r.avgMs), if (r.avgMs < 300) ColorSuccess else ColorWarning)
                            InfoRow(tr("95% đơn nhanh hơn"), "%.0f ms".format(r.p95Ms))
                            InfoRow(tr("Đơn chậm nhất"), "%.0f ms".format(r.maxMs))
                            if (r.cancelled > 0) InfoRow(tr("Hủy đơn trung bình"), "%.0f ms".format(r.avgCancelMs))
                            InfoRow(tr("Tổng thời gian"), "%.1f s".format(r.totalSeconds))
                            if (r.errors > 0) {
                                Text(
                                    tr("%s đơn lỗi. Lỗi đầu tiên: %s", r.errors, r.firstError ?: ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ColorDanger
                                )
                            }
                        }
                    }
                }
            }

            // ---------- Dữ liệu demo ----------
            item {
                SectionCard(tr("Dữ liệu demo cỡ lớn")) {
                    Text(
                        tr("Tạo một database RIÊNG với số lượng lớn để thử sức chịu tải. Dữ liệu thật không bị thay đổi. Đăng nhập demo: admin / admin123."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(onClick = { products = 500; stock = 2000; orders = 20_000; years = 1; customers = 2_000 }, label = { Text(tr("Nhỏ")) })
                        AssistChip(onClick = { products = 1500; stock = 3000; orders = 100_000; years = 3; customers = 8_000 }, label = { Text(tr("Vừa")) })
                        AssistChip(onClick = { products = 3000; stock = 4000; orders = 300_000; years = 5; customers = 15_000 }, label = { Text(tr("Như cửa hàng của bạn")) })
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IntField(products, { products = it }, tr("Mã hàng"), Modifier.weight(1f))
                        IntField(stock, { stock = it }, tr("Tồn kho (SP)"), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IntField(orders, { orders = it }, tr("Hóa đơn"), Modifier.weight(1.3f))
                        IntField(years, { years = it }, tr("Số năm"), Modifier.weight(0.8f))
                        IntField(customers, { customers = it }, tr("Khách hàng"), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    if (DemoJob.running) {
                        LinearProgressIndicator(progress = { DemoJob.progress }, modifier = Modifier.fillMaxWidth().height(8.dp))
                        Spacer(Modifier.height(4.dp))
                        Text(DemoJob.message, style = MaterialTheme.typography.bodySmall)
                        Text(
                            tr("Đừng tắt ứng dụng. Ứng dụng sẽ tự khởi động lại khi xong."),
                            style = MaterialTheme.typography.labelSmall,
                            color = ColorWarning
                        )
                    } else {
                        Button(onClick = { confirmGenerate = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Icon(Icons.Default.Storage, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (c.isDemo) tr("Tạo lại dữ liệu demo") else tr("Tạo dữ liệu demo"))
                        }
                    }
                    if (!DemoJob.running) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { importLauncher.launch(arrayOf("application/octet-stream", "application/x-sqlite3", "application/vnd.sqlite3", "*/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.UploadFile, null)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Nhập database từ máy tính (.db)"))
                        }
                        Text(
                            tr("Dùng file bench.db tạo bằng công cụ tools/benchmark trên máy tính. Chép file vào điện thoại (USB, Google Drive...) rồi chọn."),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DemoJob.error?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(tr("Lỗi: %s", it), color = ColorDanger, style = MaterialTheme.typography.bodySmall)
                    }
                    if (c.isDemo && !DemoJob.running) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { confirmExit = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = ColorDanger)
                        ) {
                            Icon(Icons.Default.Logout, null)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Thoát demo, quay về dữ liệu thật"))
                        }
                    }
                }
            }
        }
    }

    if (confirmGenerate) {
        AlertDialog(
            onDismissRequest = { confirmGenerate = false },
            icon = { Icon(Icons.Default.Storage, null) },
            title = { Text(tr("Tạo dữ liệu demo?")) },
            text = {
                Text(
                    tr("Sẽ tạo %s mã hàng, %s hóa đơn trong %s năm vào database riêng. Có thể mất 1–5 phút tùy máy. Xong ứng dụng tự khởi động lại ở chế độ demo.",
                        "%,d".format(products), "%,d".format(orders), years)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmGenerate = false
                    startGenerate()
                }) { Text(tr("Tạo")) }
            },
            dismissButton = { TextButton(onClick = { confirmGenerate = false }) { Text(tr("Hủy")) } }
        )
    }
    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImport = null },
            icon = { Icon(Icons.Default.UploadFile, null) },
            title = { Text(tr("Nhập database vào chế độ demo?")) },
            text = {
                Text(tr("Dữ liệu trong file sẽ được chép vào database demo (dữ liệu thật không bị ảnh hưởng). File 150 MB mất khoảng 1–3 phút. Xong ứng dụng tự khởi động lại, đăng nhập admin / admin123."))
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingImport = null
                    startImport(uri)
                }) { Text(tr("Nhập")) }
            },
            dismissButton = { TextButton(onClick = { pendingImport = null }) { Text(tr("Hủy")) } }
        )
    }
    if (confirmExit) {
        var deleteDemo by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text(tr("Thoát chế độ demo")) },
            text = {
                Column {
                    Text(tr("Ứng dụng sẽ khởi động lại với dữ liệu thật của cửa hàng."))
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = deleteDemo, onCheckedChange = { deleteDemo = it })
                        Text(tr("Xóa dữ liệu demo để giải phóng bộ nhớ"))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    c.settings.setDemoMode(false)
                    if (deleteDemo) c.settings.requestDeleteDemo()
                    AppRestarter.restart(ctx.applicationContext)
                }) { Text(tr("Thoát demo")) }
            },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text(tr("Hủy")) } }
        )
    }
}
