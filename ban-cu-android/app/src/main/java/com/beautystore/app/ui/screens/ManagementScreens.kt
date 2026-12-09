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

// ======================= NHÀ CUNG CẤP =======================

@Composable
fun SuppliersScreen(nav: NavController) {
    val c = LocalContainer.current
    val supplierCtx = LocalContext.current
    val scope = rememberCoroutineScope()
    val list by remember { c.repo.supplierDao.observeAll() }.collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<Supplier?>(null) }
    var deleting by remember { mutableStateOf<Supplier?>(null) }

    AppScaffold(
        title = tr("Nhà cung cấp"),
        onBack = { nav.popBackStack() },
        floatingActionButton = {
            FloatingActionButton(onClick = { editing = Supplier(name = "") }) { Icon(Icons.Default.Add, tr("Thêm")) }
        }
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (list.isEmpty()) item { EmptyState(tr("Chưa có nhà cung cấp")) }
            items(list, key = { it.id }) { s ->
                Card(onClick = { nav.navigate("supplier/${s.id}") }, shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    ListItem(
                        headlineContent = { Text(s.name, fontWeight = FontWeight.SemiBold) },
                        supportingContent = {
                            Text(listOf(s.phone, s.address, s.note).filter { it.isNotBlank() }.joinToString(" • "))
                        },
                        leadingContent = { Icon(Icons.Default.Store, null, tint = MaterialTheme.colorScheme.primary) },
                        trailingContent = {
                            IconButton(onClick = { deleting = s }) { Icon(Icons.Default.Delete, tr("Xóa"), tint = ColorDanger) }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                    )
                }
            }
        }
    }

    editing?.let { SupplierDialog(it) { editing = null } }
    deleting?.let { s ->
        ConfirmDialog(
            title = tr("Xóa nhà cung cấp"),
            message = tr("Xóa \"%s\"? Các phiếu nhập cũ vẫn được giữ nguyên.", s.name),
            confirmText = tr("Xóa"),
            onConfirm = {
                scope.launch {
                    try { c.repo.deleteSupplier(s) } catch (e: Exception) { supplierCtx.toast(e.message ?: tr("Có lỗi xảy ra")) }
                }
            },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
fun SupplierDialog(initial: Supplier, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial.name) }
    var phone by remember { mutableStateOf(initial.phone) }
    var address by remember { mutableStateOf(initial.address) }
    var note by remember { mutableStateOf(initial.note) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) tr("Thêm nhà cung cấp") else tr("Sửa nhà cung cấp")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(tr("Tên nhà cung cấp *")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(phone, { phone = it }, label = { Text(tr("Điện thoại")) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(address, { address = it }, label = { Text(tr("Địa chỉ")) }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text(tr("Ghi chú (mặt hàng cung cấp...)")) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isBlank()) {
                    ctx.toast(tr("Vui lòng nhập tên nhà cung cấp"))
                } else {
                    scope.launch {
                        val s = initial.copy(name = name.trim(), phone = phone.trim(), address = address.trim(), note = note.trim())
                        try {
                            c.repo.saveSupplier(s)
                            ctx.toast(tr("Đã lưu"))
                            onDismiss()
                        } catch (e: Exception) {
                            ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                        }
                    }
                }
            }) { Text(tr("Lưu")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}

// ======================= DANH MỤC =======================

@Composable
fun CategoriesScreen(nav: NavController) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val categories by remember { c.repo.categoryDao.observeAll() }.collectAsState(initial = emptyList())
    val products by remember { c.repo.productDao.observeAll() }.collectAsState(initial = emptyList())
    val tree = remember(categories) { CatTree(categories) }
    val countByCat = remember(products) { products.groupingBy { it.categoryId }.eachCount() }
    // editing: danh mục đang sửa / thêm (id = 0 là thêm mới; parentId cho biết thêm vào nhóm nào)
    var editing by remember { mutableStateOf<Category?>(null) }
    var deleting by remember { mutableStateOf<Category?>(null) }

    fun save(cat: Category) = scope.launch {
        try { c.repo.saveCategory(cat) } catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) }
    }
    /** Đổi chỗ trong cùng cấp rồi đánh lại thứ tự 1..n */
    fun move(list: List<Category>, index: Int, dir: Int) {
        val j = index + dir
        if (j !in list.indices) return
        val arr = list.toMutableList().also { java.util.Collections.swap(it, index, j) }
        scope.launch {
            try { arr.forEachIndexed { k, cat -> if (cat.sortOrder != k + 1) c.repo.saveCategory(cat.copy(sortOrder = k + 1)) } }
            catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) }
        }
    }

    AppScaffold(
        title = tr("Danh mục sản phẩm"),
        onBack = { nav.popBackStack() },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { editing = Category(name = "", icon = "🛍️", sortOrder = tree.groups.size + 1) },
                icon = { Icon(Icons.Default.Add, null) }, text = { Text(tr("Thêm nhóm")) })
        }
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(tr("Nhóm lớn hiện ở hàng trên (bán hàng, app khách); danh mục con hiện khi bấm vào nhóm. Sản phẩm chưa có danh mục tự vào nhóm \"Sản phẩm khác\"."),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (categories.isEmpty()) item { EmptyState(tr("Chưa có danh mục")) }
            itemsIndexed(tree.groups, key = { _, g -> g.id }) { gi, g ->
                val kids = tree.children[g.id] ?: emptyList()
                val total = (countByCat[g.id] ?: 0) + kids.sumOf { countByCat[it.id] ?: 0 }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(42.dp)) {
                                Box(contentAlignment = Alignment.Center) { Text(g.icon.ifBlank { "•" }, style = MaterialTheme.typography.titleLarge) }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(tr(g.name), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                                Text(tr("%s sản phẩm", total) + if (kids.isNotEmpty()) " • " + tr("%s danh mục con", kids.size) else "",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { move(tree.groups, gi, -1) }, enabled = gi > 0) { Icon(Icons.Default.KeyboardArrowUp, tr("Lên")) }
                            IconButton(onClick = { move(tree.groups, gi, 1) }, enabled = gi < tree.groups.size - 1) { Icon(Icons.Default.KeyboardArrowDown, tr("Xuống")) }
                            CategoryMenu(
                                onEdit = { editing = g },
                                onAddChild = { editing = Category(name = "", parentId = g.id, sortOrder = kids.size + 1) },
                                onDelete = { deleting = g }
                            )
                        }
                        kids.forEachIndexed { ci, k ->
                            HorizontalDivider(Modifier.padding(start = 52.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Row(Modifier.padding(start = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                    Text(tr(k.name), style = MaterialTheme.typography.bodyLarge)
                                    Text(tr("%s sản phẩm", countByCat[k.id] ?: 0), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { move(kids, ci, -1) }, enabled = ci > 0) { Icon(Icons.Default.KeyboardArrowUp, tr("Lên")) }
                                IconButton(onClick = { move(kids, ci, 1) }, enabled = ci < kids.size - 1) { Icon(Icons.Default.KeyboardArrowDown, tr("Xuống")) }
                                CategoryMenu(onEdit = { editing = k }, onAddChild = null, onDelete = { deleting = k })
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { cat ->
        var name by remember(cat) { mutableStateOf(cat.name) }
        var icon by remember(cat) { mutableStateOf(cat.icon) }
        var parentId by remember(cat) { mutableStateOf(cat.parentId) }
        val isGroup = parentId == null
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (cat.id == 0L) (if (isGroup) tr("Thêm nhóm lớn") else tr("Thêm danh mục con")) else tr("Sửa danh mục")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text(tr("Tên")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    SelectField(
                        label = tr("Thuộc nhóm"),
                        options = listOf<Category?>(null) + tree.groups.filter { it.id != cat.id },
                        selected = tree.groups.find { it.id == parentId },
                        itemText = { it?.let { g -> (if (g.icon.isNotBlank()) g.icon + " " else "") + tr(g.name) } ?: tr("(Là nhóm lớn)") },
                        onSelect = { parentId = it?.id },
                        placeholder = tr("(Là nhóm lớn)")
                    )
                    if (isGroup) {
                        OutlinedTextField(icon, { icon = it.take(4) }, label = { Text(tr("Biểu tượng (emoji)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("💄", "🫧", "✨", "🌸", "🧴", "🎀", "🍯", "🏠", "📦", "👶").forEach { e ->
                                TextButton(onClick = { icon = e }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(34.dp)) { Text(e) }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isBlank()) { ctx.toast(tr("Vui lòng nhập tên danh mục")); return@TextButton }
                    if (cat.id != 0L && parentId != null && (tree.children[cat.id]?.isNotEmpty() == true)) {
                        ctx.toast(tr("Nhóm đang có danh mục con, không chuyển vào nhóm khác được")); return@TextButton
                    }
                    save(cat.copy(name = name.trim(), parentId = parentId, icon = if (parentId == null) icon.trim() else ""))
                    editing = null
                }) { Text(tr("Lưu")) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(tr("Hủy")) } }
        )
    }
    deleting?.let { cat ->
        val kids = tree.children[cat.id]?.size ?: 0
        ConfirmDialog(
            title = tr("Xóa danh mục"),
            message = tr("Xóa \"%s\"? Sản phẩm trong đó chuyển sang \"Sản phẩm khác\".", tr(cat.name)) +
                if (kids > 0) " " + tr("%s danh mục con sẽ thành nhóm lớn riêng.", kids) else "",
            confirmText = tr("Xóa"),
            onConfirm = {
                scope.launch { try { c.repo.deleteCategory(cat) } catch (e: Exception) { ctx.toast(e.message ?: tr("Có lỗi xảy ra")) } }
            },
            onDismiss = { deleting = null }
        )
    }
}

@Composable
private fun CategoryMenu(onEdit: () -> Unit, onAddChild: (() -> Unit)?, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, tr("Thêm")) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(tr("Sửa / chuyển nhóm")) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { open = false; onEdit() })
            if (onAddChild != null) DropdownMenuItem(text = { Text(tr("Thêm danh mục con")) }, leadingIcon = { Icon(Icons.Default.Add, null) }, onClick = { open = false; onAddChild() })
            DropdownMenuItem(text = { Text(tr("Xóa"), color = ColorDanger) }, leadingIcon = { Icon(Icons.Default.Delete, null, tint = ColorDanger) }, onClick = { open = false; onDelete() })
        }
    }
}

// ======================= NHÂN VIÊN =======================

@Composable
fun StaffScreen(nav: NavController) {
    val c = LocalContainer.current
    val staffCtx = LocalContext.current
    val me = LocalUser.current
    val scope = rememberCoroutineScope()
    val users by remember { c.repo.userDao.observeAll() }.collectAsState(initial = emptyList())
    var adding by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf<User?>(null) }

    AppScaffold(
        title = tr("Nhân viên"),
        onBack = { nav.popBackStack() },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                if (c.isCloud) staffCtx.toast(tr("Ở chế độ máy chủ, nhân viên tự đăng ký trên ứng dụng / web, quản trị viên duyệt trên bản web"))
                else adding = true
            }) { Icon(Icons.Default.PersonAdd, tr("Thêm nhân viên")) }
        }
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(users, key = { it.id }) { u ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    ListItem(
                        headlineContent = {
                            Text(u.fullName + if (u.id == me.id) tr(" (bạn)") else "", fontWeight = FontWeight.SemiBold)
                        },
                        supportingContent = {
                            Text("@${u.username} • ${Role.label(u.role)}" + if (!u.active) tr(" • Đã khóa") else "")
                        },
                        leadingContent = { Avatar(u.fullName) },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { resetting = u }) { Icon(Icons.Default.LockReset, tr("Đặt lại mật khẩu")) }
                                Switch(
                                    checked = u.active,
                                    onCheckedChange = { v ->
                                        if (c.isCloud) staffCtx.toast(tr("Ở chế độ máy chủ, hãy quản lý tài khoản trên bản web (Nhân viên)"))
                                        else scope.launch { c.repo.userDao.update(u.copy(active = v)) }
                                    },
                                    enabled = u.id != me.id
                                )
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                    )
                }
            }
        }
    }

    if (adding) AddUserDialog { adding = false }
    resetting?.let { ResetPasswordDialog(it) { resetting = null } }
}

@Composable
private fun AddUserDialog(onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf("") }
    var fullName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(Role.STAFF) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Thêm tài khoản")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(fullName, { fullName = it }, label = { Text(tr("Họ tên")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(username, { username = it.trim().lowercase() }, label = { Text(tr("Tên đăng nhập")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text(tr("Mật khẩu (≥ 6 ký tự)")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                SelectField(tr("Vai trò"), listOf(Role.STAFF, Role.ADMIN), role, { Role.label(it) }, { role = it })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    try {
                        c.repo.createUser(username, fullName.trim(), password, role)
                        ctx.toast(tr("Đã tạo tài khoản"))
                        onDismiss()
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: tr("Có lỗi xảy ra"))
                    }
                }
            }) { Text(tr("Tạo")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Hủy")) } }
    )
}

@Composable
private fun ResetPasswordDialog(user: User, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Đặt lại mật khẩu")) },
        text = {
            Column {
                Text(tr("Tài khoản: %s (@%s)", user.fullName, user.username))
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(password, { password = it }, label = { Text(tr("Mật khẩu mới")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    try {
                        c.repo.resetPassword(user, password)
                        ctx.toast(tr("Đã đặt lại mật khẩu"))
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
