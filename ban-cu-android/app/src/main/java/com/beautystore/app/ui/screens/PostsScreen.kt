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
import com.beautystore.app.cloud.CloudPost
import com.beautystore.app.i18n.tr

private const val POST_DAY = 86_400_000L

/** Soạn tin / banner hiển thị trên app khách hàng (chế độ máy chủ) */
@Composable
fun PostsScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cloud = c.cloud
    var posts by remember { mutableStateOf<List<CloudPost>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var editing by remember { mutableStateOf<CloudPost?>(null) }
    var deleting by remember { mutableStateOf<CloudPost?>(null) }

    LaunchedEffect(tick) {
        if (cloud == null) return@LaunchedEffect
        try { posts = cloud.posts(); error = null } catch (e: Exception) { error = e.message }
    }

    AppScaffold(
        title = tr("Bài đăng & banner"),
        onBack = { nav.popBackStack() },
        floatingActionButton = {
            if (cloud != null) {
                ExtendedFloatingActionButton(
                    onClick = { editing = CloudPost() },
                    icon = { Icon(Icons.Default.Add, null) },
                    text = { Text(tr("Bài mới")) }
                )
            }
        }
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (cloud == null) {
                item { EmptyState(tr("Bài đăng hiện trên app khách hàng nên cần chế độ máy chủ (Thêm › Kết nối máy chủ).")) }
                return@LazyColumn
            }
            item {
                Text(
                    tr("Banner hiện ở trang chủ app khách; tin hiện ở mục \"Tin từ shop\" trong tab Ưu đãi."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val list = posts
            when {
                list == null && error != null -> item {
                    Column {
                        Text(error ?: "", color = ColorDanger)
                        TextButton(onClick = { tick++ }) { Text(tr("Thử lại")) }
                    }
                }
                list == null -> item { LoadingBox() }
                list.isEmpty() -> item { EmptyState(tr("Chưa có bài đăng. Tạo banner hoặc tin để khách thấy trên app.")) }
                else -> items(list, key = { it.id }) { p ->
                    val now = System.currentTimeMillis()
                    val showing = p.published && (p.startAt == null || p.startAt <= now) && (p.endAt == null || p.endAt >= now)
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(Modifier.fillMaxWidth().clickable { editing = p }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row {
                                    Tag(if (p.kind == "BANNER") tr("Banner") else tr("Tin"), MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(6.dp))
                                    Tag(if (showing) tr("Đang hiển thị") else tr("Không hiển thị"), if (showing) ColorSuccess else MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.width(6.dp))
                                    Tag(
                                        if (p.customerIds.isEmpty()) tr("Tất cả khách") else tr("Gửi riêng %s khách", p.customerIds.size),
                                        if (p.customerIds.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else ColorWarning
                                    )
                                }
                                Text(p.title, fontWeight = FontWeight.SemiBold)
                                if (p.body.isNotBlank()) Text(p.body, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(
                                    p.createdAt.date() + (p.endAt?.let { " • " + tr("đến %s", it.date()) } ?: ""),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { deleting = p }) { Icon(Icons.Default.Delete, tr("Xóa")) }
                        }
                    }
                }
            }
        }
    }

    editing?.let { p ->
        PostDialog(p, onDismiss = { editing = null }) { saved ->
            scope.launch {
                try {
                    cloud?.savePost(saved)
                    ctx.toast(tr("Đã lưu bài đăng"))
                    editing = null
                    tick++
                } catch (e: Exception) {
                    ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                }
            }
        }
    }
    deleting?.let { p ->
        ConfirmDialog(
            title = tr("Xóa bài đăng"),
            message = tr("Xóa \"%s\"? Bài sẽ không còn hiện trên app khách.", p.title),
            confirmText = tr("Xóa"),
            onConfirm = {
                scope.launch {
                    try { cloud?.deletePost(p.id); tick++ } catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) }
                    deleting = null
                }
            },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun PostDialog(initial: CloudPost, onDismiss: () -> Unit, onSave: (CloudPost) -> Unit) {
    val ctx = LocalContext.current
    val c = LocalContainer.current
    // ----- Đối tượng: tất cả khách / khách được chọn -----
    val allCustomers by remember { c.repo.customerDao.observeAll() }.collectAsState(initial = emptyList())
    var selectedOnly by remember { mutableStateOf(initial.customerIds.isNotEmpty()) }
    val selectedIds = remember { mutableStateListOf<Long>().apply { addAll(initial.customerIds) } }
    var custQuery by remember { mutableStateOf("") }
    val byId = remember(allCustomers) { allCustomers.associateBy { it.id } }
    val matches = remember(allCustomers, custQuery, selectedIds.size) {
        val q = custQuery.trim()
        if (q.length < 2) emptyList()
        else allCustomers.filter { (it.name.contains(q, true) || it.phone.contains(q)) && it.id !in selectedIds }.take(8)
    }
    var kind by remember { mutableStateOf(initial.kind) }
    var title by remember { mutableStateOf(initial.title) }
    var body by remember { mutableStateOf(initial.body) }
    var published by remember { mutableStateOf(initial.published) }
    var limited by remember { mutableStateOf(initial.startAt != null || initial.endAt != null) }
    var start by remember { mutableStateOf(initial.startAt?.let { DateUtils.startOfDay(it) } ?: DateUtils.startOfDay(System.currentTimeMillis())) }
    var end by remember { mutableStateOf(initial.endAt?.let { DateUtils.startOfDay(it) } ?: (DateUtils.startOfDay(System.currentTimeMillis()) + 7 * POST_DAY)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) tr("Bài mới") else tr("Sửa bài đăng")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = kind == "BANNER", onClick = { kind = "BANNER" }, label = { Text(tr("Banner trang chủ")) })
                    FilterChip(selected = kind == "NEWS", onClick = { kind = "NEWS" }, label = { Text(tr("Tin từ shop")) })
                }
                OutlinedTextField(title, { title = it.take(80) }, label = { Text(tr("Tiêu đề")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(body, { body = it.take(2000) }, label = { Text(tr("Nội dung")) }, minLines = 3, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Hiển thị trên app khách"), Modifier.weight(1f))
                    Switch(checked = published, onCheckedChange = { published = it })
                }
                Text(tr("Ai thấy bài này"), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !selectedOnly, onClick = { selectedOnly = false }, label = { Text(tr("Tất cả khách")) })
                    FilterChip(selected = selectedOnly, onClick = { selectedOnly = true }, label = { Text(tr("Khách được chọn")) })
                }
                if (selectedOnly) {
                    Text(
                        tr("Chỉ khách đã xác minh tài khoản app mới thấy bài riêng."),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val month = java.time.LocalDate.now().monthValue
                    val birthdayIds = allCustomers.filter { Birthday.isThisMonth(it.birthday, month) }.map { it.id }
                    if (birthdayIds.isNotEmpty()) {
                        OutlinedButton(onClick = { birthdayIds.forEach { if (it !in selectedIds) selectedIds.add(it) } }) {
                            Text(tr("🎂 Thêm %s khách sinh nhật tháng %s", birthdayIds.size, month))
                        }
                    }
                    OutlinedTextField(
                        custQuery, { custQuery = it }, label = { Text(tr("Tìm khách (tên hoặc số điện thoại)")) },
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    matches.forEach { cu ->
                        Row(
                            Modifier.fillMaxWidth().clickable { selectedIds.add(cu.id); custQuery = "" }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.PersonAdd, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("${cu.name} • ${cu.phone}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (selectedIds.isEmpty()) {
                        Text(tr("Chưa chọn khách nào"), color = ColorDanger, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(tr("Đã chọn %s khách", selectedIds.size), style = MaterialTheme.typography.labelLarge)
                        selectedIds.toList().forEach { id ->
                            val cu = byId[id]
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(cu?.let { "${it.name} • ${it.phone}" } ?: tr("Khách #%s", id), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                IconButton(onClick = { selectedIds.remove(id) }) { Icon(Icons.Default.Close, tr("Bỏ chọn")) }
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Chỉ hiện trong khoảng thời gian"), Modifier.weight(1f))
                    Switch(checked = limited, onCheckedChange = { limited = it })
                }
                if (limited) {
                    DateField(tr("Từ ngày"), start, { v -> v?.let { start = it } })
                    DateField(tr("Đến hết ngày"), end, { v -> v?.let { end = it } })
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when {
                    title.isBlank() -> ctx.toast(tr("Vui lòng nhập tiêu đề"))
                    selectedOnly && selectedIds.isEmpty() -> ctx.toast(tr("Hãy chọn ít nhất một khách hoặc chọn Tất cả khách"))
                    limited && end < start -> ctx.toast(tr("Ngày kết thúc phải sau ngày bắt đầu"))
                    else -> onSave(
                        initial.copy(
                            kind = kind, title = title.trim(), body = body.trim(), published = published,
                            startAt = if (limited) start else null, endAt = if (limited) end + POST_DAY - 1 else null,
                            customerIds = if (selectedOnly) selectedIds.toList() else emptyList()
                        )
                    )
                }
            }) { Text(tr("Lưu")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}
