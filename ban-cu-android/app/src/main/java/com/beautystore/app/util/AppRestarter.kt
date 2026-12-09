package com.beautystore.app.util

import android.content.Context
import android.content.Intent

/** Khởi động lại ứng dụng (sau khi thay database: khôi phục sao lưu, bật/tắt chế độ demo) */
object AppRestarter {
    fun restart(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }
}
