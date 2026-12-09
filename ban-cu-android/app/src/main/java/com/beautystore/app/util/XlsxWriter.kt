package com.beautystore.app.util

import java.io.OutputStream
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.TreeMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Định dạng một ô. numFmt: 0 = General, 3 = #,##0, 164 = dd/mm/yyyy */
data class XlsxStyle(
    val size: Double = 12.0,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val hAlign: String? = null,
    val vAlign: String = "center",
    val wrap: Boolean = false,
    val border: Boolean = false,
    val numFmt: Int = 0,
    val indent: Int = 0
)

/**
 * Ghi file .xlsx một trang tính (không cần thư viện ngoài): chữ, số, ngày, công thức (kèm giá trị tính sẵn),
 * gộp ô, độ rộng cột, chiều cao dòng, cố định dòng tiêu đề, lặp tiêu đề khi in, khổ A4 vừa chiều ngang.
 */
class XlsxSheet(private val name: String) {
    private sealed class Value {
        class Text(val s: String) : Value()
        class Num(val d: Double) : Value()
        class Formula(val f: String, val cached: Double) : Value()
    }

    private class Cell(val value: Value?, val style: Int)

    private val styles = mutableListOf(XlsxStyle())
    private val rows = TreeMap<Int, TreeMap<Int, Cell>>()
    private val heights = HashMap<Int, Double>()
    private val widths = TreeMap<Int, Double>()
    private val merges = ArrayList<String>()

    var font = "Times New Roman"
    var printTitleRows: IntRange? = null
    var freezeRows = 0
    var showGridLines = false

    fun style(s: XlsxStyle): Int {
        val i = styles.indexOf(s)
        if (i >= 0) return i
        styles += s
        return styles.size - 1
    }

    private fun put(row: Int, col: Int, v: Value?, style: Int) {
        rows.getOrPut(row) { TreeMap() }[col] = Cell(v, style)
    }

    fun text(row: Int, col: Int, s: String, style: Int = 0) = put(row, col, Value.Text(s), style)
    fun number(row: Int, col: Int, d: Double, style: Int = 0) = put(row, col, Value.Num(d), style)
    fun date(row: Int, col: Int, d: LocalDate, style: Int) = number(row, col, excelSerial(d), style)
    fun formula(row: Int, col: Int, f: String, cached: Double, style: Int = 0) = put(row, col, Value.Formula(f, cached), style)
    fun blank(row: Int, col: Int, style: Int) = put(row, col, null, style)
    fun merge(r1: Int, c1: Int, r2: Int, c2: Int) { merges += ref(r1, c1) + ":" + ref(r2, c2) }
    fun width(col: Int, w: Double) { widths[col] = w }
    fun height(row: Int, h: Double) { heights[row] = h }

    companion object {
        fun colName(col: Int): String {
            var n = col
            val sb = StringBuilder()
            while (n > 0) {
                val r = (n - 1) % 26
                sb.insert(0, ('A' + r))
                n = (n - 1) / 26
            }
            return sb.toString()
        }

        fun ref(row: Int, col: Int) = colName(col) + row

        fun excelSerial(d: LocalDate): Double = ChronoUnit.DAYS.between(LocalDate.of(1899, 12, 30), d).toDouble()

        private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

        private fun num(d: Double) = if (d % 1.0 == 0.0 && kotlin.math.abs(d) < 1e15) d.toLong().toString() else d.toString()

        private const val NS_MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        private const val NS_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        private const val HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
    }

    private fun contentTypes() = HEAD +
        "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
        "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
        "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
        "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
        "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
        "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
        "</Types>"

    private fun rootRels() = HEAD +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"$NS_REL/officeDocument\" Target=\"xl/workbook.xml\"/>" +
        "</Relationships>"

    private fun workbookRels() = HEAD +
        "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
        "<Relationship Id=\"rId1\" Type=\"$NS_REL/worksheet\" Target=\"worksheets/sheet1.xml\"/>" +
        "<Relationship Id=\"rId2\" Type=\"$NS_REL/styles\" Target=\"styles.xml\"/>" +
        "</Relationships>"

    private fun workbook(): String {
        val sb = StringBuilder(HEAD)
        sb.append("<workbook xmlns=\"$NS_MAIN\" xmlns:r=\"$NS_REL\"><sheets>")
        sb.append("<sheet name=\"").append(esc(name)).append("\" sheetId=\"1\" r:id=\"rId1\"/></sheets>")
        printTitleRows?.let { r ->
            sb.append("<definedNames><definedName name=\"_xlnm.Print_Titles\" localSheetId=\"0\">'")
                .append(esc(name.replace("'", "''"))).append("'!\$").append(r.first).append(":\$").append(r.last)
                .append("</definedName></definedNames>")
        }
        sb.append("<calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>")
        return sb.toString()
    }

