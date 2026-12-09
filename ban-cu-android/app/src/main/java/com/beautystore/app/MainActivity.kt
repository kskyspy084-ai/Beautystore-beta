package com.beautystore.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.beautystore.app.ui.AppRoot
import com.beautystore.app.ui.theme.LocalIsDark
import com.beautystore.app.ui.theme.BeautyStoreTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as BeautyStoreApp).container
        val settings = container.settings
        setContent {
            BeautyStoreTheme(
                themeMode = settings.themeMode,
                accent = settings.accent,
                fontScale = settings.fontScale
            ) {
                // Đồng bộ màu thanh trạng thái với màu chủ đạo
                val view = LocalView.current
                val statusColor = MaterialTheme.colorScheme.background.toArgb()
                val navColor = MaterialTheme.colorScheme.surface.toArgb()
                val dark = LocalIsDark.current
                SideEffect {
                    window.statusBarColor = statusColor
                    window.navigationBarColor = navColor
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !dark
                    controller.isAppearanceLightNavigationBars = !dark
                }
                CompositionLocalProvider(LocalContainer provides container) {
                    AppRoot()
                }
            }
        }
    }
}
