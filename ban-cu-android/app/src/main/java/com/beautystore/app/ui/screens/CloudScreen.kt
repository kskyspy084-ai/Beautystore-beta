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
import com.beautystore.app.CloudDefaults
import com.beautystore.app.cloud.SupabaseApi
import com.beautystore.app.i18n.tr
import com.beautystore.app.util.AppRestarter

@Composable
fun CloudScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = c.settings
    val cloud = c.cloud
    val isAdmin = LocalUser.current.role == Role.ADMIN

    var url by remember { mutableStateOf(settings.cloudUrl) }
    var key by remember { mutableStateOf(settings.cloudKey) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var uploadProgress by remember { mutableStateOf("") }
    var confirmEnable by remember { mutableStateOf(false) }
    var confirmDisable by remember { mutableStateOf(false) }
    var confirmUpload by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    fun runTask(block: suspend () -> Unit) {
        busy = true
        message = null
        scope.launch {
            try {
                block()
            } catch (e: Exception) {
                message = e.message ?: tr("Có lỗi xảy ra")
                uploadProgress = ""
                ctx.toast(message ?: "")   // hiện ngay, không bị khuất cuối màn hình
            } finally {
                busy = false
            }
        }
    }

    AppScaffold(title = tr("Kết nối máy chủ"), onBack = { nav.popBackStack() }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ---------- Trạng thái ----------
            item {
                SectionCard(tr("Trạng thái")) {
                    if (cloud != null) {
                        Tag(tr("Đang dùng máy chủ"), ColorSuccess)
                        Spacer(Modifier.height(8.dp))
                        InfoRow(tr("Máy chủ"), settings.cloudUrl.removePrefix("https://"))
                        InfoRow(
                            tr("Đồng bộ gần nhất"),
                            if (settings.lastSyncAt > 0) settings.lastSyncAt.dateTime() else tr("Chưa đồng bộ")
                        )
                        if (cloud.syncing) InfoRow(tr("Đang đồng bộ"), cloud.progress.ifBlank { "..." })
                        cloud.lastError?.let { Text(tr("Lỗi đồng bộ: %s", it), color = ColorDanger, style = MaterialTheme.typography.bodySmall) }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            tr("Dữ liệu tự đồng bộ mỗi 15 giây. Bán hàng, nhập kho, hủy đơn... được thực hiện trên máy chủ nên cần có mạng."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        FilledTonalButton(onClick = { runTask { cloud.pull(); ctx.toast(tr("Đã đồng bộ")) } }, enabled = !busy) {
                            Icon(Icons.Default.Sync, null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Đồng bộ ngay"))
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { confirmReset = true }, enabled = !busy) {
                            Icon(Icons.Default.CloudDownload, null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Tải lại toàn bộ dữ liệu từ máy chủ"))
                        }
                        Text(
                            tr("Dùng khi dữ liệu trên máy chủ vừa được làm sạch / xóa hàng loạt, hoặc máy này hiện dữ liệu không khớp."),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Tag(tr("Chỉ lưu trong máy"), MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            tr("Kết nối máy chủ Supabase để dùng chung dữ liệu giữa nhiều điện thoại và bản web. Xem hướng dẫn trong thư mục server/ của dự án."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // ---------- Cấu hình ----------
            if (cloud == null) {
                item {
                    SectionCard(tr("Cấu hình máy chủ")) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                url, { url = it.trim() }, label = { Text(tr("Địa chỉ (Project URL)")) },
                                placeholder = { Text("https://xxxx.supabase.co") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                key, { key = it.trim() }, label = { Text(tr("Khóa anon (anon public key)")) },
                                singleLine = true, modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    runTask {
                                        SupabaseApi(settings).ping(url, key)
                                        message = tr("Kết nối thành công")
                                    }
                                }, enabled = !busy && url.startsWith("https://") && key.isNotBlank()) { Text(tr("Kiểm tra kết nối")) }
                                Button(
                                    onClick = { confirmEnable = true },
                                    enabled = !busy && isAdmin && url.startsWith("https://") && key.isNotBlank()
                                ) { Text(tr("Bật chế độ máy chủ")) }
                            }
                            if (url != CloudDefaults.URL || key != CloudDefaults.KEY) {
                                TextButton(onClick = { url = CloudDefaults.URL; key = CloudDefaults.KEY }) {
                                    Text(tr("Dùng máy chủ mặc định"))
                                }
                            }
                            if (!isAdmin) Text(tr("Chỉ quản trị viên được thay đổi kết nối."), style = MaterialTheme.typography.labelSmall, color = ColorWarning)
                        }
                    }
                }
            } else {
                // ---------- Đẩy dữ liệu lên (lần đầu) ----------
                if (isAdmin) {
                    item {
                        SectionCard(tr("Đẩy dữ liệu trong máy lên máy chủ")) {
                            Text(
                                tr("Dùng MỘT LẦN khi bắt đầu: chép toàn bộ sản phẩm, lô hàng, khách hàng, hóa đơn... đang có trong máy (chế độ chỉ trong máy) lên máy chủ, giữ nguyên lịch sử. Máy chủ phải còn trống."),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { confirmUpload = true }, enabled = !busy) {
                                Icon(Icons.Default.CloudUpload, null)
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Đẩy dữ liệu lên"))
                            }
                            if (uploadProgress.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text(uploadProgress, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                item {
                    SectionCard(tr("Ngắt kết nối")) {
                        Text(
                            tr("Quay về chế độ chỉ trong máy (dữ liệu cũ trong máy vẫn còn nguyên). Dữ liệu trên máy chủ không bị xóa."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { confirmDisable = true }, enabled = !busy && isAdmin) { Text(tr("Tắt chế độ máy chủ")) }
                    }
                }
            }
            message?.let { m ->
                item { Text(m, color = if (m == tr("Kết nối thành công")) ColorSuccess else ColorDanger) }
            }
        }
    }

    if (confirmEnable) {
        ConfirmDialog(
            title = tr("Bật chế độ máy chủ?"),
            message = tr("Ứng dụng sẽ khởi động lại và dùng dữ liệu trên máy chủ. Dữ liệu trong máy được giữ nguyên (có thể đẩy lên máy chủ sau khi đăng nhập). Bạn cần đăng ký / đăng nhập tài khoản máy chủ."),
            confirmText = tr("Bật"),
            onConfirm = {
                settings.saveCloudConfig(url, key)
                settings.syncCursors = ""
                settings.setCloudEnabled(true)
                AppRestarter.restart(ctx)
            },
            onDismiss = { confirmEnable = false }
        )
    }
    if (confirmDisable) {
        ConfirmDialog(
            title = tr("Tắt chế độ máy chủ?"),
            message = tr("Ứng dụng sẽ khởi động lại và dùng dữ liệu trong máy."),
            confirmText = tr("Tắt"),
            onConfirm = {
                scope.launch {
                    cloud?.api?.signOut()
                    settings.setCloudEnabled(false)
                    AppRestarter.restart(ctx)
                }
            },
            onDismiss = { confirmDisable = false }
        )
    }
    if (confirmUpload) {
        ConfirmDialog(
            title = tr("Đẩy dữ liệu lên máy chủ?"),
            message = tr("Toàn bộ dữ liệu trong máy sẽ được chép lên máy chủ. Có thể mất vài phút với dữ liệu lớn, đừng tắt ứng dụng."),
            confirmText = tr("Đẩy lên"),
            onConfirm = {
                confirmUpload = false
                cloud?.let { cs ->
                    runTask {
                        cs.uploadLocalData { p -> scope.launch { uploadProgress = p } }
                        uploadProgress = ""
                        ctx.toast(tr("Đã đẩy dữ liệu lên máy chủ"))
                    }
                }
            },
            onDismiss = { confirmUpload = false }
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            icon = { Icon(Icons.Default.CloudDownload, null) },
            title = { Text(tr("Tải lại toàn bộ dữ liệu?")) },
            text = {
                Text(
                    tr("Máy này sẽ xóa bản sao dữ liệu đang lưu và tải lại toàn bộ từ máy chủ. Dữ liệu trên máy chủ KHÔNG bị ảnh hưởng. Giỏ hàng đang dở sẽ bị xóa; ảnh chụp chưa đưa lên máy chủ sẽ không còn gắn với sản phẩm.")
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    val cs = c.cloud
                    if (cs != null) runTask {
                        c.cart.clear()
                        cs.resetLocalAndPull()
                        ctx.toast(tr("Đã tải lại toàn bộ dữ liệu từ máy chủ"))
                    }
                }) { Text(tr("Tải lại")) }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(tr("Hủy")) } }
        )
    }
}
