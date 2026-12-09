package com.beautystore.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val ColorSuccess = Color(0xFF16A34A)
val ColorWarning = Color(0xFFF59E0B)
val ColorDanger = Color(0xFFE11D48)
val ColorPurple = Color(0xFF9333EA)
val ColorCyan = Color(0xFF0891B2)

enum class ThemeMode(val label: String) {
    SYSTEM("Theo hệ thống"),
    LIGHT("Sáng"),
    DARK("Tối")
}

/**
 * Bảng màu chủ đạo phong cách mỹ phẩm.
 * [light]/[dark]: màu chính cho giao diện sáng/tối; [accentLight]/[accentDark]: màu phụ tạo gradient.
 */
enum class AccentColor(
    val label: String,
    val light: Color,
    val dark: Color,
    val accentLight: Color,
    val accentDark: Color
) {
    ROSE("Hồng phấn", Color(0xFFD6336C), Color(0xFFF783AC), Color(0xFFFF8E72), Color(0xFFFFB199)),
    ROSE_GOLD("Vàng hồng", Color(0xFFB0605F), Color(0xFFE6A4A3), Color(0xFFD8A657), Color(0xFFF2CB8B)),
    BERRY("Tím mọng", Color(0xFF8E44AD), Color(0xFFC39BD3), Color(0xFFE84393), Color(0xFFF59CC8)),
    CORAL("San hô", Color(0xFFE8590C), Color(0xFFFFA06B), Color(0xFFF06595), Color(0xFFF7A1C0)),
    SAGE("Xanh trà", Color(0xFF3F7D5C), Color(0xFF8CC7A6), Color(0xFFB5A642), Color(0xFFD9CF86)),
    OCEAN("Xanh biển", Color(0xFF1C7ED6), Color(0xFF74C0FC), Color(0xFF7950F2), Color(0xFFB197FC))
}

/** true nếu đang hiển thị giao diện tối */
val LocalIsDark = staticCompositionLocalOf { false }

/** Hai màu gradient thương hiệu (dùng cho thẻ nổi bật, nút, ảnh đại diện) */
val LocalBrandGradient = staticCompositionLocalOf { listOf(Color(0xFFD6336C), Color(0xFFFF8E72)) }

fun lightScheme(accent: AccentColor): ColorScheme {
    val p = accent.light
    return lightColorScheme(
        primary = p,
        onPrimary = Color.White,
        primaryContainer = lerp(p, Color.White, 0.84f),
        onPrimaryContainer = lerp(p, Color.Black, 0.45f),
        secondary = accent.accentLight,
        onSecondary = Color.White,
        secondaryContainer = lerp(accent.accentLight, Color.White, 0.85f),
        onSecondaryContainer = lerp(accent.accentLight, Color.Black, 0.5f),
        tertiary = Color(0xFFF59E0B),
        background = lerp(p, Color.White, 0.955f),
        onBackground = Color(0xFF2B1B22),
        surface = Color.White,
        onSurface = Color(0xFF2B1B22),
        surfaceVariant = lerp(p, Color.White, 0.92f),
        onSurfaceVariant = Color(0xFF7A6870),
        outline = lerp(p, Color(0xFFD9CFD3), 0.8f),
        outlineVariant = lerp(p, Color(0xFFEDE6E9), 0.9f),
        error = ColorDanger
    )
}

fun darkScheme(accent: AccentColor): ColorScheme {
    val p = accent.dark
    return darkColorScheme(
        primary = p,
        onPrimary = Color(0xFF2A0F1A),
        primaryContainer = lerp(p, Color(0xFF17101A), 0.72f),
        onPrimaryContainer = lerp(p, Color.White, 0.6f),
        secondary = accent.accentDark,
        onSecondary = Color(0xFF2A0F1A),
        secondaryContainer = lerp(accent.accentDark, Color(0xFF17101A), 0.75f),
        onSecondaryContainer = lerp(accent.accentDark, Color.White, 0.6f),
        tertiary = Color(0xFFFBBF24),
        background = Color(0xFF130E14),
        onBackground = Color(0xFFF1E7EC),
        surface = Color(0xFF1E171F),
        onSurface = Color(0xFFF1E7EC),
        surfaceVariant = Color(0xFF2C222D),
        onSurfaceVariant = Color(0xFFB8A9B1),
        outline = Color(0xFF5A4A55),
        outlineVariant = Color(0xFF3A2F39),
        error = Color(0xFFFB7185)
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

private val AppTypography = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = t.labelMedium.copy(fontWeight = FontWeight.Medium)
    )
}

@Composable
fun BeautyStoreTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accent: AccentColor = AccentColor.ROSE,
    fontScale: Float = 1f,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val density = LocalDensity.current
    val gradient = if (dark) listOf(lerp(accent.dark, Color.Black, 0.25f), lerp(accent.accentDark, Color.Black, 0.3f))
    else listOf(accent.light, accent.accentLight)
    CompositionLocalProvider(
        LocalIsDark provides dark,
        LocalBrandGradient provides gradient,
        LocalDensity provides Density(density.density, density.fontScale * fontScale)
    ) {
        MaterialTheme(
            colorScheme = if (dark) darkScheme(accent) else lightScheme(accent),
            shapes = AppShapes,
            typography = AppTypography,
            content = content
        )
    }
}
