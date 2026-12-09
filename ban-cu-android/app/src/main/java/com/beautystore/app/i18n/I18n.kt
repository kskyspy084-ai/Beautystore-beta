package com.beautystore.app.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

enum class Lang(val code: String, val nativeName: String) {
    VI("vi", "Tiếng Việt"),
    EN("en", "English")
}

/**
 * Ngôn ngữ hiện tại. Là Compose state nên khi đổi ngôn ngữ,
 * mọi màn hình đang hiển thị tự vẽ lại ngay, không cần khởi động lại ứng dụng.
 */
object I18n {
    var lang by mutableStateOf(Lang.VI)
}

/**
 * Dịch một chuỗi. Khóa là câu tiếng Việt gốc; "%s" là chỗ điền tham số.
 * VD: tr("Còn %s", 5) -> "Còn 5" / "5 left"
 */
fun tr(key: String, vararg args: Any?): String {
    val pattern = when (I18n.lang) {
        Lang.VI -> key
        Lang.EN -> EnStrings.map[key] ?: key
    }
    if (args.isEmpty()) return pattern
    return try {
        String.format(Locale.US, pattern, *args)
    } catch (e: Exception) {
        pattern
    }
}
