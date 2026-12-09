package com.beautystore.app.ui.bill

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.print.PrintHelper
import com.beautystore.app.data.OrderItem
import com.beautystore.app.data.OrderStatus
import com.beautystore.app.data.SaleOrder
import com.beautystore.app.data.pointMoney
import com.beautystore.app.data.StoreRepository
import com.beautystore.app.i18n.tr
import com.beautystore.app.util.dateTime
import com.beautystore.app.util.vnd
import java.io.File

/** Gửi / in hóa đơn: ảnh PNG, PDF, tin nhắn SMS, in qua dịch vụ in của Android */
object BillSharing {
    private fun dir(context: Context) = File(context.cacheDir, "bills").apply { mkdirs() }

    private fun uriOf(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)

    private fun safeName(code: String) = code.replace(Regex("[^A-Za-z0-9_-]"), "_")

    fun saveImage(context: Context, bmp: Bitmap, code: String): Uri {
        val file = File(dir(context), "HoaDon_${safeName(code)}.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return uriOf(context, file)
    }

    /** PDF khổ giấy bill 80mm (≈ 227pt), chiều cao theo nội dung */
    fun savePdf(context: Context, bmp: Bitmap, code: String): Uri {
        val pageW = 227
        val pageH = (bmp.height.toFloat() * pageW / bmp.width).toInt().coerceAtLeast(1)
        val doc = PdfDocument()
        try {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
            page.canvas.drawBitmap(bmp, null, Rect(0, 0, pageW, pageH), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            doc.finishPage(page)
            val file = File(dir(context), "HoaDon_${safeName(code)}.pdf")
            file.outputStream().use { doc.writeTo(it) }
            return uriOf(context, file)
        } finally {
            doc.close()
        }
    }

    fun share(context: Context, uri: Uri, mime: String, text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, text)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, tr("Gửi hóa đơn")))
    }

    fun shareText(context: Context, text: String, subject: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, tr("Gửi hóa đơn")))
    }

    /** Mở ứng dụng tin nhắn với số của khách và nội dung bill soạn sẵn */
    fun sms(context: Context, phone: String, text: String) {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")).apply { putExtra("sms_body", text) }
        context.startActivity(intent)
    }

    /** In qua dịch vụ in của Android: máy in Wi-Fi, máy in nhiệt có app hỗ trợ (VD RawBT), hoặc lưu PDF */
    fun print(context: Context, bmp: Bitmap, code: String) {
        PrintHelper(context).apply {
            scaleMode = PrintHelper.SCALE_MODE_FIT
            colorMode = PrintHelper.COLOR_MODE_MONOCHROME
        }.printBitmap(tr("Hóa đơn %s", code), bmp)
    }

    /** Lời nhắn đi kèm ảnh / PDF */
    fun shortMessage(o: SaleOrder, storeName: String): String =
        tr("%s cảm ơn quý khách! Hóa đơn %s ngày %s, tổng tiền %s.", storeName.ifBlank { "BeautyStore" }, o.code, o.createdAt.dateTime(), o.total.vnd())

    /** Nội dung bill dạng chữ (SMS / gửi văn bản) */
    fun text(o: SaleOrder, items: List<OrderItem>, storeName: String, footer: String): String = buildString {
        appendLine(storeName.ifBlank { "BeautyStore" }.uppercase() + " - " + tr("HÓA ĐƠN BÁN HÀNG"))
        appendLine(tr("Mã HĐ: %s", o.code))
        appendLine(tr("Ngày: %s", o.createdAt.dateTime()))
        appendLine("--------------------------------")
        val merged = LinkedHashMap<Pair<Long, Long>, Triple<String, Int, Long>>()
        items.forEach { oi ->
            val k = oi.productId to oi.unitPrice
            val cur = merged[k]
            merged[k] = if (cur == null) Triple(oi.productName, oi.quantity, oi.unitPrice) else cur.copy(second = cur.second + oi.quantity)
        }
        merged.values.forEach { (name, qty, price) ->
            appendLine(name)
            appendLine("  $qty x ${price.vnd()} = ${(qty * price).vnd()}")
        }
        appendLine("--------------------------------")
        if (o.discount > 0) appendLine(tr("Giảm giá: -%s", o.discount.vnd()))
        if (o.pointsUsed > 0) appendLine(tr("Dùng điểm: -%s", o.pointMoney.vnd()))
        appendLine(tr("TỔNG THANH TOÁN: %s", o.total.vnd()))
        appendLine(tr("Hình thức: %s", tr(o.paymentMethod)))
        if (o.pointsEarned > 0) appendLine(tr("Điểm tích lũy: +%s", o.pointsEarned))
        if (o.status == OrderStatus.CANCELLED) appendLine(tr("*** ĐƠN HÀNG ĐÃ HỦY ***"))
        append(footer.ifBlank { tr("Cảm ơn quý khách và hẹn gặp lại!") })
    }
}
