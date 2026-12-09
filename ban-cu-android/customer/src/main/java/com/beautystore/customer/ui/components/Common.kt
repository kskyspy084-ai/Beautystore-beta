package com.beautystore.customer.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.beautystore.customer.ui.theme.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------- Định dạng ----------------

fun Long.vnd(): String = "%,d".format(this).replace(',', '.') + "đ"
fun Int.num(): String = "%,d".format(this).replace(',', '.')
fun Long.num(): String = "%,d".format(this).replace(',', '.')
fun Long.date(): String = SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date(this))
fun Long.dateTime(): String = SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.US).format(Date(this))
fun Double.mult(): String = java.math.BigDecimal.valueOf(this).stripTrailingZeros().toPlainString().replace('.', ',')

fun Context.toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

fun hexColor(hex: String?, fallback: Color = Muted): Color = try {
    Color(android.graphics.Color.parseColor(hex ?: ""))
} catch (e: Exception) {
    fallback
}

// ---------------- Tải dữ liệu ----------------

/** Trạng thái tải dữ liệu của một màn hình */
class LoadState<T> {
    var data by mutableStateOf<T?>(null)
    var error by mutableStateOf<String?>(null)
    var loading by mutableStateOf(true)
    var tick by mutableStateOf(0)
    fun reload() { tick++ }
}

/** Tải dữ liệu khi vào màn hình (và khi [keys] đổi hoặc gọi reload()) */
@Composable
fun <T> rememberLoad(vararg keys: Any?, block: suspend () -> T): LoadState<T> {
    val state = remember(*keys) { LoadState<T>() }
    val current by rememberUpdatedState(block)
    LaunchedEffect(state, state.tick) {
        state.loading = true
        try {
            state.data = current()
            state.error = null
        } catch (e: Exception) {
            state.error = e.message ?: "Có lỗi xảy ra"
        } finally {
            state.loading = false
        }
    }
    return state
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun ErrorBox(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.CloudOff, null, tint = Muted, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(10.dp))
        Text(message, color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onRetry) { Text("Thử lại") }
    }
}

@Composable
fun EmptyBox(message: String, modifier: Modifier = Modifier) {
    Text(message, color = Muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
        modifier = modifier.fillMaxWidth().padding(32.dp))
}

// ---------------- Thành phần ----------------

@Composable
fun AppHeader(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (onBack != null) 6.dp else 20.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Quay lại", tint = Ink) }
        }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        actions()
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelMedium, color = Muted, letterSpacing = 0.6.sp,
        modifier = modifier
    )
}

/** Nhãn hạng thành viên */
@Composable
fun TierChip(name: String?, multiplier: Double?, gold: Boolean = true) {
    if (name.isNullOrBlank()) return
    Text(
        name + (multiplier?.let { " · x" + it.mult() } ?: ""),
        color = if (gold) GoldInk else Color.White,
        fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.background(if (gold) GoldBg else Accent, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp)
    )
}

/** Nhãn trạng thái nhỏ */
@Composable
fun StatusTag(text: String, fg: Color, bg: Color) {
    Text(
        text, color = fg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.background(bg, RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 3.dp)
    )
}

/** Ô ảnh sản phẩm: luôn có nền + chữ viết tắt; có [imageUrl] thì ảnh phủ lên (lỗi tải ảnh vẫn còn chữ viết tắt) */
@Composable
fun ProductArt(name: String?, modifier: Modifier = Modifier, corner: Dp = 14.dp, imageUrl: String? = null) {
    val initials = (name ?: "").split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }
    Box(modifier.clip(RoundedCornerShape(corner)).background(Placeholder), contentAlignment = Alignment.Center) {
        Text(initials, color = Accent.copy(alpha = 0.55f), fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
        if (!imageUrl.isNullOrBlank()) {
            coil.compose.AsyncImage(
                model = imageUrl,
                contentDescription = name,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}

/** Ảnh mã QR (vẽ ngay trong máy, không cần mạng) */
@Composable
fun QrImage(content: String, size: Dp, description: String, modifier: Modifier = Modifier) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val bitmap = remember(content, px) { qrBitmap(content, px) }
    Box(modifier.border(1.dp, Line, RoundedCornerShape(14.dp)).background(Color.White, RoundedCornerShape(14.dp)).padding(10.dp)) {
        Image(bitmap.asImageBitmap(), contentDescription = description, modifier = Modifier.size(size))
    }
}

fun qrBitmap(text: String, px: Int): Bitmap {
    val matrix = QRCodeWriter().encode(
        text, BarcodeFormat.QR_CODE, px, px,
        mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.CHARACTER_SET to "UTF-8")
    )
    val w = matrix.width
    val h = matrix.height
    val pixels = IntArray(w * h)
    val dark = 0xFF2B1D24.toInt()
    val light = 0xFFFFFFFF.toInt()
    for (y in 0 until h) for (x in 0 until w) pixels[y * w + x] = if (matrix.get(x, y)) dark else light
    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(pixels, 0, w, 0, 0, w, h) }
}

/** Thẻ nền trắng viền mảnh */
@Composable
fun LineCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp)).border(1.dp, Line, RoundedCornerShape(16.dp)).padding(14.dp),
        content = content
    )
}

// ---------------- Giá ưu đãi ----------------

/** Giá hiển thị: có ưu đãi thì giá đỏ + giá gốc gạch ngang */
@Composable
fun PriceText(price: Long, original: Long?, modifier: Modifier = Modifier, big: Boolean = false) {
    val onDeal = original != null && original > price
    Column(modifier) {
        Text(
            price.vnd(),
            color = if (onDeal) Danger else Accent,
            fontWeight = FontWeight.ExtraBold,
            style = if (big) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleSmall
        )
        if (onDeal) {
            Text(
                original!!.vnd(),
                color = Muted,
                style = (if (big) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelSmall)
                    .copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough)
            )
        }
    }
}

/** Nhãn "-30%" / "Thanh lý -50%" đặt trên ảnh sản phẩm */
@Composable
fun DealBadge(percent: Int, kindLabel: String? = null, modifier: Modifier = Modifier) {
    if (percent <= 0) return
    Text(
        (kindLabel?.let { "$it " } ?: "") + "-$percent%",
        color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelSmall,
        modifier = modifier.background(Danger, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}
