package com.beautystore.app.util

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream
import java.math.BigDecimal
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipFile

/**
 * Đọc bảng tính .xlsx (Excel, Google Sheets, WPS...) hoặc .csv thành danh sách dòng.
 * Tự viết bằng trình đọc XML có sẵn của Android, không cần thư viện ngoài:
 * - Chỉ đọc trang tính ĐẦU TIÊN
 * - Ô kiểu ngày được trả về dạng số seri Excel (xử lý ở [ImportParse.date])
 */
object SpreadsheetReader {
    const val MAX_ROWS = 100_000

    fun read(file: File): List<Array<String>> =
        if (isZip(file)) readXlsx(file) else readCsv(file.inputStream())

    private fun isZip(file: File): Boolean = file.inputStream().use { s ->
        val b = ByteArray(2)
        s.read(b) == 2 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte()
    }

    // ---------------- XLSX ----------------

    private fun readXlsx(file: File): List<Array<String>> = ZipFile(file).use { zip ->
        val shared = zip.getEntry("xl/sharedStrings.xml")?.let { e -> zip.getInputStream(e).use { parseSharedStrings(it) } } ?: emptyList()
        val sheetPath = firstSheetPath(zip)
        val entry = zip.getEntry(sheetPath)
            ?: zip.entries().asSequence().filter { it.name.startsWith("xl/worksheets/") && it.name.endsWith(".xml") }
                .minByOrNull { it.name }
            ?: error("Không tìm thấy trang tính trong file Excel")
        zip.getInputStream(entry).use { parseSheet(it, shared) }
    }

    /** Đường dẫn trang tính đầu tiên theo workbook.xml (thường là xl/worksheets/sheet1.xml) */
    private fun firstSheetPath(zip: ZipFile): String {
        val default = "xl/worksheets/sheet1.xml"
        try {
            val wb = zip.getEntry("xl/workbook.xml") ?: return default
            var rid: String? = null
            zip.getInputStream(wb).use { input ->
                val p = newParser(input)
                while (p.next() != XmlPullParser.END_DOCUMENT) {
                    if (p.eventType == XmlPullParser.START_TAG && p.name == "sheet") {
                        for (i in 0 until p.attributeCount) {
                            val n = p.getAttributeName(i)
                            if (n == "r:id" || n == "id") rid = p.getAttributeValue(i)
                        }
                        break
                    }
                }
            }
            val relsEntry = zip.getEntry("xl/_rels/workbook.xml.rels") ?: return default
            val target = zip.getInputStream(relsEntry).use { input ->
                val p = newParser(input)
                var found: String? = null
                while (p.next() != XmlPullParser.END_DOCUMENT) {
                    if (p.eventType == XmlPullParser.START_TAG && p.name == "Relationship" &&
                        p.getAttributeValue(null, "Id") == rid
                    ) {
                        found = p.getAttributeValue(null, "Target"); break
                    }
                }
                found
            } ?: return default
            return when {
                target.startsWith("/") -> target.removePrefix("/")
                target.startsWith("xl/") -> target
                else -> "xl/" + target
            }
        } catch (e: Exception) {
            return default
        }
    }

