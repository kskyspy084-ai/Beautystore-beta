package com.beautystore.app.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.beautystore.app.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** Lưu ảnh sản phẩm vào bộ nhớ riêng của ứng dụng (đã thu nhỏ, xoay đúng chiều) */
object ProductImages {
    private const val MAX_SIZE = 1000

    suspend fun import(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= MAX_SIZE && bounds.outHeight / (sample * 2) >= MAX_SIZE) sample *= 2
        val bitmap = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: error(tr("Không đọc được ảnh"))

        val orientation = try {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        // Thu nhỏ CHÍNH XÁC để cạnh dài <= MAX_SIZE (bước giải mã ở trên chỉ giảm theo bội số 2,
        // ảnh còn tới ~2000px) và xoay đúng chiều - gộp trong một lần vẽ. Ảnh nhỏ hơn giữ nguyên.
        val scale = minOf(1f, MAX_SIZE.toFloat() / maxOf(bitmap.width, bitmap.height))
        val rotated = if (degrees != 0f || scale < 1f) {
            val m = Matrix().apply { postScale(scale, scale); postRotate(degrees) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true).also { if (it !== bitmap) bitmap.recycle() }
        } else bitmap

        val dir = File(context.filesDir, "product_images").apply { mkdirs() }
        val file = File(dir, "p_${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { rotated.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        rotated.recycle()
        file.absolutePath
    }

    fun delete(path: String) {
        if (path.isNotBlank()) File(path).delete()
    }
}

/** Bảng màu pastel cho ảnh đại diện khi sản phẩm chưa có ảnh */
private val pastelGradients = listOf(
    listOf(Color(0xFFFBC2EB), Color(0xFFA18CD1)),
    listOf(Color(0xFFFFD1A9), Color(0xFFFF8FAB)),
    listOf(Color(0xFFFAD0C4), Color(0xFFF1A7C5)),
    listOf(Color(0xFFC2E9FB), Color(0xFFA1C4FD)),
    listOf(Color(0xFFD4FC79), Color(0xFF96E6A1)),
    listOf(Color(0xFFFDCBF1), Color(0xFFE6A5D8)),
    listOf(Color(0xFFFFECD2), Color(0xFFFCB69F)),
    listOf(Color(0xFFE0C3FC), Color(0xFF8EC5FC))
)

private fun initials(text: String): String =
    text.split(' ', '-', '\'').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "?" }

/**
 * Ảnh sản phẩm. Luôn vẽ nền gradient pastel + chữ viết tắt thương hiệu,
 * nếu có ảnh thì Coil tải ảnh (ở luồng nền, tự thu nhỏ đúng kích thước ô) phủ lên trên.
 * Không đọc ổ đĩa trên luồng giao diện, không dùng BoxWithConstraints -> cuộn danh sách mượt.
 * @param label chữ dùng để tạo viết tắt (thường là thương hiệu, không có thì tên sản phẩm)
 */
@OptIn(ExperimentalTextApi::class)
@Composable
fun ProductThumb(
    imagePath: String,
    label: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp)
) {
    val text = remember(label) { initials(label) }
    val colors = remember(label) { pastelGradients[Math.floorMod(label.hashCode(), pastelGradients.size)] }
    val measurer = rememberTextMeasurer()
    val context = LocalContext.current
    Box(
        modifier
            .clip(shape)
            .drawWithCache {
                val brush = Brush.linearGradient(colors)
                val fontSize = (minOf(size.width, size.height) * 0.3f).coerceAtLeast(1f).toSp()
                val layout = measurer.measure(
                    text,
                    TextStyle(color = Color.White, fontWeight = FontWeight.Bold, fontSize = fontSize)
                )
                val topLeft = Offset(
                    (size.width - layout.size.width) / 2f,
                    (size.height - layout.size.height) / 2f
                )
                onDrawBehind {
                    drawRect(brush)
                    drawText(layout, topLeft = topLeft)
                }
            }
    ) {
        if (imagePath.isNotBlank()) {
            val request = remember(imagePath) {
                // Ảnh chụp trong máy (đường dẫn file) hoặc ảnh trên web (http/https)
                val source: Any = if (imagePath.startsWith("http://") || imagePath.startsWith("https://")) imagePath else File(imagePath)
                ImageRequest.Builder(context).data(source).crossfade(true).build()
            }
            AsyncImage(
                model = request,
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
