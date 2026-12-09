@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.beautystore.customer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.beautystore.customer.appState
import com.beautystore.customer.data.*
import com.beautystore.customer.openTab
import com.beautystore.customer.ui.components.*
import com.beautystore.customer.ui.theme.*
import android.content.Intent
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ===================== THẺ THÀNH VIÊN =====================

@Composable
fun MemberScreen(nav: NavHostController) {
    val st = appState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val account = st.account
    val tiers = rememberLoad { st.repo.tiers() }
    val history = rememberLoad(account?.points) { if (account?.linked == true) st.repo.pointsHistory(20) else emptyList() }
    var refreshing by remember { mutableStateOf(false) }
    var changingPw by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }

    PullToRefreshBox(isRefreshing = refreshing, onRefresh = {
        refreshing = true
        scope.launch {
            try { st.refreshAccount() } catch (e: Exception) { ctx.toast(e.message ?: "Có lỗi xảy ra") }
            history.reload(); tiers.reload()
            refreshing = false
        }
    }) {
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Thành viên", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                }
            }
            if (account == null) {
                item { LoadingBox() }
            } else if (!account.linked) {
                item { VerifyPrompt(account) { nav.navigate("verify") } }
            } else {
                // Mã QR thành viên: nhân viên quét khi thanh toán để chọn đúng khách
                item {
                    Row(
                        Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(20.dp)).border(1.dp, Line, RoundedCornerShape(20.dp)).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        QrImage("BSC:" + (account.customer?.phone ?: account.phone.orEmpty()), 112.dp, "Mã QR thành viên")
                        Spacer(Modifier.width(14.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TierChip(account.tier?.name, account.tier?.multiplier)
                            Text(account.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(account.customer?.phone.orEmpty(), color = Muted, style = MaterialTheme.typography.bodyMedium)
                            if (Birthday.isToday(account.birthday)) {
                                Text("🎂 Chúc mừng sinh nhật!", color = Accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                            }
                            Text("Đưa mã này cho nhân viên khi thanh toán để tích điểm", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f).background(Ink, RoundedCornerShape(16.dp)).padding(14.dp)) {
                            Text("Điểm hiện có", color = OnDark, style = MaterialTheme.typography.bodySmall)
                            Text(account.points.num(), color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.headlineSmall)
                            Text("≈ " + (account.points * account.pointValue).vnd(), color = OnDark, style = MaterialTheme.typography.bodySmall)
                        }
                        Column(
                            Modifier.weight(1f).heightIn(min = 96.dp).background(Accent, RoundedCornerShape(16.dp)).clickable { nav.navigate("gifts") }.padding(14.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Icon(Icons.Outlined.CardGiftcard, null, tint = Color.White)
                            Text("Đổi quà ngay", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                item { TierJourney(account, tiers.data.orEmpty()) }
                item {
                    LineCard {
                        MenuRow(Icons.Outlined.ConfirmationNumber, "Quà của tôi") { nav.navigate("vouchers") }
                        HorizontalDivider(color = Line)
                        MenuRow(Icons.Outlined.ReceiptLong, "Lịch sử mua hàng") { nav.navigate("orders") }
                    }
                }
                item { Text("Lịch sử điểm", style = MaterialTheme.typography.titleMedium) }
                val txs = history.data
                when {
                    txs == null && history.error != null -> item { ErrorBox(history.error!!, { history.reload() }) }
                    txs == null -> item { LoadingBox() }
                    txs.isEmpty() -> item { EmptyBox("Chưa có giao dịch điểm") }
                    else -> items(txs, key = { it.id }) { tx ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(tx.label, style = MaterialTheme.typography.titleSmall)
                                Text(tx.note.orEmpty() + " · " + tx.createdAt.date(), color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Text((if (tx.points >= 0) "+" else "") + tx.points, color = if (tx.points >= 0) Success else Danger, fontWeight = FontWeight.Bold)
                        }
                        HorizontalDivider(color = Line)
                    }
                }
            }
            item {
                if (account != null) {
                    LineCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Thông tin cá nhân", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    listOf(
                                        Birthday.format(account.birthday).ifEmpty { "Chưa có ngày sinh" }.let { if (it.startsWith("Chưa")) it else "Sinh nhật " },
                                        genderLabel(account.gender).ifEmpty { "Chưa có giới tính" }
                                    ).joinToString(" • "),
                                    color = Muted, style = MaterialTheme.typography.bodySmall
                                )
                            }
                            TextButton(onClick = { editingProfile = true }) { Text("Cập nhật") }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                }
                LineCard {
                    MenuRow(Icons.Outlined.ShoppingBag, "Đơn giữ hàng của tôi") { nav.navigate("reservations") }
                    HorizontalDivider(color = Line)
                    MenuRow(Icons.Outlined.Lock, "Đổi mật khẩu") { changingPw = true }
                    HorizontalDivider(color = Line)
                    MenuRow(Icons.Outlined.Logout, "Đăng xuất", Danger) { confirmLogout = true }
                }
            }
        }
    }

    if (changingPw) ChangePasswordDialog { changingPw = false }
    if (editingProfile && account != null) ProfileDialog(account) { editingProfile = false }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Đăng xuất?") },
            text = { Text("Bạn cần đăng nhập lại bằng số điện thoại và mật khẩu.") },
            confirmButton = { TextButton(onClick = { confirmLogout = false; scope.launch { st.logout() } }) { Text("Đăng xuất") } },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Hủy") } }
        )
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, color: Color = Ink, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = color)
        Spacer(Modifier.width(12.dp))
        Text(label, color = color, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Icon(Icons.Default.ChevronRight, null, tint = Muted)
    }
}

