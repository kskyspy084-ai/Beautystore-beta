package com.beautystore.customer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Màu theo thiết kế app khách
val Ink = Color(0xFF2B1D24)
val Muted = Color(0xFF6B5B63)
val Line = Color(0xFFEEE3E7)
val Bg = Color(0xFFFBF6F7)
val Accent = Color(0xFFB5174F)
val AccentSoft = Color(0xFFFCE7EF)
val GoldBg = Color(0xFFF4E3BF)
val GoldInk = Color(0xFF6B4A0E)
val Placeholder = Color(0xFFF3E6EC)
val OnDark = Color(0xFFE9D9E0)
val Success = Color(0xFF166534)
val SuccessBg = Color(0xFFE7F6EC)
val Danger = Color(0xFF9F1239)
val Warning = Color(0xFF9A3412)
val WarningBg = Color(0xFFFFF1E0)

private val Colors = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    primaryContainer = AccentSoft,
    onPrimaryContainer = Accent,
    secondary = Ink,
    onSecondary = Color.White,
    background = Bg,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFF6EEF1),
    onSurfaceVariant = Muted,
    outline = Line,
    outlineVariant = Line,
    error = Danger
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun CustomerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = AppTypography, content = content)
}
