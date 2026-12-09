package com.beautystore.app.util

import com.beautystore.app.i18n.I18n
import com.beautystore.app.i18n.Lang
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

private val moneyFormatVi = DecimalFormat(
    "#,###",
    DecimalFormatSymbols(Locale.US).apply {
        groupingSeparator = '.'
        decimalSeparator = ','
    }
)
private val moneyFormatEn = DecimalFormat("#,###", DecimalFormatSymbols(Locale.US))

/** Tiền VNĐ: "1.250.000 đ" (Tiếng Việt) hoặc "1,250,000 ₫" (English) */
fun Long.vnd(): String =
    if (I18n.lang == Lang.EN) moneyFormatEn.format(this) + " ₫" else moneyFormatVi.format(this) + " đ"
fun Int.vnd(): String = toLong().vnd()

// Bộ định dạng ngày tạo một lần, dùng chung (DateTimeFormatter an toàn đa luồng) thay vì tạo mới mỗi lần hiển thị
private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val dateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

fun Long.dateTime(): String = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).format(dateTimeFormatter)
fun Long.date(): String = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).format(dateFormatter)

object DateUtils {
    const val MINUTE = 60_000L
    const val HOUR = 3_600_000L
    const val DAY = 86_400_000L

    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun startOfDay(t: Long): Long =
        Instant.ofEpochMilli(t).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

    fun endOfDay(t: Long): Long =
        Instant.ofEpochMilli(t).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1

    fun startOfMonth(t: Long): Long =
        Instant.ofEpochMilli(t).atZone(zone).toLocalDate().withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()

    fun startOfYear(t: Long): Long =
        Instant.ofEpochMilli(t).atZone(zone).toLocalDate().withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()

    fun plusMonths(t: Long, months: Int): Long =
        Instant.ofEpochMilli(t).atZone(zone).plusMonths(months.toLong()).toInstant().toEpochMilli()
}

enum class RangePreset(val label: String) {
    TODAY("Hôm nay"),
    LAST7("7 ngày"),
    THIS_MONTH("Tháng này"),
    LAST_MONTH("Tháng trước"),
    THIS_YEAR("Năm nay"),
    ALL("Tất cả");

    fun range(now: Long = System.currentTimeMillis()): Pair<Long, Long> = when (this) {
        TODAY -> DateUtils.startOfDay(now) to DateUtils.endOfDay(now)
        LAST7 -> DateUtils.startOfDay(now - 6 * DateUtils.DAY) to DateUtils.endOfDay(now)
        THIS_MONTH -> DateUtils.startOfMonth(now) to DateUtils.endOfDay(now)
        LAST_MONTH -> {
            val thisMonth = DateUtils.startOfMonth(now)
            DateUtils.startOfMonth(thisMonth - 1) to thisMonth - 1
        }
        THIS_YEAR -> DateUtils.startOfYear(now) to DateUtils.endOfDay(now)
        ALL -> 0L to Long.MAX_VALUE
    }
}

/** Tiện ích hạn sử dụng */
object Expiry {
    fun today(): Long = DateUtils.startOfDay(System.currentTimeMillis())

    /** Số ngày còn lại tính từ hôm nay (âm = đã hết hạn) */
    fun daysLeft(expiryDate: Long, today: Long = today()): Int =
        Math.floorDiv(expiryDate - today + DateUtils.HOUR * 12, DateUtils.DAY).toInt()

    fun label(days: Int): String = when {
        days < 0 -> com.beautystore.app.i18n.tr("Hết hạn %s ngày", -days)
        days == 0 -> com.beautystore.app.i18n.tr("Hết hạn hôm nay")
        else -> com.beautystore.app.i18n.tr("Còn %s ngày", days)
    }

    /** Ngày chọn từ DatePicker (00:00 UTC) -> 00:00 giờ máy cùng ngày */
    fun fromPickerUtc(utcMillis: Long): Long =
        Instant.ofEpochMilli(utcMillis).atZone(java.time.ZoneOffset.UTC).toLocalDate()
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** 00:00 giờ máy -> mốc UTC cho DatePicker */
    fun toPickerUtc(localMillis: Long): Long =
        Instant.ofEpochMilli(localMillis).atZone(ZoneId.systemDefault()).toLocalDate()
            .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
}