/** Thẻ nhắc xác minh tài khoản tại shop */
@Composable
fun VerifyPrompt(account: Account, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Ink, RoundedCornerShape(20.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Xin chào " + account.fullName.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleMedium)
        Text("Tài khoản chưa được xác minh. Lần tới mua hàng, đưa mã xác minh cho nhân viên quét để gắn tài khoản với hồ sơ của bạn tại shop (số " + account.phone.orEmpty() + ").",
            color = OnDark, style = MaterialTheme.typography.bodyMedium)
        Button(onClick = onClick, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Ink), shape = RoundedCornerShape(12.dp)) {
            Icon(Icons.Outlined.QrCode2, null)
            Spacer(Modifier.width(8.dp))
            Text("Mở mã xác minh")
        }
    }
}

/** Hành trình hạng: các mốc hạng + chi tiêu hiện tại */
@Composable
private fun TierJourney(account: Account, tiers: List<TierItem>) {
    if (tiers.isEmpty()) return
    LineCard {
        Row {
            Text("Hành trình hạng", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text("Chi tiêu " + account.spend.vnd(), color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth()) {
            tiers.forEach { t ->
                val reached = account.spend >= t.minSpend
                val current = t.name == account.tier?.name
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier.size(if (current) 16.dp else 12.dp)
                            .background(if (reached) Accent else Color(0xFFD9CCD2), CircleShape)
                            .then(if (current) Modifier.border(3.dp, AccentSoft, CircleShape) else Modifier)
                    )
                    Text(t.name.orEmpty(), style = MaterialTheme.typography.labelSmall, fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                        color = if (reached) Ink else Muted, textAlign = TextAlign.Center)
                    Text(shortMoney(t.minSpend), style = MaterialTheme.typography.labelSmall, color = Muted)
                }
            }
        }
        account.nextTier?.let { n ->
            Spacer(Modifier.height(10.dp))
            Text("Mua thêm " + account.toNext.vnd() + " để lên " + n.name + " (x" + n.multiplier.mult() + " điểm)",
                color = Muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun shortMoney(v: Long): String = when {
    v <= 0 -> "0đ"
    v >= 1_000_000 -> (v / 1_000_000.0).let { java.math.BigDecimal.valueOf(it).setScale(1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',') } + "tr"
    else -> (v / 1000).toString() + "k"
}

/** Khách tự cập nhật ngày sinh / giới tính */
@Composable
private fun ProfileDialog(account: Account, onDismiss: () -> Unit) {
    val st = appState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var birthdayText by remember { mutableStateOf(Birthday.format(account.birthday)) }
    var gender by remember { mutableStateOf(account.gender.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    val parsed = Birthday.parse(birthdayText)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Thông tin cá nhân") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    TextFieldValue(birthdayText, TextRange(birthdayText.length)), { v -> birthdayText = Birthday.mask(v.text, birthdayText) },
                    label = { Text("Ngày sinh") }, placeholder = { Text("14/03/1995 hoặc 14/03") }, singleLine = true,
                    isError = parsed == null,
                    supportingText = { Text(if (parsed == null) "Ngày sinh không hợp lệ" else "Không muốn ghi năm thì chỉ nhập ngày/tháng") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                Text("Giới tính", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GENDERS.forEach { (code, label) ->
                        FilterChip(selected = gender == code, onClick = { gender = if (gender == code) "" else code }, label = { Text(label) })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && parsed != null, onClick = {
                busy = true
                scope.launch {
                    try {
                        st.repo.updateProfile(parsed ?: "", gender)
                        try { st.refreshAccount() } catch (e: Exception) { }
                        ctx.toast("Đã cập nhật thông tin")
                        onDismiss()
                    } catch (e: Exception) {
                        ctx.toast(e.message ?: "Có lỗi xảy ra")
                    } finally {
                        busy = false
                    }
                }
            }) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}

@Composable
private fun ChangePasswordDialog(onDismiss: () -> Unit) {
    val st = appState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Đổi mật khẩu") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(pw, { pw = it }, label = { Text("Mật khẩu mới") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                OutlinedTextField(pw2, { pw2 = it }, label = { Text("Nhập lại") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                when {
                    pw.length < 6 -> ctx.toast("Mật khẩu cần tối thiểu 6 ký tự")
                    pw != pw2 -> ctx.toast("Mật khẩu nhập lại không khớp")
                    else -> {
                        busy = true
                        scope.launch {
                            try { st.repo.api.changePassword(pw); ctx.toast("Đã đổi mật khẩu"); onDismiss() }
                            catch (e: Exception) { ctx.toast(e.message ?: "Có lỗi xảy ra") }
                            finally { busy = false }
                        }
                    }
                }
            }) { Text("Lưu") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Hủy") } }
    )
}

// ===================== XÁC MINH TẠI SHOP =====================

@Composable
fun VerifyScreen(nav: NavHostController) {
    val st = appState()
    val ctx = LocalContext.current
    var code by remember { mutableStateOf<LinkCode?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    // Lấy mã (tạo mới khi hết hạn)
    LaunchedEffect(tick) {
        try { code = st.repo.linkCode(); error = null } catch (e: Exception) { error = e.message }
    }
    // Đếm ngược + kiểm tra đã được nhân viên xác minh chưa (mỗi 4 giây)
    LaunchedEffect(Unit) {
        var n = 0
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
            if (++n % 4 == 0) {
                try {
                    val a = st.refreshAccount()
                    if (a.linked) {
                        ctx.toast("Xác minh thành công! Bạn đã có thể xem điểm và đổi quà.")
                        nav.popBackStack()
                        break
                    }
                } catch (e: Exception) { /* thử lại lần sau */ }
            }
            val c = code
            if (c != null && c.expiresAt in 1..now) tick++
        }
    }

    Column(Modifier.fillMaxSize()) {
        AppHeader("Xác minh tài khoản", onBack = { nav.popBackStack() })
        Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            LineCard {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val c = code
                    when {
                        error != null -> ErrorBox(error!!, { tick++ })
                        c == null -> LoadingBox()
                        else -> {
                            Text("Đưa mã này cho nhân viên", style = MaterialTheme.typography.titleMedium)
                            QrImage(c.qr ?: ("BSK:" + c.code.orEmpty()), 200.dp, "Mã xác minh tài khoản")
                            Text(c.code.orEmpty(), style = MaterialTheme.typography.headlineSmall, letterSpacing = MaterialTheme.typography.headlineSmall.fontSize * 0.25f)
                            val left = ((c.expiresAt - now) / 1000).coerceAtLeast(0)
                            Text("Mã còn hiệu lực %d:%02d".format(left / 60, left % 60), color = Muted, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { tick++ }) { Text("Tạo mã mới") }
                        }
                    }
                }
            }
            Text(
                "Nhân viên quét mã bằng ứng dụng quản lý của shop. Tài khoản sẽ được gắn với hồ sơ khách có số điện thoại " +
                    st.account?.phone.orEmpty() + " (chưa có thì shop tạo mới). Màn hình này tự chuyển khi xác minh xong.",
                color = Muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center
            )
        }
    }
}

// ===================== ĐỔI QUÀ =====================

@Composable
fun GiftsScreen(nav: NavHostController) {
    val st = appState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val account = st.account
    val gifts = rememberLoad { st.repo.gifts() }
    var onlyAffordable by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<GiftItem?>(null) }
    val points = account?.points ?: 0
    val linked = account?.linked == true

    Column(Modifier.fillMaxSize()) {
        AppHeader("Đổi quà", onBack = { nav.popBackStack() })
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(Modifier.fillMaxWidth().background(Ink, RoundedCornerShape(16.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Star, null, tint = Color(0xFFE8B4C8), modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Bạn đang có", color = OnDark, style = MaterialTheme.typography.bodySmall)
                        Text(if (linked) points.num() + " điểm" else "Chưa xác minh", color = Color.White, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge)
                    }
                    TextButton(onClick = { nav.navigate("vouchers") }) { Text("Quà của tôi", color = Color.White) }
                }
            }
            if (!linked && account != null) item { VerifyPrompt(account) { nav.navigate("verify") } }
            if (account?.loyaltyEnabled == false) item { EmptyBox("Shop đang tạm dừng chương trình tích điểm") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = onlyAffordable, onClick = { onlyAffordable = true }, label = { Text("Đủ điểm đổi") })
                    FilterChip(selected = !onlyAffordable, onClick = { onlyAffordable = false }, label = { Text("Tất cả quà") })
                }
            }
            val list = gifts.data?.let { l -> if (onlyAffordable) l.filter { it.pointsCost <= points && it.available } else l }
            when {
                list == null && gifts.error != null -> item { ErrorBox(gifts.error!!, { gifts.reload() }) }
                list == null -> item { LoadingBox() }
                list.isEmpty() -> item { EmptyBox(if (onlyAffordable) "Chưa có quà nào đủ điểm đổi" else "Shop chưa có quà tặng") }
                else -> items(list, key = { it.id }) { g ->
                    val enough = linked && points >= g.pointsCost
                    val ok = enough && g.available && account?.loyaltyEnabled != false
                    Row(
                        Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp)).border(1.dp, Line, RoundedCornerShape(16.dp)).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProductArt(g.name, Modifier.size(72.dp), 12.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(g.name.orEmpty(), style = MaterialTheme.typography.titleSmall)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Star, null, tint = Accent, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(g.pointsCost.num() + " điểm", color = Accent, fontWeight = FontWeight.Bold)
                            }
                            Text(when {
                                g.unlimited -> "Không giới hạn"
                                (g.stock ?: 0) <= 0 -> "Tạm hết quà"
                                else -> "Còn " + g.stock + " phần"
                            }, color = Muted, style = MaterialTheme.typography.bodySmall)
                            if (!g.description.isNullOrBlank()) Text(g.description, color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (ok) {
                            Button(onClick = { picking = g }, shape = RoundedCornerShape(12.dp), contentPadding = PaddingValues(horizontal = 16.dp)) { Text("Đổi") }
                        } else if (linked && g.available) {
                            Text("Thiếu\n" + (g.pointsCost - points).num() + " điểm", color = Muted, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End)
                        }
                    }
                }
            }
            item {
                Text("Đổi quà xong, đưa mã nhận quà cho nhân viên tại shop trong 30 ngày. Có thể hủy phiếu trước khi nhận để được hoàn điểm.",
                    color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    picking?.let { g ->
        var qty by remember(g.id) { mutableStateOf(1) }
        var busy by remember(g.id) { mutableStateOf(false) }
        val maxQty = maxOf(1, minOf(if (g.unlimited) 99 else (g.stock ?: 1), points / maxOf(1, g.pointsCost)))
        AlertDialog(
            onDismissRequest = { if (!busy) picking = null },
            title = { Text("Đổi quà") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(g.name.orEmpty(), style = MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Số lượng", modifier = Modifier.weight(1f))
                        IconButton(onClick = { if (qty > 1) qty-- }) { Icon(Icons.Default.Remove, "Bớt") }
                        Text("$qty", style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = { if (qty < maxQty) qty++ }) { Icon(Icons.Default.Add, "Thêm") }
                    }
                    Text("Trừ " + (g.pointsCost * qty).num() + " điểm · còn lại " + (points - g.pointsCost * qty).num() + " điểm", color = Muted)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val id = st.repo.redeem(g.id, qty)
                            try { st.refreshAccount() } catch (e: Exception) { }
                            gifts.reload()
                            picking = null
                            nav.navigate("voucher/$id")
                        } catch (e: Exception) {
                            ctx.toast(e.message ?: "Có lỗi xảy ra")
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("Xác nhận đổi") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { picking = null }) { Text("Hủy") } }
        )
    }
}

// ===================== PHIẾU QUÀ =====================

@Composable
fun VouchersScreen(nav: NavHostController) {
    val st = appState()
    val list = rememberLoad { st.repo.redemptions() }
    Column(Modifier.fillMaxSize()) {
        AppHeader("Quà của tôi", onBack = { nav.popBackStack() })
        val l = list.data
        when {
            l == null && list.error != null -> ErrorBox(list.error!!, { list.reload() })
            l == null -> LoadingBox()
            l.isEmpty() -> EmptyBox("Bạn chưa đổi quà nào")
            else -> LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(l, key = { it.id }) { r ->
                    LineCard(Modifier.clickable { nav.navigate("voucher/${r.id}") }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("${r.quantity} × ${r.giftName.orEmpty()}", style = MaterialTheme.typography.titleSmall)
                                Text(r.createdAt.dateTime() + " · " + r.points.num() + " điểm", color = Muted, style = MaterialTheme.typography.bodySmall)
                            }
                            VoucherStatus(r)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoucherStatus(r: Redemption) {
    when (r.status) {
        "PENDING" -> StatusTag("Chờ nhận", Warning, WarningBg)
        "DONE" -> StatusTag("Đã nhận", Success, SuccessBg)
        else -> StatusTag(r.statusLabel, Muted, Color(0xFFF1E7EB))
    }
}

@Composable
fun VoucherScreen(nav: NavHostController, id: Long) {
    val st = appState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val data = rememberLoad(id) { st.repo.redemptions().firstOrNull { it.id == id } }
    var confirmCancel by remember { mutableStateOf(false) }
    val r = data.data

    Column(Modifier.fillMaxSize()) {
        AppHeader("Phiếu nhận quà", onBack = { nav.popBackStack() })
        when {
            r == null && data.error != null -> ErrorBox(data.error!!, { data.reload() })
            r == null && data.loading -> LoadingBox()
            r == null -> EmptyBox("Không tìm thấy phiếu quà")
            else -> LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item {
                    Column(
                        Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(22.dp)).border(1.dp, Line, RoundedCornerShape(22.dp)).padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        VoucherStatus(r)
                        Text("${r.quantity} × ${r.giftName.orEmpty()}", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                        if (r.status == "PENDING" && !r.code.isNullOrBlank()) {
                            QrImage(r.code, 196.dp, "Mã QR nhận quà")
                            Text(r.code, style = MaterialTheme.typography.headlineSmall, letterSpacing = MaterialTheme.typography.headlineSmall.fontSize * 0.15f)
                            Text("Đưa mã này cho nhân viên để nhận quà", color = Muted, style = MaterialTheme.typography.bodySmall)
                        } else if (r.status == "DONE") {
                            Icon(Icons.Default.CheckCircle, null, tint = Success, modifier = Modifier.size(56.dp))
                            Text("Đã nhận quà" + (r.receivedAt?.let { " lúc " + it.dateTime() } ?: ""), color = Success)
                        }
                    }
                }
                item {
                    LineCard {
                        InfoLine("Điểm đã trừ", r.points.num() + " điểm", bold = true)
                        InfoLine("Ngày đổi", r.createdAt.dateTime())
                        if (st.store.address.isNotBlank()) InfoLine("Nhận tại", st.store.address)
                        r.expiresAt?.let { if (r.status == "PENDING") InfoLine("Hạn nhận quà", it.date()) }
                    }
                }
                if (r.status == "PENDING") {
                    item {
                        OutlinedButton(onClick = { confirmCancel = true }, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                            Text("Hủy phiếu và hoàn " + r.points.num() + " điểm", color = Danger)
                        }
                    }
                }
            }
        }
    }

    if (confirmCancel && r != null) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text("Hủy phiếu quà?") },
            text = { Text("Bạn sẽ được hoàn " + r.points.num() + " điểm.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancel = false
                    scope.launch {
                        try {
                            st.repo.cancelRedemption(r.id)
                            try { st.refreshAccount() } catch (e: Exception) { }
                            ctx.toast("Đã hủy phiếu và hoàn điểm")
                            data.reload()
                        } catch (e: Exception) {
                            ctx.toast(e.message ?: "Có lỗi xảy ra")
                        }
                    }
                }) { Text("Hủy phiếu") }
            },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("Giữ lại") } }
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, color = Muted, modifier = Modifier.weight(1f))
        Text(value, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, textAlign = TextAlign.End)
    }
}

