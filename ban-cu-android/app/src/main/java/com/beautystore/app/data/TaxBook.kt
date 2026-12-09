package com.beautystore.app.data

import com.beautystore.app.util.XlsxSheet
import com.beautystore.app.util.XlsxStyle
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

enum class TaxPeriodType { YEAR, QUARTER, MONTH }

/** Kỳ kê khai: cả năm, quý (index 1-4) hoặc tháng (index 1-12) */
data class TaxPeriod(val type: TaxPeriodType, val year: Int, val index: Int = 1) {
    val start: LocalDate
        get() = when (type) {
            TaxPeriodType.YEAR -> LocalDate.of(year, 1, 1)
            TaxPeriodType.QUARTER -> LocalDate.of(year, (index - 1) * 3 + 1, 1)
            TaxPeriodType.MONTH -> LocalDate.of(year, index, 1)
        }

    val end: LocalDate
        get() = when (type) {
            TaxPeriodType.YEAR -> LocalDate.of(year, 12, 31)
            TaxPeriodType.QUARTER -> start.plusMonths(3).minusDays(1)
            TaxPeriodType.MONTH -> start.plusMonths(1).minusDays(1)
        }

    /** Nhãn tiếng Việt ghi trên sổ (biểu mẫu thuế luôn bằng tiếng Việt) */
    val label: String
        get() = when (type) {
            TaxPeriodType.YEAR -> "Năm $year"
            TaxPeriodType.QUARTER -> "Quý ${listOf("I", "II", "III", "IV")[index - 1]} năm $year"
            TaxPeriodType.MONTH -> "Tháng $index năm $year"
        }

    val fileSuffix: String
        get() = when (type) {
            TaxPeriodType.YEAR -> "$year"
            TaxPeriodType.QUARTER -> "Q${index}_$year"
            TaxPeriodType.MONTH -> "T%02d_%d".format(index, year)
        }
}

/** Thông tin hộ kinh doanh in ở đầu sổ */
data class StoreInfo(
    val name: String,
    val address: String,
    val taxCode: String,
    val location: String,
    val representative: String
)

/** Một dòng của sổ: một ngày và tổng tiền bán trong ngày (đã lọc theo hình thức thanh toán) */
data class TaxBookDay(val date: LocalDate, val amount: Long)

/** Cách tính thuế của sổ */
data class TaxRule(
    val vatPercent: Double = 1.5,
    val pitPercent: Double = 0.5,
    /** Thuế TNCN chỉ tính trên phần doanh thu CẢ NĂM vượt ngưỡng này */
    val pitThreshold: Long = 1_000_000_000L
)

/**
 * Số liệu tổng hợp của sổ.
 * @param priorRevenue doanh thu từ 01/01 đến trước kỳ (cùng cách lọc), dùng xét ngưỡng TNCN cả năm
 */
data class TaxBookTotals(
    val total: Long,
    val vat: Long,
    val pit: Long,
    val priorRevenue: Long,
    val daysWithRevenue: Int,
    val days: Int
) {
    val yearToDate: Long get() = priorRevenue + total
}

/**
 * Sổ chi tiết doanh thu bán hàng hóa, dịch vụ - Mẫu số S2a-HKD
 * (Thông tư 152/2025/TT-BTC). Mỗi ngày trong kỳ một dòng.
 */
object TaxBook {
    const val DESC_REVENUE = "Doanh thu bán hàng"
    const val DESC_NONE = "Không có doanh thu"
    private const val FIRST_DATA_ROW = 13

    /** Thuế = tổng tiền × tỷ lệ %, làm tròn đến đồng (giống hàm ROUND(...;0) trong file Excel) */
    fun tax(total: Long, percent: Double): Long =
        BigDecimal(total).multiply(BigDecimal.valueOf(percent)).divide(BigDecimal(100))
            .setScale(0, RoundingMode.HALF_UP).toLong()

    /** Thuế TNCN của cả năm: (doanh thu năm - ngưỡng) × tỷ lệ; không vượt ngưỡng thì bằng 0 */
    fun pitForYear(yearRevenue: Long, rule: TaxRule): Long =
        tax((yearRevenue - rule.pitThreshold).coerceAtLeast(0L), rule.pitPercent)

    /**
     * Thuế TNCN của một kỳ trong năm = thuế tính trên lũy kế đến hết kỳ - thuế tính trên lũy kế trước kỳ.
     * Kỳ cả năm: priorRevenue = 0 nên đúng bằng công thức cả năm. Cộng các kỳ trong năm = thuế cả năm.
     */
    fun pitForPeriod(total: Long, priorRevenue: Long, rule: TaxRule): Long =
        pitForYear(priorRevenue + total, rule) - pitForYear(priorRevenue, rule)

    fun totals(days: List<TaxBookDay>, rule: TaxRule, priorRevenue: Long): TaxBookTotals {
        val total = days.sumOf { it.amount }
        return TaxBookTotals(
            total = total,
            vat = tax(total, rule.vatPercent),
            pit = pitForPeriod(total, priorRevenue, rule),
            priorRevenue = priorRevenue,
            daysWithRevenue = days.count { it.amount > 0 },
            days = days.size
        )
    }

