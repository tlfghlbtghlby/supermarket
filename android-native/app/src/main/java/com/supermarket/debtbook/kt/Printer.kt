package com.supermarket.debtbook.kt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class PrinterException(message: String) : Exception(message)

data class ReceiptLine(val label: String, val value: String, val bold: Boolean = false)

/** طباعة حرارية ESC/POS عبر البلوتوث: الوصل يُرسم صورة (ليدعم العربية بشكل صحيح على كل الطابعات) */
object Printer {
    private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    const val WIDTH_58 = 384
    const val WIDTH_80 = 576

    @SuppressLint("MissingPermission")
    fun bonded(ctx: Context): List<BluetoothDevice> {
        val ad = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter ?: return emptyList()
        return try { ad.bondedDevices.toList() } catch (e: SecurityException) { emptyList() }
    }

    fun renderReceipt(title: String, sub: String, lines: List<ReceiptLine>, footer: String, width: Int, fixOrientation: Boolean, font: Typeface? = null, logo: Bitmap? = null): Bitmap {
        val pad = 8f
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = AColor.BLACK; textSize = 26f; typeface = font ?: Typeface.DEFAULT }
        val tpB = TextPaint(tp).apply { typeface = Typeface.create(font ?: Typeface.DEFAULT, Typeface.BOLD) }
        val big = TextPaint(tpB).apply { textSize = 34f }
        val inner = (width - pad * 2).toInt()
        fun layout(t: String, p: TextPaint, al: Layout.Alignment) = StaticLayout.Builder.obtain(t, 0, t.length, p, inner).setAlignment(al).build()
        val parts = ArrayList<StaticLayout>()
        val gap = ArrayList<Int>()
        parts += layout(title, big, Layout.Alignment.ALIGN_CENTER); gap += 4
        if (sub.isNotBlank()) { parts += layout(sub, tp, Layout.Alignment.ALIGN_CENTER); gap += 4 }
        parts += layout("-".repeat(40), tp, Layout.Alignment.ALIGN_CENTER); gap += 2
        lines.forEach {
            parts += layout("${it.label}: ${it.value}", if (it.bold) tpB else tp, Layout.Alignment.ALIGN_OPPOSITE)
            gap += 6
        }
        parts += layout("-".repeat(40), tp, Layout.Alignment.ALIGN_CENTER); gap += 2
        if (footer.isNotBlank()) { parts += layout(footer, tp, Layout.Alignment.ALIGN_CENTER); gap += 4 }
        val logoH = if (logo != null) (logo.height * minOf(width / 2f, logo.width.toFloat()) / logo.width).toInt() + 8 else 0
        val h = (pad * 2 + parts.sumOf { it.height } + gap.sum() + 40 + logoH).toInt()
        val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(AColor.WHITE)
        var y = pad
        if (logo != null) {
            val lw = minOf(width / 2f, logo.width.toFloat()); val lh = (logo.height * lw / logo.width).toInt().coerceAtLeast(1)
            c.drawBitmap(Bitmap.createScaledBitmap(logo, lw.toInt(), lh, true), (width - lw) / 2f, y, null)
            y += lh + 8
        }
        parts.forEachIndexed { i, l ->
            c.save(); c.translate(pad, y); l.draw(c); c.restore()
            y += l.height + gap[i]
        }
        if (fixOrientation) {
            val m = android.graphics.Matrix().apply { postRotate(180f) }
            return Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        return bmp
    }

    /** يحوّل الصورة إلى أوامر GS v 0 (رسم نقطي) على شرائح */
    fun rasterChunks(bmp: Bitmap, rowsPerChunk: Int): List<ByteArray> {
        val w = bmp.width
        val bytesPerRow = (w + 7) / 8
        val px = IntArray(w * bmp.height)
        bmp.getPixels(px, 0, w, 0, 0, w, bmp.height)
        val out = ArrayList<ByteArray>()
        var y = 0
        while (y < bmp.height) {
            val rows = minOf(rowsPerChunk, bmp.height - y)
            val b = ByteArrayOutputStream()
            b.write(byteArrayOf(0x1D, 0x76, 0x30, 0x00, (bytesPerRow and 0xFF).toByte(), (bytesPerRow shr 8).toByte(), (rows and 0xFF).toByte(), (rows shr 8).toByte()))
            for (r in 0 until rows) {
                for (bx in 0 until bytesPerRow) {
                    var v = 0
                    for (bit in 0 until 8) {
                        val x = bx * 8 + bit
                        if (x < w) {
                            val p = px[(y + r) * w + x]
                            val lum = (AColor.red(p) * 299 + AColor.green(p) * 587 + AColor.blue(p) * 114) / 1000
                            if (lum < 140) v = v or (0x80 shr bit)
                        }
                    }
                    b.write(v)
                }
            }
            out += b.toByteArray()
            y += rows
        }
        return out
    }

    @SuppressLint("MissingPermission")
    suspend fun print(ctx: Context, address: String, bmp: Bitmap, batch: Boolean) = withContext(Dispatchers.IO) {
        if (android.os.Build.VERSION.SDK_INT >= 31 && androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            throw PrinterException("اسمح للتطبيق بالوصول إلى الأجهزة القريبة (البلوتوث): من إعدادات الهاتف ← التطبيقات ← الأذونات")
        val ad: BluetoothAdapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
            ?: throw PrinterException("البلوتوث غير متوفر على هذا الجهاز")
        if (!ad.isEnabled) throw PrinterException("شغّل البلوتوث أولاً")
        val dev = try { ad.getRemoteDevice(address) } catch (e: Exception) { throw PrinterException("عنوان الطابعة غير صحيح، اختر الطابعة من الإعدادات") }
        try { ad.cancelDiscovery() } catch (_: Exception) { }
        // نجرّب ثلاث طرق للاتصال لأن بعض الطابعات الرخيصة لا تقبل إلا إحداها
        var sock: android.bluetooth.BluetoothSocket? = null
        var last: Exception? = null
        val makers = listOf<() -> android.bluetooth.BluetoothSocket>(
            { dev.createRfcommSocketToServiceRecord(SPP) },
            { dev.createInsecureRfcommSocketToServiceRecord(SPP) },
            { dev.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType).invoke(dev, 1) as android.bluetooth.BluetoothSocket },
        )
        for (mk in makers) {
            try {
                val sk = mk()
                sk.connect()
                sock = sk
                break
            } catch (e: Exception) { last = e; delay(300) }
        }
        if (sock == null) {
            if (last is SecurityException) throw PrinterException("اسمح للتطبيق بالوصول إلى الأجهزة القريبة (البلوتوث) من إعدادات الهاتف")
            throw PrinterException("تعذر الاتصال بالطابعة. تأكد أنها مشغّلة وقريبة ومقترنة بالهاتف، وأنها غير متصلة بجهاز آخر")
        }
        try {
            val os = sock.outputStream
            os.write(byteArrayOf(0x1B, 0x40))
            val chunks = rasterChunks(bmp, if (batch) 24 else 128)
            for (c in chunks) {
                os.write(c); os.flush()
                if (batch) delay(120) else delay(20)
            }
            os.write(byteArrayOf(0x0A, 0x0A, 0x0A, 0x0A))
            os.flush()
            delay(400)
        } catch (e: java.io.IOException) {
            throw PrinterException("انقطع الاتصال أثناء الطباعة. جرّب تفعيل «وضع الدفعات» من إعدادات الطابعة")
        } finally {
            try { sock.close() } catch (_: Exception) {}
        }
    }
}
