package com.supermarket.debtbook.kt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File

/** شعار المحل يُحفظ محلياً على الجهاز */
object Logo {
    private fun file(ctx: Context) = File(ctx.filesDir, "logo.png")

    fun save(ctx: Context, uri: Uri) {
        val raw = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: throw IllegalArgumentException("تعذر قراءة الصورة")
        val maxW = 384
        val b = if (raw.width > maxW) Bitmap.createScaledBitmap(raw, maxW, (raw.height * maxW.toFloat() / raw.width).toInt().coerceAtLeast(1), true) else raw
        // خلفية بيضاء بدل الشفافية ليظهر جيداً في الطباعة
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        c.drawColor(android.graphics.Color.WHITE)
        c.drawBitmap(b, 0f, 0f, null)
        file(ctx).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun load(ctx: Context): Bitmap? = file(ctx).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    fun delete(ctx: Context) { file(ctx).delete() }
}
