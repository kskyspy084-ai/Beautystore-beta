package com.beautystore.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import com.beautystore.app.scanner.ScannerActivity

/**
 * Mở màn hình quét mã vạch / QR / IMEI và trả kết quả qua [onResult].
 * Người dùng bấm đóng hoặc quay lại thì [onResult] không được gọi.
 * Chạy offline trên mọi máy (CameraX + ML Kit nhúng), không cần Google Play services.
 */
object BarcodeScanner {
    private var pending: ((String) -> Unit)? = null

    fun scan(context: Context, onResult: (String) -> Unit) {
        pending = onResult
        val intent = Intent(context, ScannerActivity::class.java)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** Gọi từ ScannerActivity khi đọc được mã */
    fun deliver(code: String) {
        val callback = pending
        pending = null
        callback?.invoke(code)
    }

    /** Gọi khi người dùng đóng màn hình quét */
    fun cancel() {
        pending = null
    }
}

/** Tiếng bíp ngắn xác nhận đã quét / thêm vào giỏ thành công */
fun beep() {
    try {
        val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
        tone.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
        Handler(Looper.getMainLooper()).postDelayed({ tone.release() }, 300)
    } catch (e: Exception) {
        // Một số máy không hỗ trợ ToneGenerator - bỏ qua
    }
}