    /** Định dạng số tiền có dấu chấm ngăn cách (dùng trong ghi chú của sổ) */
    private fun money(v: Long) = "%,d".format(v).replace(',', '.')

    /** Số hiệu chứng từ: số thứ tự + năm, VD 001/2026 */
    fun voucherNo(index: Int, year: Int) = "%03d/%d".format(index, year)

    private fun pct(p: Double): String = BigDecimal.valueOf(p).stripTrailingZeros().toPlainString()

    private fun orDots(label: String, value: String, dots: String) =
        if (value.isBlank()) "$label$dots" else "$label ${value.trim()}"

    fun buildSheet(
        info: StoreInfo,
        period: TaxPeriod,
        days: List<TaxBookDay>,
        rule: TaxRule,
        priorRevenue: Long,
        signDate: LocalDate
    ): XlsxSheet {
        val x = XlsxSheet("S2a-HKD")
        val bold = x.style(XlsxStyle(bold = true, wrap = true))
        val formCode = x.style(XlsxStyle(bold = true, hAlign = "center", wrap = true))
        val formNote = x.style(XlsxStyle(italic = true, hAlign = "center", wrap = true))
        val title = x.style(XlsxStyle(bold = true, hAlign = "center"))
        val center = x.style(XlsxStyle(hAlign = "center"))
        val th = x.style(XlsxStyle(size = 10.0, bold = true, hAlign = "center", wrap = true, border = true))
        val thIdx = x.style(XlsxStyle(size = 10.0, italic = true, hAlign = "center", wrap = true, border = true))
        val tdCenter = x.style(XlsxStyle(hAlign = "center", border = true))
        val tdDate = x.style(XlsxStyle(hAlign = "center", border = true, numFmt = 164))
        val tdText = x.style(XlsxStyle(hAlign = "left", border = true, indent = 1))
        val tdMoney = x.style(XlsxStyle(hAlign = "right", border = true, numFmt = 3))
        val tdBlank = x.style(XlsxStyle(border = true))
        val sumLabel = x.style(XlsxStyle(hAlign = "center", border = true, wrap = true))
        val sumLabelBold = x.style(XlsxStyle(bold = true, hAlign = "center", border = true, wrap = true))
        val sumMoneyBold = x.style(XlsxStyle(bold = true, hAlign = "right", border = true, numFmt = 3))
        val signItalic = x.style(XlsxStyle(italic = true, hAlign = "center"))
        val signBold = x.style(XlsxStyle(bold = true, hAlign = "center"))
        val note = x.style(XlsxStyle(size = 10.0, italic = true, hAlign = "left", vAlign = "top", wrap = true))

        x.width(1, 2.66); x.width(2, 15.11); x.width(3, 16.66); x.width(4, 32.55); x.width(5, 25.22)

        // ----- Phần đầu -----
        // Gộp A:C và cho xuống dòng để tên / địa chỉ dài không bị cắt bởi ô "Mẫu số"
        x.text(1, 1, orDots("HỘ, CÁ NHÂN KINH DOANH:", info.name, "......"), bold); x.merge(1, 1, 1, 3)
        x.text(1, 4, "Mẫu số S2a-HKD", formCode); x.merge(1, 4, 1, 5)
        x.text(2, 1, orDots("Địa chỉ:", info.address, "............................................."), bold); x.merge(2, 1, 2, 3)
        x.text(2, 4, "(Kèm theo Thông tư số 152/2025/TT-BTC ngày 31 tháng 12 năm 2025 của Bộ trưởng Bộ Tài chính)", formNote)
        x.merge(2, 4, 2, 5)
        x.text(3, 1, orDots("Mã số thuế:", info.taxCode, "........................................"), bold); x.merge(3, 1, 3, 3)
        x.merge(3, 4, 3, 5)
        // Chiều cao dòng theo số dòng chữ ước tính (vùng A:C chứa khoảng 32 ký tự / dòng)
        fun lineHeight(text: String, min: Double) = maxOf(min, 16.5 * ((text.length + 31) / 32))
        x.height(1, lineHeight(orDots("HỘ, CÁ NHÂN KINH DOANH:", info.name, "......"), 33.0))
        x.height(2, lineHeight(orDots("Địa chỉ:", info.address, "..."), 33.0))
        x.height(3, lineHeight(orDots("Mã số thuế:", info.taxCode, "..."), 21.0))

        x.text(6, 2, "SỔ CHI TIẾT DOANH THU BÁN HÀNG HÓA, DỊCH VỤ", title); x.merge(6, 2, 6, 4)
        x.text(7, 2, orDots("Địa điểm kinh doanh:", info.location, "..............................."), center); x.merge(7, 2, 7, 4)
        x.text(8, 2, "Kỳ kê khai: ${period.label}", center); x.merge(8, 2, 8, 4)

        // ----- Tiêu đề bảng -----
        x.text(10, 2, "Chứng từ", th); x.blank(10, 3, th); x.merge(10, 2, 10, 3)
        x.text(10, 4, "Diễn giải", th); x.blank(11, 4, th); x.merge(10, 4, 11, 4)
        x.text(10, 5, "Số tiền", th); x.blank(11, 5, th); x.merge(10, 5, 11, 5)
        x.text(11, 2, "Số hiệu", th); x.text(11, 3, "Ngày, tháng", th)
        x.text(12, 2, "A", thIdx); x.text(12, 3, "B", thIdx); x.text(12, 4, "C", thIdx); x.number(12, 5, 1.0, thIdx)
        x.height(10, 18.0); x.height(11, 18.0)

        // ----- Mỗi ngày một dòng -----
        var r = FIRST_DATA_ROW
        days.forEachIndexed { i, d ->
            x.text(r, 2, voucherNo(i + 1, period.year), tdCenter)
            x.date(r, 3, d.date, tdDate)
            x.text(r, 4, if (d.amount > 0) DESC_REVENUE else DESC_NONE, tdText)
            x.number(r, 5, d.amount.toDouble(), tdMoney)
            r++
        }
        val lastData = r - 1

        // ----- Tổng cộng và thuế (công thức Excel, kèm giá trị tính sẵn) -----
        val t = totals(days, rule, priorRevenue)
        val totalRow = r
        val vatRow = r + 1
        val pitRow = r + 2
        val sumF = if (days.isEmpty()) "0" else "SUM(E$FIRST_DATA_ROW:E$lastData)"
        fun summary(row: Int, label: String, labelStyle: Int, f: String, cached: Long, moneyStyle: Int) {
            x.blank(row, 2, tdBlank); x.blank(row, 3, tdBlank)
            x.text(row, 4, label, labelStyle)
            x.formula(row, 5, f, cached.toDouble(), moneyStyle)
        }
        summary(totalRow, "Tổng cộng", sumLabel, sumF, t.total, tdMoney)
        summary(vatRow, "Thuế GTGT", sumLabel, "ROUND(E$totalRow*${pct(rule.vatPercent)}/100,0)", t.vat, tdMoney)
        // TNCN: chỉ tính phần doanh thu cả năm vượt ngưỡng. Kỳ quý/tháng: trừ phần thuế đã thuộc các kỳ trước trong năm
        val pitLimit = rule.pitThreshold
        val pr = pct(rule.pitPercent)
        val pitF = if (priorRevenue <= 0L) "ROUND(MAX(0,E$totalRow-$pitLimit)*$pr/100,0)"
        else "ROUND(MAX(0,E$totalRow+$priorRevenue-$pitLimit)*$pr/100,0)-ROUND(MAX(0,$priorRevenue-$pitLimit)*$pr/100,0)"
        summary(pitRow, "Thuế TNCN", sumLabel, pitF, t.pit, tdMoney)
        summary(r + 3, "Tổng số thuế GTGT phải nộp", sumLabelBold, "E$vatRow", t.vat, sumMoneyBold)
        summary(r + 4, "Tổng số thuế TNCN phải nộp", sumLabelBold, "E$pitRow", t.pit, sumMoneyBold)

        // ----- Ghi chú cách tính (để người đọc sổ kiểm tra được số liệu) -----
        val noteText = buildString {
            append("Ghi chú: Thuế GTGT = ").append(pct(rule.vatPercent).replace('.', ',')).append("% × Tổng cộng. ")
            append("Thuế TNCN = (Tổng doanh thu cả năm − ").append(money(pitLimit)).append(") × ")
                .append(pr.replace('.', ',')).append("%, bằng 0 nếu doanh thu cả năm không vượt ").append(money(pitLimit)).append(" đồng.")
            if (period.type != TaxPeriodType.YEAR) {
                append(" Doanh thu từ 01/01/").append(period.year).append(" đến trước kỳ: ").append(money(priorRevenue))
                    .append(" đồng; lũy kế đến hết kỳ: ").append(money(t.yearToDate)).append(" đồng.")
            }
        }
        x.text(r + 5, 2, noteText, note); x.merge(r + 5, 2, r + 5, 5)
        x.height(r + 5, if (period.type == TaxPeriodType.YEAR) 27.0 else 40.0)

        // ----- Chữ ký -----
        val s = r + 7
        x.text(s, 4, "Ngày ${signDate.dayOfMonth} tháng ${signDate.monthValue} năm ${signDate.year}", signItalic); x.merge(s, 4, s, 5)
        x.text(s + 1, 4, "NGƯỜI ĐẠI DIỆN HỘ KINH DOANH/", signBold); x.merge(s + 1, 4, s + 1, 5)
        x.text(s + 2, 4, "CÁ NHÂN KINH DOANH", signBold); x.merge(s + 2, 4, s + 2, 5)
        x.text(s + 3, 4, "(Ký, họ tên và đóng dấu (nếu có))", signItalic); x.merge(s + 3, 4, s + 3, 5)
        if (info.representative.isNotBlank()) {
            x.text(s + 8, 4, info.representative.trim(), signBold); x.merge(s + 8, 4, s + 8, 5)
        }

        x.freezeRows = 12
        x.printTitleRows = 10..12
        return x
    }
}
