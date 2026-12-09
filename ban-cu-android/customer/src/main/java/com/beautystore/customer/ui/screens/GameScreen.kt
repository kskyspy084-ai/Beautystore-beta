package com.beautystore.customer.ui.screens

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.beautystore.customer.appState
import com.beautystore.customer.ui.theme.*

/**
 * Mini game Tiến lên mở ngay trong app. App gửi kèm mã đăng nhập ngắn hạn (#app_token=...)
 * nên trang game tự đăng nhập đúng tài khoản app, khách không phải nhập số điện thoại / mật khẩu.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GameScreen(onBack: () -> Unit) {
    val st = appState()
    var url by remember { mutableStateOf<String?>(null) }
    var web by remember { mutableStateOf<WebView?>(null) }
    LaunchedEffect(Unit) {
        val tok = try { st.repo.api.gameToken() } catch (e: Exception) { null }
        url = GAME_URL + (if (!tok.isNullOrBlank()) "#app_token=$tok" else "")
    }
    BackHandler { if (web?.canGoBack() == true) web?.goBack() else onBack() }
    DisposableEffect(Unit) { onDispose { web?.destroy() } }
    Column(Modifier.fillMaxSize().background(Color.White)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Quay lại", tint = Ink) }
            Text("Mini game Tiến lên", style = MaterialTheme.typography.titleMedium)
        }
        val u = url
        if (u == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
        } else {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        webViewClient = WebViewClient()
                        webChromeClient = WebChromeClient()
                        loadUrl(u)
                        web = this
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