    private fun stylesXml(): String {
        val fonts = styles.map { Triple(it.size, it.bold, it.italic) }.distinct()
        val sb = StringBuilder(HEAD)
        sb.append("<styleSheet xmlns=\"$NS_MAIN\">")
        sb.append("<numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"dd/mm/yyyy\"/></numFmts>")
        sb.append("<fonts count=\"").append(fonts.size).append("\">")
        for ((size, bold, italic) in fonts) {
            sb.append("<font>")
            if (bold) sb.append("<b/>")
            if (italic) sb.append("<i/>")
            sb.append("<sz val=\"").append(num(size)).append("\"/><name val=\"").append(esc(font)).append("\"/><family val=\"1\"/></font>")
        }
        sb.append("</fonts>")
        sb.append("<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>")
        sb.append("<borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border>")
        sb.append("<border><left style=\"thin\"><color auto=\"1\"/></left><right style=\"thin\"><color auto=\"1\"/></right>")
        sb.append("<top style=\"thin\"><color auto=\"1\"/></top><bottom style=\"thin\"><color auto=\"1\"/></bottom><diagonal/></border></borders>")
        sb.append("<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>")
        sb.append("<cellXfs count=\"").append(styles.size).append("\">")
        for (s in styles) {
            val fontId = fonts.indexOf(Triple(s.size, s.bold, s.italic))
            sb.append("<xf numFmtId=\"").append(s.numFmt).append("\" fontId=\"").append(fontId)
                .append("\" fillId=\"0\" borderId=\"").append(if (s.border) 1 else 0)
                .append("\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment")
            s.hAlign?.let { sb.append(" horizontal=\"").append(it).append("\"") }
            sb.append(" vertical=\"").append(s.vAlign).append("\"")
            if (s.wrap) sb.append(" wrapText=\"1\"")
            if (s.indent > 0) sb.append(" indent=\"").append(s.indent).append("\"")
            sb.append("/></xf>")
        }
        sb.append("</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>")
        sb.append("</styleSheet>")
        return sb.toString()
    }

    private fun sheetXml(): String {
        val sb = StringBuilder(HEAD)
        sb.append("<worksheet xmlns=\"$NS_MAIN\" xmlns:r=\"$NS_REL\">")
        sb.append("<sheetPr><pageSetUpPr fitToPage=\"1\"/></sheetPr>")
        sb.append("<sheetViews><sheetView workbookViewId=\"0\"")
        if (!showGridLines) sb.append(" showGridLines=\"0\"")
        if (freezeRows > 0) {
            sb.append("><pane ySplit=\"").append(freezeRows).append("\" topLeftCell=\"A").append(freezeRows + 1)
                .append("\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>")
        } else sb.append("/></sheetViews>")
        sb.append("<sheetFormatPr defaultRowHeight=\"15.6\"/>")
        if (widths.isNotEmpty()) {
            sb.append("<cols>")
            for ((c, w) in widths) sb.append("<col min=\"").append(c).append("\" max=\"").append(c)
                .append("\" width=\"").append(num(w)).append("\" customWidth=\"1\"/>")
            sb.append("</cols>")
        }
        sb.append("<sheetData>")
        val allRows = (rows.keys + heights.keys).toSortedSet()
        for (r in allRows) {
            sb.append("<row r=\"").append(r).append("\"")
            heights[r]?.let { sb.append(" ht=\"").append(num(it)).append("\" customHeight=\"1\"") }
            sb.append(">")
            rows[r]?.forEach { (c, cell) ->
                sb.append("<c r=\"").append(ref(r, c)).append("\"")
                if (cell.style != 0) sb.append(" s=\"").append(cell.style).append("\"")
                when (val v = cell.value) {
                    null -> sb.append("/>")
                    is Value.Text -> sb.append(" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(esc(v.s)).append("</t></is></c>")
                    is Value.Num -> sb.append("><v>").append(num(v.d)).append("</v></c>")
                    is Value.Formula -> sb.append("><f>").append(esc(v.f)).append("</f><v>").append(num(v.cached)).append("</v></c>")
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData>")
        if (merges.isNotEmpty()) {
            sb.append("<mergeCells count=\"").append(merges.size).append("\">")
            merges.forEach { sb.append("<mergeCell ref=\"").append(it).append("\"/>") }
            sb.append("</mergeCells>")
        }
        sb.append("<printOptions horizontalCentered=\"1\"/>")
        sb.append("<pageMargins left=\"0.5\" right=\"0.4\" top=\"0.6\" bottom=\"0.6\" header=\"0.3\" footer=\"0.3\"/>")
        sb.append("<pageSetup paperSize=\"9\" orientation=\"portrait\" fitToWidth=\"1\" fitToHeight=\"0\"/>")
        sb.append("</worksheet>")
        return sb.toString()
    }

    fun write(out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            fun entry(path: String, content: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry("[Content_Types].xml", contentTypes())
            entry("_rels/.rels", rootRels())
            entry("xl/workbook.xml", workbook())
            entry("xl/_rels/workbook.xml.rels", workbookRels())
            entry("xl/styles.xml", stylesXml())
            entry("xl/worksheets/sheet1.xml", sheetXml())
        }
    }
}