// ===================== LỊCH SỬ MUA HÀNG =====================

@Composable
fun OrdersScreen(nav: NavHostController) {
    val st = appState()
    val orders = rememberLoad { st.repo.orders(50) }
    var openId by remember { mutableStateOf<Long?>(null) }
    Column(Modifier.fillMaxSize()) {
        AppHeader("Lịch sử mua hàng", onBack = { nav.popBackStack() })
        val l = orders.data
        when {
            l == null && orders.error != null -> ErrorBox(orders.error!!, { orders.reload() })
            l == null -> LoadingBox()
            l.isEmpty() -> EmptyBox("Chưa có đơn hàng nào gắn với tài khoản")
            else -> LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(l, key = { it.id }) { o ->
                    LineCard(Modifier.clickable { openId = if (openId == o.id) null else o.id }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(o.code.orEmpty(), style = MaterialTheme.typography.titleSmall)
                                Text(o.createdAt.dateTime() + " · " + o.paymentMethod.orEmpty(), color = Muted, style = MaterialTheme.typography.bodySmall)
                                if (o.pointsEarned > 0 || o.pointsUsed > 0) {
                                    Text(buildList {
                                        if (o.pointsEarned > 0) add("+" + o.pointsEarned + " điểm")
                                        if (o.pointsUsed > 0) add("dùng " + o.pointsUsed + " điểm")
                                    }.joinToString(" · "), color = Success, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(o.total.vnd(), fontWeight = FontWeight.Bold)
                                if (o.status == "CANCELLED") StatusTag("Đã hủy", Danger, Color(0xFFFDE8EC))
                            }
                        }
                        if (openId == o.id) OrderLines(o.id)
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderLines(orderId: Long) {
    val st = appState()
    val lines = rememberLoad(orderId) { st.repo.orderLines(orderId) }
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = Line)
    val l = lines.data
    when {
        l == null && lines.loading -> LoadingBox()
        l.isNullOrEmpty() -> Text("Không có chi tiết", color = Muted, style = MaterialTheme.typography.bodySmall)
        else -> l.forEach { line ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text("${line.quantity} × ${line.productName.orEmpty()}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text((line.unitPrice * line.quantity).vnd(), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
