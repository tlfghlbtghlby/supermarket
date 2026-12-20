package com.supermarket.debtbook.kt

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.OutputStream

object Pdf {
    /** كشف حساب زبون أو مورد بصفحات A4 */
    fun statement(
        out: OutputStream, store: String, phone: String, title: String, name: String, cur: String,
        rows: List<Triple<String, String, String>>, // التاريخ، البيان، المبلغ
        balanceLabel: String, balance: Double, logo: Bitmap?,
        extra: List<String> = emptyList(),
    ) {
        val doc = PdfDocument()
        val w = 595; val h = 842; val m = 36f
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 12f }
        val tb = TextPaint(tp).apply { typeface = Typeface.DEFAULT_BOLD }
        val big = TextPaint(tb).apply { textSize = 20f }
        val line = Paint().apply { color = Color.LTGRAY; strokeWidth = 1f }
        var page = 0
        var pg: PdfDocument.Page? = null
        var c: Canvas? = null
        var y = 0f
        fun startPage() {
            pg?.let { doc.finishPage(it) }
            page++
            pg = doc.startPage(PdfDocument.PageInfo.Builder(w, h, page).create())
            c = pg!!.canvas
            y = m
        }
        fun text(t: String, p: TextPaint, al: Layout.Alignment, x: Float = m, width: Int = (w - 2 * m).toInt()) {
            val l = StaticLayout.Builder.obtain(t, 0, t.length, p, width).setAlignment(al).build()
            c!!.save(); c!!.translate(x, y); l.draw(c!!); c!!.restore()
            y += l.height + 4
        }
        startPage()
        if (logo != null) {
            val lw = 110f; val lh = logo.height * lw / logo.width
            c!!.drawBitmap(Bitmap.createScaledBitmap(logo, lw.toInt(), lh.toInt().coerceAtLeast(1), true), (w - lw) / 2, y, null)
            y += lh + 8
        }
        text(store, big, Layout.Alignment.ALIGN_CENTER)
        if (phone.isNotBlank()) text("هاتف: $phone", tp, Layout.Alignment.ALIGN_CENTER)
        y += 6
        text("$title: $name", tb, Layout.Alignment.ALIGN_OPPOSITE)
        text("التاريخ: ${fmtDate(nowIso())}", tp, Layout.Alignment.ALIGN_OPPOSITE)
        y += 6
        c!!.drawLine(m, y, w - m, y, line); y += 8
        text("$balanceLabel: ${fmtMoney(balance)} $cur", big, Layout.Alignment.ALIGN_OPPOSITE)
        for (x in extra) text(x, tb, Layout.Alignment.ALIGN_OPPOSITE)
        y += 6
        c!!.drawLine(m, y, w - m, y, line); y += 8
        text("المبلغ  /  البيان  /  التاريخ", tb, Layout.Alignment.ALIGN_OPPOSITE)
        for ((d, desc, amt) in rows) {
            if (y > h - 90) startPage()
            text("$d   •   $desc   •   $amt", tp, Layout.Alignment.ALIGN_OPPOSITE)
            c!!.drawLine(m, y, w - m, y, line); y += 4
        }
        pg?.let { doc.finishPage(it) }
        doc.writeTo(out)
        doc.close()
    }
}
