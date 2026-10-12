package com.hushbox.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.util.LruCache

/**
 * Вырезает значок по маске лаунчера.
 *
 * Adaptive-иконки уже прозрачны за маской, повторная обрезка их не меняет.
 * Квадратный legacy-PNG без маски получает те же скруглённые углы, что и на домашнем экране.
 * Контур — [AdaptiveIconDrawable.getIconMask]: та же системная маска, что у лаунчера.
 * Исходный bitmap освобождается, если создана новая копия.
 */
internal fun Bitmap.applyLauncherIconMask(): Bitmap {
    if (width < 2 || height < 2) return this
    val mask = systemIconMask(width, height) ?: return this
    val masked = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(masked)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(this, 0f, 0f, paint)
    paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    canvas.drawBitmap(mask, 0f, 0f, paint)
    recycle()
    return masked
}

private val maskLock = Any()
private val maskCache = LruCache<Long, Bitmap>(8)
private var maskUnavailable = false

private fun systemIconMask(width: Int, height: Int): Bitmap? = synchronized(maskLock) {
    if (maskUnavailable) return null
    val key = (width.toLong() shl 32) or (height.toLong() and 0xffffffffL)
    maskCache.get(key)?.let { return it }
    val rendered = renderSystemIconMask(width, height)
    if (rendered == null || !rendered.isLauncherMask()) {
        rendered?.recycle()
        maskUnavailable = true
        return null
    }
    maskCache.put(key, rendered)
    rendered
}

/**
 * Маска в координатах значка. До [AdaptiveIconDrawable.setBounds] путь задан в поле 0..100
 * (`config_icon_mask`); если границы уже выставлены, он может быть растянут под них.
 * В обоих случаях вписываем контур в размер bitmap. Копия пути нужна, потому что
 * drawable может вернуть свой внутренний [Path].
 */
private fun renderSystemIconMask(width: Int, height: Int): Bitmap? {
    val icon = AdaptiveIconDrawable(ColorDrawable(Color.WHITE), ColorDrawable(Color.TRANSPARENT))
    val path = Path(icon.iconMask)
    if (path.isEmpty) return null
    val bounds = RectF()
    path.computeBounds(bounds, true)
    if (bounds.width() <= 0f || bounds.height() <= 0f) return null
    path.transform(
        Matrix().apply {
            setRectToRect(bounds, RectF(0f, 0f, width.toFloat(), height.toFloat()), Matrix.ScaleToFit.FILL)
        },
    )
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = Color.WHITE
    canvas.drawPath(path, paint)
    return bitmap
}

/** Угол прозрачный, центр нет — контур реально срезает квадрат, а не оставляет его как есть. */
private fun Bitmap.isLauncherMask(): Boolean {
    val corner = Color.alpha(getPixel(0, 0))
    val center = Color.alpha(getPixel(width / 2, height / 2))
    return corner == 0 && center != 0
}