    private fun newParser(input: InputStream): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        setInput(input, null)
    }

    /** sharedStrings.xml: mỗi <si> là một chuỗi, có thể gồm nhiều đoạn <r><t> (chữ có định dạng) */
    private fun parseSharedStrings(input: InputStream): List<String> {
        val out = ArrayList<String>()
        val p = newParser(input)
        val sb = StringBuilder()
        var inSi = false
        var inT = false
        var inPhonetic = false
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "si" -> { inSi = true; sb.setLength(0) }
                    "t" -> inT = inSi && !inPhonetic
                    "rPh" -> inPhonetic = true
                }
                XmlPullParser.TEXT -> if (inT) sb.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "si" -> { out += sb.toString(); inSi = false }
                    "t" -> inT = false
                    "rPh" -> inPhonetic = false
                }
            }
        }
        return out
    }

    /** "AB12" -> chỉ số cột 27 (0-based) */
    private fun columnIndex(ref: String): Int {
        var n = 0
        for (ch in ref) {
            if (ch in 'A'..'Z') n = n * 26 + (ch - 'A' + 1) else if (ch in 'a'..'z') n = n * 26 + (ch - 'a' + 1) else break
        }
        return n - 1
    }

    private fun parseSheet(input: InputStream, shared: List<String>): List<Array<String>> {
        val rows = ArrayList<Array<String>>()
        val p = newParser(input)
        var current: ArrayList<String>? = null
        var rowIndex = 0
        var col = -1
        var type: String? = null
        var value = StringBuilder()
        var inValue = false
        var nextCol = 0
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "row" -> {
                        // Bù các dòng trống bị bỏ qua (thuộc tính r = số dòng, bắt đầu từ 1)
                        val r = p.getAttributeValue(null, "r")?.toIntOrNull()
                        if (r != null) while (rows.size < r - 1) rows.add(emptyArray<String>())
                        current = ArrayList(); nextCol = 0; rowIndex++
                    }
                    "c" -> {
                        val ref = p.getAttributeValue(null, "r")
                        col = if (ref != null) columnIndex(ref) else nextCol
                        type = p.getAttributeValue(null, "t")
                        value = StringBuilder()
                    }
                    "v", "t" -> inValue = true
                }
                XmlPullParser.TEXT -> if (inValue) value.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "v", "t" -> inValue = false
                    "c" -> {
                        val raw = value.toString()
                        val text = when (type) {
                            "s" -> raw.trim().toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                            "b" -> if (raw == "1") "TRUE" else "FALSE"
                            else -> raw
                        }
                        val row = current
                        if (row != null && col >= 0) {
                            while (row.size < col) row += ""
                            if (row.size == col) row += text else row[col] = text
                            nextCol = col + 1
                        }
                    }
                    "row" -> {
                        current?.let { rows += it.toTypedArray() }
                        current = null
                        check(rows.size <= MAX_ROWS + 1) { "TOO_MANY_ROWS" }
                    }
                }
            }
        }
        return rows
    }

    // ---------------- CSV ----------------

    private fun readCsv(input: InputStream): List<Array<String>> {
        var text = input.use { it.readBytes() }.toString(Charsets.UTF_8)
        if (text.startsWith("\uFEFF")) text = text.substring(1)
        val firstLine = text.substringBefore('\n')
        val sep = when {
            firstLine.count { it == ';' } > firstLine.count { it == ',' } -> ';'
            firstLine.count { it == '\t' } > firstLine.count { it == ',' } -> '\t'
            else -> ','
        }
        val rows = ArrayList<Array<String>>()
        val row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else quoted = false
                } else cell.append(ch)
            } else when (ch) {
                '"' -> quoted = true
                sep -> { row += cell.toString(); cell.setLength(0) }
                '\r' -> {}
                '\n' -> {
                    row += cell.toString(); cell.setLength(0)
                    rows += row.toTypedArray(); row.clear()
                    check(rows.size <= MAX_ROWS + 1) { "TOO_MANY_ROWS" }
                }
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row.toTypedArray() }
        return rows
    }
}

