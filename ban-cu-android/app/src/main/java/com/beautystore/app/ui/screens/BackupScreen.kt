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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.beautystore.app.i18n.tr

@Composable
fun BackupScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val bm = c.backup
    val isAdminUser = LocalUser.current.role == Role.ADMIN

    // Chỉ đếm trong database, không nạp danh sách
    val counts by remember { c.repo.orderDao.observeCounts() }.collectAsState(initial = DataCounts(0, 0, 0, 0, 0))

    var busy by remember { mutableStateOf(false) }
    var lastFileBackup by remember { mutableStateOf(bm.lastFileBackupAt) }
    var localFiles by remember { mutableStateOf(bm.localBackups()) }
    var pending by remember { mutableStateOf<BackupPreview?>(null) }
    var deleting by remember { mutableStateOf<LocalBackup?>(null) }

    fun refresh() {
        localFiles = bm.localBackups()
        lastFileBackup = bm.lastFileBackupAt
    }

    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    val d = bm.backupToUri(uri)
                    ctx.toast(tr("Đã sao lưu: %s", d.summary()))
                    refresh()
                } catch (e: Exception) {
                    ctx.toast(tr("Sao lưu thất bại: %s", e.message))
                } finally {
                    busy = false
                }
            }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    if (c.isCloud) error(tr("Ở chế độ máy chủ, dữ liệu gốc nằm trên máy chủ nên không khôi phục bản sao lưu vào máy được."))
                    pending = bm.readFromUri(uri)
                } catch (e: Exception) {
                    ctx.toast(e.message ?: tr("File sao lưu không hợp lệ"))
                } finally {
                    busy = false
                }
            }
        }
    }

    val daysSinceBackup = if (lastFileBackup == 0L) -1L else (System.currentTimeMillis() - lastFileBackup) / DateUtils.DAY

    AppScaffold(title = tr("Sao lưu & khôi phục"), onBack = { nav.popBackStack() }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Chế độ máy chủ: sao lưu / khôi phục toàn bộ dữ liệu trên máy chủ (dùng chung file với web, iOS)
                if (c.isCloud && isAdminUser) {
                    item { ServerBackupCard() }
                }
                item {
                    SectionCard(tr("Dữ liệu hiện tại")) {
                        InfoRow(tr("Sản phẩm"), "${counts.products}")
                        InfoRow(tr("Khách hàng"), "${counts.customers}")
                        InfoRow(tr("Đơn hàng"), "${counts.orders}")
                        InfoRow(tr("Lô hàng"), "${counts.batches}")
                        HorizontalDivider(Modifier.padding(vertical = 6.dp))
                        InfoRow(
                            tr("Sao lưu ra file gần nhất"),
                            if (lastFileBackup == 0L) tr("Chưa từng sao lưu") else lastFileBackup.dateTime(),
                            if (daysSinceBackup < 0 || daysSinceBackup > 7) ColorDanger else ColorSuccess,
                            bold = true
                        )
                        if (daysSinceBackup < 0 || daysSinceBackup > 7) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                tr("Nên sao lưu ra Google Drive ít nhất mỗi tuần. Nếu mất máy hoặc gỡ ứng dụng, dữ liệu chỉ lấy lại được từ file sao lưu."),
                                style = MaterialTheme.typography.bodySmall,
                                color = ColorDanger
                            )
                        }
                    }
                }

                item {
                    SectionCard(tr("Sao lưu ra file")) {
                        Text(
                            tr("Tạo một file nén (.zip) chứa toàn bộ dữ liệu và ảnh sản phẩm. Dù có hàng trăm nghìn hóa đơn vẫn sao lưu nhanh, không làm treo máy. ") +
                                tr("Ở màn hình chọn nơi lưu, chọn Google Drive để giữ bản sao an toàn ngoài điện thoại."),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                createLauncher.launch("BeautyStore_saoluu_$stamp.zip")
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Default.CloudUpload, null)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Sao lưu ngay"))
                        }
                    }
                }

                item {
                    SectionCard(tr("Khôi phục từ file")) {
                        Text(
                            tr("Chọn file sao lưu BeautyStore (.zip, hoặc .json của bản cũ) để khôi phục. Toàn bộ dữ liệu hiện tại sẽ được thay thế, ") +
                                tr("ứng dụng tự giữ một bản sao trên máy trước khi khôi phục để có thể hoàn tác."),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { openLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/json", "application/octet-stream", "text/plain")) },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Default.FolderOpen, null)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Chọn file sao lưu"))
                        }
                    }
                }

                item {
                    SectionCard(tr("Bản sao lưu trên máy")) {
                        Text(
                            tr("Ứng dụng tự sao lưu mỗi ngày khi mở và giữ %s bản gần nhất. ", BackupManager.KEEP_LOCAL) +
                                tr("Các bản này nằm trong bộ nhớ riêng của ứng dụng và sẽ mất nếu gỡ ứng dụng."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        FilledTonalButton(
                            onClick = {
                                busy = true
                                scope.launch {
                                    try {
                                        bm.backupToLocal()
                                        ctx.toast(tr("Đã tạo bản sao lưu trên máy"))
                                        refresh()
                                    } catch (e: Exception) {
                                        ctx.toast(tr("Sao lưu thất bại: %s", e.message))
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Backup, null)
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Tạo bản sao lưu trên máy"))
                        }
                        Spacer(Modifier.height(8.dp))
                        if (localFiles.isEmpty()) {
                            Text(tr("Chưa có bản sao lưu nào"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        localFiles.forEachIndexed { i, lb ->
                            if (i > 0) HorizontalDivider()
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.PhoneAndroid, null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(lb.createdAt.dateTime(), fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${BackupManager.kindLabel(lb.kind)} • ${"%.1f".format(lb.sizeKb)} KB",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        busy = true
                                        scope.launch {
                                            try {
                                                if (c.isCloud) error(tr("Ở chế độ máy chủ, dữ liệu gốc nằm trên máy chủ nên không khôi phục bản sao lưu vào máy được."))
                                                pending = bm.readFromFile(lb.file)
                                            } catch (e: Exception) {
                                                ctx.toast(e.message ?: tr("File sao lưu không hợp lệ"))
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    enabled = !busy
                                ) { Icon(Icons.Default.Restore, tr("Khôi phục bản này"), tint = MaterialTheme.colorScheme.primary) }
                                IconButton(onClick = { deleting = lb }, enabled = !busy) {
                                    Icon(Icons.Default.Delete, tr("Xóa"), tint = ColorDanger)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pending?.let { d ->
        AlertDialog(
            onDismissRequest = { if (!busy) pending = null },
            icon = { Icon(Icons.Default.Restore, null) },
            title = { Text(tr("Khôi phục dữ liệu?")) },
            text = {
                Column {
                    Text(tr("Bản sao lưu lúc %s", d.createdAt.dateTime()), fontWeight = FontWeight.SemiBold)
                    Text(tr("Gồm: %s", d.summary))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        tr("Toàn bộ dữ liệu hiện tại sẽ bị thay thế. Sau khi khôi phục bạn cần đăng nhập lại bằng tài khoản có trong bản sao lưu."),
                        color = ColorDanger
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        busy = true
                        if (d is BackupPreview.Full) {
                            // Định dạng mới: thay file database. Đóng các màn hình đang đọc dữ liệu trước,
                            // chạy khôi phục ở phạm vi nền của ứng dụng rồi khởi động lại.
                            val appCtx = ctx.applicationContext
                            c.logout()
                            c.appScope.launch {
                                val msg = try {
                                    bm.restore(d)
                                    tr("Khôi phục thành công. Ứng dụng sẽ khởi động lại.")
                                } catch (e: Exception) {
                                    tr("Khôi phục thất bại, dữ liệu cũ được giữ nguyên: %s", e.message)
                                }
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { appCtx.toast(msg) }
                                kotlinx.coroutines.delay(1500)
                                AppRestarter.restart(appCtx)
                            }
                            return@TextButton
                        }
                        scope.launch {
                            try {
                                val needRestart = bm.restore(d)
                                if (needRestart) {
                                    AppRestarter.restart(ctx)
                                } else {
                                    c.repo.reconcileOpeningBatches()
                                    ctx.toast(tr("Khôi phục thành công. Vui lòng đăng nhập lại."))
                                    pending = null
                                    c.logout()
                                }
                            } catch (e: Exception) {
                                ctx.toast(tr("Khôi phục thất bại, dữ liệu cũ được giữ nguyên: %s", e.message))
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy
                ) { Text(tr("Khôi phục"), color = ColorDanger) }
            },
            dismissButton = { TextButton(onClick = { pending = null }, enabled = !busy) { Text(tr("Hủy")) } }
        )
    }

    deleting?.let { lb ->
        ConfirmDialog(
            title = tr("Xóa bản sao lưu"),
            message = tr("Xóa bản sao lưu lúc %s?", lb.createdAt.dateTime()),
            confirmText = tr("Xóa"),
            onConfirm = {
                bm.deleteLocal(lb.file)
                refresh()
            },
            onDismiss = { deleting = null }
        )
    }
}
