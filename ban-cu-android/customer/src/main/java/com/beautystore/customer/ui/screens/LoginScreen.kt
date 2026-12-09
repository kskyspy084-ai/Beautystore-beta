@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.beautystore.customer.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.beautystore.customer.appState
import com.beautystore.customer.data.Api
import com.beautystore.customer.data.Birthday
import com.beautystore.customer.data.GENDERS
import com.beautystore.customer.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(onDone: () -> Unit) {
    val st = appState()
    val scope = rememberCoroutineScope()
    var register by rememberSaveable { mutableStateOf(false) }
    var phone by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var birthdayText by rememberSaveable { mutableStateOf("") }
    var gender by rememberSaveable { mutableStateOf("") }
    var showPw by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val p = Api.normalizePhone(phone)
        error = when {
            p.length !in 10..11 -> "Số điện thoại không hợp lệ"
            register && name.isBlank() -> "Vui lòng nhập họ tên"
            password.length < 6 -> "Mật khẩu cần tối thiểu 6 ký tự"
            register && password != confirm -> "Mật khẩu nhập lại không khớp"
            register && Birthday.parse(birthdayText) == null -> "Ngày sinh không hợp lệ (VD: 14/03/1995 hoặc 14/03)"
            else -> null
        }
        if (error != null) return
        busy = true
        scope.launch {
            try {
                if (register) st.repo.api.signUp(p, name, password, Birthday.parse(birthdayText) ?: "", gender)
                else st.repo.api.signIn(p, password)
                st.refreshAccount()     // kiểm tra đúng là tài khoản khách hàng
                onDone()
            } catch (e: Exception) {
                if (e.message?.contains("khách hàng") == true) {
                    st.repo.api.clearSession()
                    error = "Đây là tài khoản nhân viên. Hãy dùng ứng dụng quản lý."
                } else {
                    error = e.message ?: "Có lỗi xảy ra"
                }
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(Bg).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(72.dp).background(AccentSoft, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Favorite, null, tint = Accent, modifier = Modifier.size(34.dp))
            }
            Text(st.store.name.ifBlank { "BeautyStore" }, style = MaterialTheme.typography.headlineSmall)
            Text(
                if (register) "Tạo tài khoản thành viên bằng số điện thoại bạn dùng khi mua hàng tại shop"
                else "Đăng nhập bằng số điện thoại bạn dùng khi mua hàng tại shop để xem điểm và đổi quà",
                color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium
            )
        }
        if (register) {
            OutlinedTextField(name, { name = it }, label = { Text("Họ tên") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
        }
        OutlinedTextField(
            phone, { phone = it.filter { c -> c.isDigit() || c == ' ' || c == '+' }.take(15) },
            label = { Text("Số điện thoại") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)
        )
        OutlinedTextField(
            password, { password = it }, label = { Text("Mật khẩu") }, singleLine = true,
            visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = {
                IconButton(onClick = { showPw = !showPw }) {
                    Icon(if (showPw) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = "Hiện mật khẩu")
                }
            },
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)
        )
        if (register) {
            OutlinedTextField(
                TextFieldValue(birthdayText, TextRange(birthdayText.length)), { v -> birthdayText = Birthday.mask(v.text, birthdayText) },
                label = { Text("Ngày sinh (không bắt buộc)") }, placeholder = { Text("14/03/1995 hoặc 14/03") }, singleLine = true,
                supportingText = { Text("Để shop gửi ưu đãi sinh nhật cho bạn") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GENDERS.forEach { (code, label) ->
                    FilterChip(selected = gender == code, onClick = { gender = if (gender == code) "" else code }, label = { Text(label) })
                }
            }
            OutlinedTextField(
                confirm, { confirm = it }, label = { Text("Nhập lại mật khẩu") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)
            )
        }
        error?.let { Text(it, color = Danger, style = MaterialTheme.typography.bodySmall) }
        Button(
            onClick = { submit() }, enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
            else Text(if (register) "Đăng ký" else "Đăng nhập", style = MaterialTheme.typography.titleMedium)
        }
        TextButton(onClick = { register = !register; error = null }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(if (register) "Đã có tài khoản? Đăng nhập" else "Chưa có tài khoản? Đăng ký")
        }
        Text(
            "Quên mật khẩu? Liên hệ shop để được hỗ trợ đặt lại.",
            color = Muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
        )
    }
}
