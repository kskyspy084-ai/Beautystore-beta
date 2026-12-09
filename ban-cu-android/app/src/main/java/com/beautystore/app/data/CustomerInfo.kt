package com.beautystore.app.data

import java.time.LocalDate
import java.time.ZoneId

/**
 * Ngày sinh khách hàng, lưu dạng chữ: "" (chưa có) | "1995-03-14" | "0000-03-14" (không rõ năm).
 * Năm không bắt buộc vì nhiều khách chỉ cho ngày / tháng - đủ cho ưu đãi sinh nhật.
 */
object Birthday {
    /**
     * Ô nhập ngày sinh: chỉ cần gõ số, tự chèn "/" -> "02" → "02/", "0213" → "02/13/", "02131984" → "02/13/1984".
     * Xóa lùi không bị chèn lại "/"; gõ "2/" tự thành "02/".
     */
    fun mask(value: String, prev: String = ""): String {
        val parts = value.split('/').toMutableList()
        for (i in 0 until minOf(2, parts.size - 1)) { val d = parts[i].filter { it.isDigit() }; if (d.length == 1) parts[i] = "0$d" }
        val d = parts.joinToString("").filter { it.isDigit() }.take(8)
        val adding = value.length > prev.length
        val sb = StringBuilder(d.take(2))
        if (d.length > 2 || (adding && d.length == 2)) sb.append('/').append(d.drop(2).take(2))
        if (d.length > 4 || (adding && d.length == 4)) sb.append('/').append(d.drop(4))
        return sb.toString()
    }

    /** "14/3/1995", "14-03-95", "14/03", "1995-03-14" -> dạng lưu; "" -> ""; không hợp lệ -> null */
    fun parse(input: String): String? {
        val s = input.trim()
        if (s.isEmpty()) return ""
        Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})$""").matchEntire(s)?.let { m ->
            val (y, mo, d) = m.destructured
            return build(d.toInt(), mo.toInt(), y.toInt())
        }
        val parts = s.split('/', '-', '.', ' ').filter { it.isNotBlank() }
        if (parts.size !in 2..3 || parts.any { p -> p.any { !it.isDigit() } }) return null
        val d = parts[0].toInt()
        val mo = parts[1].toInt()
        var y = if (parts.size == 3) parts[2].toInt() else 0
        if (parts.size == 3 && parts[2].length <= 2) y += if (y > LocalDate.now().year % 100) 1900 else 2000
        return build(d, mo, y)
    }

    private fun build(d: Int, mo: Int, y: Int): String? {
        if (mo !in 1..12 || d !in 1..31) return null
        if (y != 0 && (y < 1900 || y > LocalDate.now().year)) return null
        // Kiểm tra ngày có thật (29/02 hợp lệ khi không rõ năm)
        val checkYear = if (y == 0) 2000 else y
        try { LocalDate.of(checkYear, mo, d) } catch (e: Exception) { return null }
        return "%04d-%02d-%02d".format(y, mo, d)
    }

    /** Dạng lưu -> "14/03/1995" | "14/03" | "" */
    fun format(b: String): String {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").matchEntire(b) ?: return ""
        val (y, mo, d) = m.destructured
        return if (y == "0000") "$d/$mo" else "$d/$mo/$y"
    }

    private fun monthDay(b: String): Pair<Int, Int>? {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").matchEntire(b) ?: return null
        return m.groupValues[2].toInt() to m.groupValues[3].toInt()
    }

    private fun today(): LocalDate = LocalDate.now(ZoneId.systemDefault())

    fun isToday(b: String): Boolean = monthDay(b)?.let { (mo, d) -> today().monthValue == mo && today().dayOfMonth == d } ?: false

    fun isThisMonth(b: String, month: Int = today().monthValue): Boolean = monthDay(b)?.first == month

    /** Tuổi (không rõ năm -> null) */
    fun age(b: String): Int? {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})$""").matchEntire(b) ?: return null
        val y = m.groupValues[1].toInt()
        if (y == 0) return null
        val t = today()
        var a = t.year - y
        if (t.monthValue < m.groupValues[2].toInt() || (t.monthValue == m.groupValues[2].toInt() && t.dayOfMonth < m.groupValues[3].toInt())) a--
        return a
    }

    /** "14/03/1995 (31 tuổi)" / "14/03" / "" */
    fun describe(b: String): String = format(b).let { f -> if (f.isEmpty()) "" else f + (age(b)?.let { " ($it tuổi)" } ?: "") }
}

/** Giới tính khách hàng: "" (không rõ) | FEMALE | MALE | OTHER */
object Gender {
    const val FEMALE = "FEMALE"
    const val MALE = "MALE"
    const val OTHER = "OTHER"
    val all = listOf("", FEMALE, MALE, OTHER)

    /** Nhãn tiếng Việt (hiển thị qua tr()) */
    fun label(g: String) = when (g) {
        FEMALE -> "Nữ"
        MALE -> "Nam"
        OTHER -> "Khác"
        else -> "Không rõ"
    }

    /** Chữ trong file Excel -> mã giới tính ("" nếu không nhận ra) */
    fun parse(raw: String): String {
        val k = raw.trim().lowercase()
        return when {
            k.isEmpty() -> ""
            k in setOf("nữ", "nu", "f", "female", "n") -> FEMALE
            k in setOf("nam", "m", "male") -> MALE
            k.startsWith("kh") || k == "other" -> OTHER
            else -> ""
        }
    }
}
