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
import androidx.compose.ui.graphics.vector.ImageVector
import com.beautystore.app.i18n.tr

private data class MenuEntry(val title: String, val subtitle: String, val icon: ImageVector, val route: String)

@Composable
fun MoreScreen(nav: NavController) {
    val c = LocalContainer.current
    val user = LocalUser.current
    val isAdmin = user.role == Role.ADMIN
    var showChangePassword by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }

    val entries = buildList {
        add(MenuEntry(tr("Khách hàng"), tr("Thông tin, lịch sử mua, điểm tích lũy"), Icons.Default.People, "customers"))
        add(MenuEntry(tr("Nhập kho"), tr("Phiếu nhập hàng theo lô, số lô và hạn sử dụng"), Icons.Default.LocalShipping, "receipts"))
        add(MenuEntry(tr("Hạn sử dụng"), tr("Theo dõi lô hàng sắp hết hạn, xuất hủy hàng hết hạn"), Icons.Default.EventBusy, "expiry"))
        if (isAdmin) add(MenuEntry(tr("Báo cáo"), tr("Doanh thu, lợi nhuận, sản phẩm bán chạy"), Icons.Default.BarChart, "reports"))
        add(MenuEntry(tr("Nhà cung cấp"), tr("Danh sách đối tác nhập hàng"), Icons.Default.Store, "suppliers"))
        if (isAdmin) add(MenuEntry(tr("Danh mục"), tr("Phân loại sản phẩm"), Icons.Default.Category, "categories"))
        if (isAdmin) add(MenuEntry(tr("Nhân viên"), tr("Tài khoản và phân quyền"), Icons.Default.Badge, "staff"))
        add(MenuEntry(tr("Cài đặt"), tr("Giao diện, ngôn ngữ, ngưỡng cảnh báo hạn sử dụng"), Icons.Default.Palette, "settings"))
        if (c.isCloud && isAdmin) add(MenuEntry(tr("Bài đăng & banner"), tr("Tin và banner hiện trên app khách"), Icons.Default.Campaign, "posts"))
        if (c.isCloud) add(MenuEntry(tr("Đơn giữ hàng"), tr("Khách giữ hàng / đặt hàng từ app"), Icons.Default.ShoppingBag, "reservations"))
        if (c.isCloud) add(MenuEntry(tr("Mini game Tiến lên"), tr("Bảng xếp hạng khách, mở game chơi cùng khách"), Icons.Default.SportsEsports, "game"))
        if (c.isCloud) add(MenuEntry(tr("Quét mã app khách"), tr("Xác minh tài khoản, giao quà, thẻ thành viên"), Icons.Default.QrCodeScanner, "app_scan"))
        if (isAdmin) add(MenuEntry(tr("Hàng khuyến mại & thanh lý"), tr("Giá ưu đãi hiện trên app khách, tự áp khi bán"), Icons.Default.LocalOffer, "deals"))
        if (isAdmin) add(MenuEntry(tr("Tích điểm & khuyến mại"), tr("Hạng thành viên, quà tặng, nhân điểm"), Icons.Default.CardGiftcard, "loyalty"))
        add(MenuEntry(tr("Kết nối máy chủ"), tr("Đồng bộ nhiều máy và bản web"), Icons.Default.Cloud, "cloud"))
        if (isAdmin) add(MenuEntry(tr("Sổ doanh thu thuế (S2a-HKD)"), tr("Xuất file Excel theo mẫu, tính thuế GTGT và TNCN"), Icons.Default.Description, "tax_book"))
        if (isAdmin) add(MenuEntry(tr("Nhập dữ liệu từ Excel"), tr("Hàng hóa, nhà cung cấp, khách hàng, hóa đơn"), Icons.Default.UploadFile, "import"))
        if (isAdmin) add(MenuEntry(tr("Kiểm tra hiệu năng"), tr("Đo tốc độ, tạo dữ liệu demo cỡ lớn"), Icons.Default.Speed, "performance"))
        if (isAdmin) add(MenuEntry(tr("Sao lưu & khôi phục"), tr("Sao lưu lên Google Drive, khôi phục dữ liệu"), Icons.Default.Backup, "backup"))
    }

    AppScaffold(title = tr("Thêm")) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary)) {
                    Row(Modifier.padding(16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.onPrimary, CircleShape), contentAlignment = Alignment.Center) {
                            Text(
                                user.fullName.trim().split(" ").lastOrNull()?.firstOrNull()?.uppercase() ?: "?",
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(user.fullName, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                            Text("@${user.username} • ${Role.label(user.role)}", color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f))
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            items(entries) { e ->
                MenuCard(e.title, e.subtitle, e.icon) { nav.navigate(e.route) }
            }
            item { MenuCard(tr("Đổi mật khẩu"), tr("Bảo mật tài khoản"), Icons.Default.Lock) { showChangePassword = true } }
            item { MenuCard(tr("Đăng xuất"), tr("Kết thúc phiên làm việc"), Icons.Default.Logout, ColorDanger) { confirmLogout = true } }
            item {
                Text(
                    "BeautyStore v1.0.0",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                )
            }
        }
    }

    if (showChangePassword) ChangePasswordDialog { showChangePassword = false }
    if (confirmLogout) {
        ConfirmDialog(
            title = tr("Đăng xuất"),
            message = tr("Giỏ hàng chưa thanh toán sẽ bị xóa. Bạn có chắc muốn đăng xuất?"),
            confirmText = tr("Đăng xuất"),
            onConfirm = { c.logout() },
            onDismiss = { confirmLogout = false }
        )
    }
}

@Composable
private fun MenuCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color = Color.Unspecified,
    onClick: () -> Unit
) {
    val color = if (tint == Color.Unspecified) MaterialTheme.colorScheme.primary else tint
    Card(onClick = onClick, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        ListItem(
            headlineContent = { Text(title, fontWeight = FontWeight.SemiBold) },
            supportingContent = { Text(subtitle) },
            leadingContent = { Icon(icon, null, tint = color) },
            trailingContent = { Icon(Icons.Default.ChevronRight, null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent)
        )
    }
}

@Composable
private fun ChangePasswordDialog(onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val user = LocalUser.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var oldPw by remember { mutableStateOf("") }
    var newPw by remember { mutableStateOf("") }
    var confirmPw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Đổi mật khẩu")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(oldPw, { oldPw = it }, label = { Text(tr("Mật khẩu hiện tại")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(newPw, { newPw = it }, label = { Text(tr("Mật khẩu mới (≥ 6 ký tự)")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(confirmPw, { confirmPw = it }, label = { Text(tr("Nhập lại mật khẩu mới")) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    try {
                        require(newPw == confirmPw) { tr("Mật khẩu nhập lại không khớp") }
                        c.repo.changePassword(user, oldPw, newPw)
                        ctx.toast(tr("Đã đổi mật khẩu"))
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
