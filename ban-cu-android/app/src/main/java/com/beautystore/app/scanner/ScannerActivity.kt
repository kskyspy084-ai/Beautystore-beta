package com.beautystore.app.scanner

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.beautystore.app.BeautyStoreApp
import com.beautystore.app.i18n.tr
import com.beautystore.app.ui.components.BarcodeScanner
import com.beautystore.app.ui.theme.BeautyStoreTheme
import java.util.concurrent.Executors

/**
 * Màn hình quét mã vạch / QR / IMEI bằng camera.
 * Dùng CameraX + ML Kit bản nhúng nên chạy trên mọi máy Android 8+,
 * không phụ thuộc Google Play services, không cần mạng.
 */
class ScannerActivity : ComponentActivity() {
    private var delivered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = (application as BeautyStoreApp).container.settings
        setContent {
            BeautyStoreTheme(themeMode = settings.themeMode, accent = settings.accent, fontScale = settings.fontScale) {
                ScannerScreen(
                    onDetected = { code -> deliver(code) },
                    onClose = { finish() }
                )
            }
        }
    }

    private fun deliver(code: String) {
        if (delivered) return
        delivered = true
        vibrate()
        finish()
        BarcodeScanner.deliver(code)
    }

    private fun vibrate() {
        try {
            @Suppress("DEPRECATION")
            val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            v?.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) {
            // bỏ qua nếu máy không hỗ trợ rung
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing && !delivered) BarcodeScanner.cancel()
    }
}

/** Phân tích từng khung hình camera, báo mã đầu tiên đọc được */
private class BarcodeAnalyzer(private val onDetected: (String) -> Unit) : ImageAnalysis.Analyzer {
    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS).build()
    )

    @Volatile
    private var done = false

    @androidx.annotation.OptIn(markerClass = [ExperimentalGetImage::class])
    override fun analyze(imageProxy: ImageProxy) {
        val media = imageProxy.image
        if (media == null || done) {
            imageProxy.close()
            return
        }
        val input = InputImage.fromMediaImage(media, imageProxy.imageInfo.rotationDegrees)
        scanner.process(input)
            .addOnSuccessListener { barcodes ->
                val value = barcodes.firstNotNullOfOrNull { b -> b.rawValue?.trim()?.takeIf { it.isNotEmpty() } }
                if (value != null && !done) {
                    done = true
                    onDetected(value)
                }
            }
            .addOnCompleteListener { imageProxy.close() }
    }

    fun close() = scanner.close()
}

@Composable
private fun ScannerScreen(onDetected: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var askedOnce by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        askedOnce = true
    }
    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    var torchOn by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (hasPermission) {
            CameraPreview(
                torchOn = torchOn,
                onDetected = onDetected,
                onError = { cameraError = it },
                modifier = Modifier.fillMaxSize()
            )
            ScanOverlay(Modifier.fillMaxSize())
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.CameraAlt, null, tint = Color.White, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text(tr("Cần quyền camera để quét mã vạch"), color = Color.White, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                if (askedOnce) {
                    Button(onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        )
                    }) { Text(tr("Mở cài đặt")) }
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedButton(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text(tr("Cấp quyền"), color = Color.White)
                }
            }
        }

        // Thanh trên: đóng + đèn flash
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, tr("Đóng"), tint = Color.White) }
            Text(tr("Quét mã vạch"), color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (hasPermission) {
                IconButton(onClick = { torchOn = !torchOn }) {
                    Icon(
                        if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                        if (torchOn) tr("Tắt đèn") else tr("Bật đèn"),
                        tint = if (torchOn) Color(0xFFFBBF24) else Color.White
                    )
                }
            }
        }

        // Phần dưới: hướng dẫn + nhập tay
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            cameraError?.let {
                Text(tr("Không mở được camera: %s", it), color = Color(0xFFF87171), textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
            }
            if (hasPermission) {
                Text(
                    tr("Đưa mã vạch hoặc IMEI vào trong khung"),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.5f), MaterialTheme.shapes.small).padding(horizontal = 12.dp, vertical = 6.dp)
                )
                Spacer(Modifier.height(16.dp))
            }
            FilledTonalButton(onClick = { showManual = true }) {
                Icon(Icons.Default.Keyboard, null)
                Spacer(Modifier.width(8.dp))
                Text(tr("Nhập mã thủ công"))
            }
        }
    }

    if (showManual) {
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showManual = false },
            title = { Text(tr("Nhập mã thủ công")) },
            text = {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.trim() },
                    label = { Text(tr("Mã vạch / IMEI / SKU")) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (code.isNotEmpty()) onDetected(code) }),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = { if (code.isNotEmpty()) onDetected(code) }, enabled = code.isNotEmpty()) { Text(tr("Đồng ý")) }
            },
            dismissButton = { TextButton(onClick = { showManual = false }) { Text(tr("Hủy")) } }
        )
    }
}

@Composable
private fun CameraPreview(
    torchOn: Boolean,
    onDetected: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val latestOnDetected by rememberUpdatedState(onDetected)

    DisposableEffect(lifecycleOwner) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val analyzer = BarcodeAnalyzer { code -> latestOnDetected(code) }

        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                            )
                            .build()
                    )
                    .build()
                    .also { it.setAnalyzer(analysisExecutor, analyzer) }
                provider.unbindAll()
                camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (e: Exception) {
                onError(e.message ?: e.javaClass.simpleName)
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            try {
                providerFuture.get().unbindAll()
            } catch (e: Exception) {
                // bỏ qua
            }
            analyzer.close()
            analysisExecutor.shutdown()
        }
    }

    LaunchedEffect(camera, torchOn) {
        val cam = camera
        if (cam != null && cam.cameraInfo.hasFlashUnit()) cam.cameraControl.enableTorch(torchOn)
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}

/** Lớp phủ tối xung quanh khung quét + vạch đỏ chạy lên xuống */
@Composable
private fun ScanOverlay(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "scanline")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Reverse),
        label = "scanline"
    )
    Canvas(modifier) {
        val frameW = size.width * 0.8f
        val frameH = frameW * 0.6f
        val left = (size.width - frameW) / 2f
        val top = (size.height - frameH) / 2f - size.height * 0.05f
        val dim = Color.Black.copy(alpha = 0.55f)
        // 4 vùng tối quanh khung
        drawRect(dim, Offset(0f, 0f), androidx.compose.ui.geometry.Size(size.width, top))
        drawRect(dim, Offset(0f, top + frameH), androidx.compose.ui.geometry.Size(size.width, size.height - top - frameH))
        drawRect(dim, Offset(0f, top), androidx.compose.ui.geometry.Size(left, frameH))
        drawRect(dim, Offset(left + frameW, top), androidx.compose.ui.geometry.Size(size.width - left - frameW, frameH))
        // viền khung
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(left, top),
            size = androidx.compose.ui.geometry.Size(frameW, frameH),
            cornerRadius = CornerRadius(24f, 24f),
            style = Stroke(width = 4f)
        )
        // vạch quét
        val y = top + 12f + (frameH - 24f) * progress
        drawLine(Color(0xFFEF4444), Offset(left + 16f, y), Offset(left + frameW - 16f, y), strokeWidth = 4f)
    }
}
