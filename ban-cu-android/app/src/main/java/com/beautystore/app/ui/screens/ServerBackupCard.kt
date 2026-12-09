package com.beautystore.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.beautystore.app.LocalContainer
import com.beautystore.app.LocalUser
import com.beautystore.app.cloud.ServerBackup
import com.beautystore.app.i18n.tr
import com.beautystore.app.ui.components.*
import com.beautystore.app.ui.theme.*
import com.beautystore.app.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Sao lưu & khôi phục TOÀN BỘ dữ liệu trên máy chủ (chỉ hiện ở chế độ máy chủ, chỉ quản trị viên).
 * File .json.gz dùng chung với bản web và app iOS.
 */
@Composable
fun ServerBackupCard() {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val user = LocalUser.current
    val cloud = c.cloud ?: return
    val api = cloud.api

    var busy by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    var progressValue by remember { mutableFloatStateOf(0f) }
    var picked by remember { mutableStateOf<Pair<Uri, ServerBackup.Preview>?>(null) }
    var pickedName by remember { mutableStateOf("") }
    var compare by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var result by remember { mutableStateOf<Map<String, Int>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var safetyFiles by remember { mutableStateOf(ServerBackup.localFiles(ctx.filesDir)) }

    fun progress(t: String, v: Float) { progressText = t; progressValue = v.coerceIn(0f, 1f) }

    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gzip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true; error = null; result = null
        scope.launch {
            try {
                val counts = ctx.contentResolver.openOutputStream(uri, "w")!!.use { out ->
                    ServerBackup.export(api, out, user.username) { t, v -> progress(t, v) }
                }
                ctx.toast(tr("Đã sao lưu: %s sản phẩm, %s hóa đơn, %s khách hàng",
                    counts["products"] ?: 0, counts["orders"] ?: 0, counts["customers"] ?: 0))
            } catch (e: Exception) {
                error = tr("Sao lưu không thành công: %s", e.message)
            } finally { busy = false }
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true; error = null; result = null; compare = emptyMap()
        scope.launch {
            try {
                progress(tr("Đang đọc file..."), 0f)
                val p = ServerBackup.preview { ctx.contentResolver.openInputStream(uri)!! }
                pickedName = uri.lastPathSegment?.substringAfterLast('/') ?: "saoluu.json.gz"
                picked = uri to p
                compare = ServerBackup.currentCounts(api)
            } catch (e: Exception) {
                error = e.message ?: tr("File sao lưu không hợp lệ")
            } finally { busy = false }
        }
    }

    fun doRestore(uri: Uri, p: ServerBackup.Preview) {
        busy = true; error = null; result = null
        scope.launch {
            try {
                // 1. Luôn sao lưu dữ liệu hiện tại vào máy trước, phòng khi chọn nhầm file
                val safety = File(ServerBackup.localDir(ctx.filesDir), ServerBackup.fileName("beautystore-truoc-khoi-phuc"))
                withContext(Dispatchers.IO) {
                    safety.outputStream().use { out ->
                        ServerBackup.export(api, out, user.username) { t, v -> progress(tr("Bước 1/2: ") + t, v) }
                    }
                    // Giữ 5 bản gần nhất
                    ServerBackup.localFiles(ctx.filesDir).drop(5).forEach { it.delete() }
                }
                safetyFiles = ServerBackup.localFiles(ctx.filesDir)
                // 2. Thay toàn bộ dữ liệu trên máy chủ
                result = ServerBackup.restore(api, { ctx.contentResolver.openInputStream(uri)!! }, p, pickedName) { t, v ->
                    progress(tr("Bước 2/2: ") + t, v)
                }
                picked = null
                ctx.toast(tr("Khôi phục xong. Đang tải lại dữ liệu..."))
                // Máy chủ đã đổi mã phiên dữ liệu: xóa bản sao trong máy và tải lại toàn bộ
                try { cloud.pull(settle = false) } catch (_: Exception) {}
            } catch (e: Exception) {
                error = tr("Khôi phục bị dừng: %s. Dữ liệu trên máy chủ có thể chưa đầy đủ. Hãy chọn lại file và khôi phục lần nữa (an toàn khi làm lại), hoặc khôi phục bản \"beautystore-truoc-khoi-phuc\" bên dưới.", e.message)
                safetyFiles = ServerBackup.localFiles(ctx.filesDir)
            } finally { busy = false }
        }
    }

    SectionCard(tr("Sao lưu toàn bộ máy chủ")) {
        Text(
            tr("Tải toàn bộ dữ liệu trên máy chủ (sản phẩm, lô, tồn kho, hóa đơn, khách hàng, điểm, nhà cung cấp, khuyến mại, cài đặt) thành một file .json.gz. ") +
                tr("Chọn Google Drive hoặc thư mục Tải xuống để giữ bản sao ngoài điện thoại. File dùng chung với bản web và app iPhone."),
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { createLauncher.launch(ServerBackup.fileName()) },
            enabled = !busy, modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Icon(Icons.Default.CloudDownload, null); Spacer(Modifier.width(8.dp)); Text(tr("Sao lưu máy chủ về file"))
        }
        Spacer(Modifier.height(14.dp))
        Text(tr("Khôi phục máy chủ từ file"), fontWeight = FontWeight.SemiBold)
        Text(
            tr("Thay TOÀN BỘ dữ liệu trên máy chủ bằng dữ liệu trong file, mọi máy (Android, iPhone, web) đều nhận dữ liệu mới. ") +
                tr("Tài khoản đăng nhập giữ nguyên. App tự sao lưu dữ liệu hiện tại trước khi khôi phục. Nên làm khi cửa hàng tạm ngừng bán."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { openLauncher.launch(arrayOf("application/gzip", "application/x-gzip", "application/json", "application/octet-stream", "*/*")) },
            enabled = !busy, modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text(tr("Chọn file sao lưu máy chủ"))
        }

        if (busy) {
            Spacer(Modifier.height(10.dp))
            Text(progressText, style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { progressValue }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
            Text(tr("Giữ màn hình này mở cho tới khi xong."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = ColorDanger, style = MaterialTheme.typography.bodySmall)
        }
        result?.let { r ->
            Spacer(Modifier.height(8.dp))
            Text(tr("✅ Khôi phục xong"), color = ColorSuccess, fontWeight = FontWeight.SemiBold)
            ServerBackup.RESTORE_TABLES.forEach { t -> if ((r[t] ?: 0) > 0) InfoRow(tr(ServerBackup.label(t)), "${r[t]}") }
        }

        if (safetyFiles.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(tr("Bản tự sao lưu trước khi khôi phục"), fontWeight = FontWeight.SemiBold)
            safetyFiles.forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, style = MaterialTheme.typography.bodySmall)
                        Text(f.lastModified().dateTime() + " • ${f.length() / 1024} KB", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { shareFile(ctx, f) }) { Icon(Icons.Default.Share, tr("Chia sẻ")) }
                }
            }
        }
    }

    picked?.let { (uri, p) ->
        var word by remember(uri) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!busy) picked = null },
            title = { Text(tr("Khôi phục máy chủ?")) },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    Text(pickedName, fontWeight = FontWeight.SemiBold)
                    Text(
                        tr("Tạo lúc %s", p.createdAt?.dateTime() ?: "?") + (if (p.createdBy.isNotBlank()) " • ${p.createdBy}" else ""),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(6.dp))
                    (ServerBackup.RESTORE_TABLES + ServerBackup.REFERENCE_TABLES).forEach { t ->
                        p.counts[t]?.let { n ->
                            InfoRow(tr(ServerBackup.label(t)), "$n" + (compare[t]?.let { "  (" + tr("hiện %s", it) + ")" } ?: ""))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(tr("Gõ %s để xác nhận thay toàn bộ dữ liệu hiện tại:", ServerBackup.CONFIRM), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(value = word, onValueChange = { word = it }, singleLine = true, placeholder = { Text(ServerBackup.CONFIRM) })
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { doRestore(uri, p) },
                    enabled = !busy && word.trim().uppercase() == ServerBackup.CONFIRM
                ) { Text(tr("Khôi phục"), color = ColorDanger) }
            },
            dismissButton = { TextButton(onClick = { picked = null }, enabled = !busy) { Text(tr("Hủy")) } }
        )
    }
}

private fun shareFile(ctx: Context, f: File) {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/gzip"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(send, tr("Lưu / gửi bản sao lưu")))
}
