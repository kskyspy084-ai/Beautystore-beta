package com.beautystore.app.ui.bill

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.beautystore.app.data.OrderItem
import com.beautystore.app.data.OrderStatus
import com.beautystore.app.data.PaymentMethod
import com.beautystore.app.data.SaleOrder
import com.beautystore.app.data.pointMoney
import com.beautystore.app.data.StoreRepository
import com.beautystore.app.i18n.tr
import com.beautystore.app.util.dateTime
import com.beautystore.app.util.vnd

/** Thông tin cửa hàng in trên bill */
data class BillStore(
    val name: String,
    val address: String,
    val phone: String,
    val taxCode: String,
    val footer: String
)

/**
 * Vẽ hóa đơn thành ảnh kiểu bill bán lẻ (chữ đen nền trắng để in được cả máy in nhiệt).
 * Vẽ 2 lượt: lượt 1 đo chiều cao, lượt 2 vẽ lên ảnh đúng kích thước.
 */
object BillRenderer {
    private const val W = 720
    private const val PAD = 36
    private const val BASE = 26f

    /** Gộp các dòng cùng sản phẩm + cùng đơn giá (hóa đơn có thể tách theo lô khi xuất kho) */
    private data class Line(val name: String, val qty: Int, val price: Long)

    private fun merge(items: List<OrderItem>): List<Line> {
        val map = LinkedHashMap<Pair<Long, Long>, Line>()
        for (oi in items) {
            val k = oi.productId to oi.unitPrice
            val cur = map[k]
            map[k] = if (cur == null) Line(oi.productName, oi.quantity, oi.unitPrice) else cur.copy(qty = cur.qty + oi.quantity)
        }
        return map.values.toList()
    }

    fun render(order: SaleOrder, items: List<OrderItem>, store: BillStore): Bitmap {
        val height = draw(null, order, items, store)
        val bmp = Bitmap.createBitmap(W, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.WHITE)
        draw(canvas, order, items, store)
        return bmp
    }

    private fun paint(size: Float, bold: Boolean = false, italic: Boolean = false, color: Int = Color.BLACK) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(
                Typeface.SANS_SERIF,
                when {
                    bold && italic -> Typeface.BOLD_ITALIC
                    bold -> Typeface.BOLD
                    italic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
            )
        }

    private fun layout(s: String, p: TextPaint, width: Int, align: Layout.Alignment): StaticLayout =
        StaticLayout.Builder.obtain(s, 0, s.length, p, width.coerceAtLeast(1))
            .setAlignment(align)
            .setIncludePad(false)
            .build()

    private fun draw(c: Canvas?, o: SaleOrder, items: List<OrderItem>, store: BillStore): Int {
        var y = PAD.toFloat()
        val contentW = W - PAD * 2

        fun put(l: StaticLayout, x: Float) {
            if (c != null) {
                c.save(); c.translate(x, y); l.draw(c); c.restore()
            }
        }

        /** Đoạn chữ tự xuống dòng */
        fun text(s: String, p: TextPaint, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL, gap: Float = 6f) {
            if (s.isBlank()) return
            val l = layout(s, p, contentW, align)
            put(l, PAD.toFloat())
            y += l.height + gap
        }

        /** Dòng hai cột: chữ bên trái (tự xuống dòng), số bên phải */
        fun row(left: String, right: String, p: TextPaint, rightPaint: TextPaint = p, gap: Float = 6f) {
            val rw = rightPaint.measureText(right).toInt() + 2
            val l = layout(left, p, contentW - rw - 16, Layout.Alignment.ALIGN_NORMAL)
            val r = layout(right, rightPaint, rw, Layout.Alignment.ALIGN_OPPOSITE)
            put(l, PAD.toFloat())
            put(r, (W - PAD - rw).toFloat())
            y += maxOf(l.height, r.height) + gap
        }

        fun dashed() {
            y += 8f
            if (c != null) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK; strokeWidth = 2f; style = Paint.Style.STROKE
                    pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
                }
                c.drawLine(PAD.toFloat(), y, (W - PAD).toFloat(), y, p)
            }
            y += 18f
        }

        val center = Layout.Alignment.ALIGN_CENTER
        val normal = paint(BASE)
        val small = paint(BASE - 4)
        val bold = paint(BASE, bold = true)
        val gray = paint(BASE - 4, color = Color.rgb(90, 90, 90))

        // ----- Cửa hàng -----
        text(store.name.ifBlank { "BeautyStore" }, paint(BASE + 12, bold = true), center, 8f)
        text(store.address, small, center, 2f)
        if (store.phone.isNotBlank()) text(tr("ĐT: %s", store.phone), small, center, 2f)
        if (store.taxCode.isNotBlank()) text(tr("MST: %s", store.taxCode), small, center, 2f)
        dashed()

        // ----- Thông tin hóa đơn -----
        text(tr("HÓA ĐƠN BÁN HÀNG"), paint(BASE + 6, bold = true), center, 10f)
        row(tr("Số: %s", o.code), o.createdAt.dateTime(), small)
        text(tr("Thu ngân: %s", o.userName), small, gap = 2f)
        val customer = if (o.customerPhone.isNotBlank()) "${o.customerName} - ${o.customerPhone}" else tr(o.customerName)
        text(tr("Khách hàng: %s", customer), small, gap = 2f)
        dashed()

        // ----- Sản phẩm -----
        row(tr("Sản phẩm"), tr("Thành tiền"), paint(BASE - 4, bold = true))
        y += 4f
        for (line in merge(items)) {
            text(line.name, paint(BASE, bold = true), gap = 2f)
            row("   ${line.qty} x ${line.price.vnd()}", (line.price * line.qty).vnd(), gray, normal, gap = 12f)
        }
        dashed()

        // ----- Tổng -----
        row(tr("Tạm tính"), o.subtotal.vnd(), normal)
        if (o.discount > 0) row(tr("Giảm giá"), "-" + o.discount.vnd(), normal)
        if (o.pointsUsed > 0) row(tr("Dùng %s điểm", o.pointsUsed), "-" + o.pointMoney.vnd(), normal)
        y += 4f
        row(tr("TỔNG CỘNG"), o.total.vnd(), paint(BASE + 8, bold = true), gap = 10f)
        row(tr("Thanh toán"), tr(o.paymentMethod), normal)
        if (o.paymentMethod == PaymentMethod.CASH && o.amountPaid > o.total) {
            row(tr("Khách đưa"), o.amountPaid.vnd(), normal)
            row(tr("Tiền thừa"), (o.amountPaid - o.total).vnd(), normal)
        }
        if (o.pointsEarned > 0) row(tr("Điểm tích lũy"), "+${o.pointsEarned}", normal)
        if (o.status == OrderStatus.CANCELLED) {
            y += 8f
            text(tr("*** HÓA ĐƠN ĐÃ HỦY ***"), paint(BASE + 6, bold = true, color = Color.rgb(200, 30, 60)), center)
        }
        dashed()

        // ----- Lời cảm ơn -----
        text(store.footer.ifBlank { tr("Cảm ơn quý khách và hẹn gặp lại!") }, paint(BASE - 2, italic = true), center, 4f)
        return (y + PAD).toInt()
    }
}