/** Chuyển giá trị ô bảng tính theo thói quen nhập liệu Việt Nam */
object ImportParse {
    /** Chuẩn hóa tên cột: bỏ dấu, chữ thường, bỏ ký tự đặc biệt. "Mã SKU *" -> "masku" */
    fun key(s: String): String {
        val noMarks = Normalizer.normalize(s.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
        return noMarks.lowercase().filter { it.isLetterOrDigit() }
    }

    /** Tiền / số lượng: "1.250.000", "1,250,000", "1250000", "1.25E6", "1250000.0", "250.000 đ" */
    fun number(raw: String): BigDecimal? {
        var s = raw.trim().lowercase().replace("vnđ", "").replace("vnd", "").replace("đ", "").replace("₫", "")
            .replace(" ", "").replace("\u00A0", "")
        if (s.isEmpty()) return null
        val negative = s.startsWith("-")
        if (negative) s = s.substring(1)
        s = when {
            s.contains('e') -> s
            Regex("^\\d{1,3}([.,]\\d{3})+$").matches(s) -> s.replace(".", "").replace(",", "")
            s.count { it == '.' } == 1 && s.count { it == ',' } == 0 -> s
            s.count { it == ',' } == 1 && s.count { it == '.' } == 0 -> s.replace(',', '.')
            Regex("^\\d{1,3}(\\.\\d{3})+,\\d+$").matches(s) -> s.replace(".", "").replace(',', '.')
            Regex("^\\d{1,3}(,\\d{3})+\\.\\d+$").matches(s) -> s.replace(",", "")
            else -> s
        }
        return try {
            val v = BigDecimal(s)
            if (negative) v.negate() else v
        } catch (e: Exception) {
            null
        }
    }

    fun money(raw: String): Long? = number(raw)?.setScale(0, java.math.RoundingMode.HALF_UP)?.toLong()
    fun int(raw: String): Int? = number(raw)?.setScale(0, java.math.RoundingMode.HALF_UP)?.toInt()

    /** Có / Không */
    fun bool(raw: String): Boolean? = when (key(raw)) {
        "" -> null
        "co", "c", "x", "yes", "y", "true", "1", "dung", "d" -> true
        "khong", "k", "no", "n", "false", "0", "sai" -> false
        else -> null
    }

    /** Số điện thoại: bỏ ký tự thừa, thêm số 0 đầu bị Excel làm mất, đổi +84 -> 0 */
    fun phone(raw: String): String {
        var d = raw.trim()
        // Excel có thể lưu dạng số thực "901234567.0" hoặc "9.01234567E8"
        if (d.contains('E') || d.contains('e') || d.endsWith(".0")) {
            number(d)?.let { d = it.setScale(0, java.math.RoundingMode.HALF_UP).toPlainString() }
        }
        d = d.filter { it.isDigit() }
        if (d.startsWith("84") && d.length == 11) d = "0" + d.substring(2)
        if (d.length == 9 && !d.startsWith("0")) d = "0$d"
        return d
    }

    private val dateFormats = listOf(
        "d/M/yyyy H:mm:ss", "d/M/yyyy H:mm", "d/M/yyyy", "d-M-yyyy H:mm", "d-M-yyyy", "d.M.yyyy",
        "yyyy-M-d H:mm:ss", "yyyy-M-d H:mm", "yyyy-M-d", "yyyy/M/d H:mm", "yyyy/M/d"
    ).map { DateTimeFormatter.ofPattern(it) }

    /** Ngày (giờ): "25/12/2024", "25/12/2024 14:30", "2024-12-25", hoặc số seri ngày của Excel (45651.6) -> epoch ms giờ máy */
    fun date(raw: String): Long? {
        val s = raw.trim().replace(Regex("\\s+"), " ")
        if (s.isEmpty()) return null
        val zone = ZoneId.systemDefault()
        number(s)?.let { serial ->
            val v = serial.toDouble()
            if (v in 1.0..2_958_465.0 && !s.contains('/') && !s.contains('-')) {
                val days = kotlin.math.floor(v).toLong()
                val millisOfDay = ((v - days) * 86_400_000).toLong()
                return LocalDate.of(1899, 12, 30).plusDays(days).atStartOfDay(zone).toInstant().toEpochMilli() + millisOfDay
            }
        }
        for (f in dateFormats) {
            try {
                return LocalDateTime.parse(s, f).atZone(zone).toInstant().toEpochMilli()
            } catch (e: Exception) { /* thử mẫu tiếp theo */ }
            try {
                return LocalDate.parse(s, f).atStartOfDay(zone).toInstant().toEpochMilli()
            } catch (e: Exception) { /* thử mẫu tiếp theo */ }
        }
        return null
    }
}
