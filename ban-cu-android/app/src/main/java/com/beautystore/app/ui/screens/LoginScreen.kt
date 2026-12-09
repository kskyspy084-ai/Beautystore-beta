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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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

/** Một tài khoản trong danh sách chọn nhanh */
private data class LoginChoice(val username: String, val fullName: String, val subtitle: String)

@Composable
fun LoginScreen() {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val settings = c.settings
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var autoLogin by rememberSaveable { mutableStateOf(settings.autoLoginChecked) }
    val passwordFocus = remember { FocusRequester() }

    // Chế độ máy chủ
    val cloud = c.cloud
    var registering by rememberSaveable { mutableStateOf(false) }
    var fullName by rememberSaveable { mutableStateOf("") }
    var info by remember { mutableStateOf<String?>(null) }

    // Danh sách tài khoản chọn nhanh: trong máy = tài khoản đang hoạt động; máy chủ = tài khoản đã đăng nhập trên máy này
    val localUsers by remember { c.repo.userDao.observeAll() }.collectAsState(initial = emptyList())
    val choices = if (cloud == null) {
        localUsers.filter { it.active }.map { LoginChoice(it.username, it.fullName, Role.label(it.role)) }
    } else {
        remember { settings.recentLogins() }.map { (u, n) -> LoginChoice(u, n, "@$u") }
    }

    /** Ghi nhớ lựa chọn tự động đăng nhập sau khi đăng nhập thành công */
    fun rememberLogin(user: User) {
        settings.autoLoginChecked = autoLogin
        settings.autoLoginUser = if (autoLogin) user.username else ""
    }

    /** Sau khi có phiên máy chủ: kiểm tra hồ sơ, đồng bộ dữ liệu rồi vào ứng dụng */
    suspend fun enterCloud() {
        val cs = cloud ?: return
        val profile = cs.fetchProfile()
        when {
            profile == null -> {
                cs.api.signOut()
                error = tr("Không tìm thấy hồ sơ tài khoản trên máy chủ. Hãy kiểm tra đã chạy file schema.sql.")
            }
            !profile.active -> {
                cs.api.signOut()
                info = tr("Tài khoản \"%s\" đang chờ quản trị viên duyệt. Hãy nhờ quản trị viên kích hoạt trên bản web (Nhân viên).", profile.username)
            }
            else -> {
                cs.pull()
                settings.addRecentLogin(profile.username, profile.fullName)
                rememberLogin(profile)
                c.session.value = profile
            }
        }
    }

    // Tự động đăng nhập khi mở ứng dụng
    LaunchedEffect(Unit) {
        val remembered = settings.autoLoginUser
        if (cloud != null) {
            if (cloud.api.hasSession) {
                if (remembered.isNotBlank()) {
                    loading = true
                    try { enterCloud() } catch (e: Exception) { error = e.message } finally { loading = false }
                } else {
                    // Không chọn tự động đăng nhập: bỏ phiên cũ, bắt nhập lại mật khẩu
                    try { cloud.api.signOut() } catch (e: Exception) { /* bỏ qua */ }
                }
            }
        } else if (remembered.isNotBlank()) {
            loading = true
            try {
                c.ready.await()
                val u = c.repo.userDao.findByUsername(remembered)
                if (u != null && u.active) c.session.value = u
                else settings.autoLoginUser = ""   // tài khoản đã bị khóa / xóa
            } catch (e: Exception) {
                error = e.message
            } finally {
                loading = false
            }
        }
    }

    fun doRegister() {
        val cs = cloud ?: return
        if (username.trim().length < 3) { error = tr("Tên đăng nhập cần tối thiểu 3 ký tự"); return }
        if (fullName.isBlank()) { error = tr("Vui lòng nhập họ tên"); return }
        if (password.length < 6) { error = tr("Mật khẩu cần tối thiểu 6 ký tự"); return }
        loading = true
        error = null
        info = null
        scope.launch {
            try {
                val hasSession = cs.api.signUp(username.trim(), fullName.trim(), password)
                if (hasSession) {
                    registering = false
                    enterCloud()
                } else {
                    info = tr("Đã đăng ký nhưng máy chủ đang bật xác nhận email. Hãy tắt \"Confirm email\" trong Supabase (Authentication › Providers › Email) rồi đăng ký lại.")
                }
            } catch (e: Exception) {
                error = e.message ?: tr("Có lỗi xảy ra")
            } finally {
                loading = false
            }
        }
    }

    fun doLogin() {
        if (username.isBlank() || password.isBlank()) {
            error = tr("Vui lòng nhập tên đăng nhập và mật khẩu")
            return
        }
        loading = true
        error = null
        info = null
        if (cloud != null) {
            scope.launch {
                try {
                    cloud.api.signIn(username.trim(), password)
                    enterCloud()
                } catch (e: Exception) {
                    error = e.message ?: tr("Có lỗi xảy ra")
                } finally {
                    loading = false
                }
            }
            return
        }
        scope.launch {
            try {
                c.ready.await()
                val u = c.repo.login(username.trim(), password)
                if (u == null) {
                    error = tr("Sai tên đăng nhập hoặc mật khẩu, hoặc tài khoản đã bị khóa")
                } else {
                    rememberLogin(u)
                    c.session.value = u
                }
            } catch (e: Exception) {
                error = e.message ?: tr("Có lỗi xảy ra")
            } finally {
                loading = false
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(LocalBrandGradient.current)),
        contentAlignment = Alignment.Center
    ) {
        LanguageToggle(Modifier.align(Alignment.TopEnd).padding(12.dp))
        if (c.isDemo || c.isCloud) {
            Text(
                if (c.isDemo) tr("CHẾ ĐỘ DEMO") else tr("MÁY CHỦ"),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(16.dp)
                    .background(Color.Black.copy(alpha = 0.25f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        Card(
            Modifier.padding(24.dp).widthIn(max = 420.dp).fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(
                Modifier.padding(24.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.size(72.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Spa, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(12.dp))
                Text("BeautyStore", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(
                    tr("Quản lý bán hàng mỹ phẩm"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(20.dp))

                // ----- Chọn nhanh tài khoản -----
                if (!registering && choices.isNotEmpty()) {
                    Text(
                        tr("Chọn tài khoản"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(choices, key = { it.username }) { ch ->
                            val selected = username.trim().equals(ch.username, ignoreCase = true)
                            Surface(
                                onClick = {
                                    username = ch.username
                                    password = ""
                                    error = null
                                    passwordFocus.requestFocus()
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
                            ) {
                                Column(
                                    Modifier.width(96.dp).padding(horizontal = 8.dp, vertical = 10.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Avatar(ch.fullName)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        ch.fullName,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                    Text(
                                        ch.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }

                if (registering) {
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it },
                        label = { Text(tr("Họ tên")) },
                        leadingIcon = { Icon(Icons.Default.Badge, null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(12.dp))
                }
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(tr("Tên đăng nhập")) },
                    leadingIcon = { Icon(Icons.Default.Person, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(tr("Mật khẩu")) },
                    leadingIcon = { Icon(Icons.Default.Lock, null) },
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, tr("Hiện mật khẩu"))
                        }
                    },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(passwordFocus)
                )

                // ----- Tự động đăng nhập -----
                if (!registering) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { autoLogin = !autoLogin }
                            .padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = autoLogin, onCheckedChange = { autoLogin = it })
                        Column {
                            Text(tr("Tự động đăng nhập"), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                tr("Lần sau mở ứng dụng không cần nhập mật khẩu. Bấm Đăng xuất để tắt."),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                info?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { if (registering) doRegister() else doLogin() },
                    enabled = !loading,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                    else Text(if (registering) tr("Đăng ký") else tr("Đăng nhập"), fontWeight = FontWeight.SemiBold)
                }
                if (loading && cloud != null && cloud.progress.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(cloud.progress, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(16.dp))
                if (cloud != null) {
                    TextButton(onClick = { registering = !registering; error = null; info = null }) {
                        Text(if (registering) tr("Đã có tài khoản? Đăng nhập") else tr("Chưa có tài khoản? Đăng ký"))
                    }
                    Text(
                        tr("Người đăng ký đầu tiên là quản trị viên. Người sau cần quản trị viên duyệt."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                } else {
                    Text(
                        tr("Tài khoản mẫu: admin / admin123 (quản trị)\nnhanvien / 123456 (nhân viên)"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
    if (DemoJob.running) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            Card(Modifier.padding(32.dp)) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("Đang tạo dữ liệu demo"), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(progress = { DemoJob.progress }, modifier = Modifier.fillMaxWidth().height(8.dp))
                    Spacer(Modifier.height(8.dp))
                    Text(DemoJob.message, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
