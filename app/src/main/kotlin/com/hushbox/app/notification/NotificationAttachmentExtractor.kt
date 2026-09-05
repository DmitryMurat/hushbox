package com.hushbox.app.notification

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream

/** Максимальная сторона сохранённого превью — Telegram/WhatsApp и так кладут в extras уже
 *  уменьшенное превью, ограничение только на случай, если пришло что-то крупнее. */
internal const val MAX_ATTACHMENT_DIMENSION_PX = 1024

/** Потолок на сырой поток из чужого ContentProvider — иначе `decodeStream` без bounds
 *  раздувает кучу на горячем пути listener'а. */
internal const val MAX_ATTACHMENT_BYTES = 4 * 1024 * 1024

private const val JPEG_QUALITY = 85

/**
 * Извлекает изображение-вложение (фото/стикер), которое Telegram/WhatsApp и т.п. сами кладут в
 * extras уведомления для показа превью в развёрнутом виде (`BigPictureStyle`/`MessagingStyle`) —
 * это не оригинал файла, а то, что приложение уже решило показать в шторке (уменьшенная копия).
 * Видео, документы и голосовые сообщения в extras не попадают — только статичные изображения.
 */
object NotificationAttachmentExtractor {

    suspend fun extract(context: Context, notification: Notification, notificationKey: String): String? =
        withContext(Dispatchers.IO) {
            val bitmap = runCatching { extractBitmap(context, notification) }.getOrNull() ?: return@withContext null
            runCatching { save(context, bitmap, notificationKey) }.getOrNull()
        }

    private fun extractBitmap(context: Context, notification: Notification): Bitmap? {
        val extras = notification.extras
        getParcelableCompat(extras, Notification.EXTRA_PICTURE, Bitmap::class.java)?.let { return it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getParcelableCompat(extras, Notification.EXTRA_PICTURE_ICON, Icon::class.java)
                ?.let { loadFromIcon(context, it) }
                ?.let { return it }
        }
        // MessagingStyle: берём последнее (самое свежее) сообщение с картинкой — если в
        // уведомлении несколько сообщений подряд, но с изображением только одно из них.
        // NotificationCompat, а не Message.getMessagesFromBundleArray (API 30): minSdk 26.
        val messages = NotificationCompat.MessagingStyle
            .extractMessagingStyleFromNotification(notification)
            ?.messages
            .orEmpty()
        val imageUri = messages.asReversed().firstNotNullOfOrNull { message ->
            message.dataUri?.takeIf { message.dataMimeType?.startsWith("image/") == true }
        }
        return imageUri?.let { loadFromUri(context, it) }
    }

    private fun <T> getParcelableCompat(extras: Bundle, key: String, clazz: Class<T>): T? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(key, clazz)
        } else {
            @Suppress("DEPRECATION")
            extras.getParcelable(key) as? T
        }

    private fun loadFromIcon(context: Context, icon: Icon): Bitmap? =
        runCatching { icon.loadDrawable(context) }.getOrNull()?.let { bitmapFromDrawableBounded(it) }

    private fun loadFromUri(context: Context, uri: Uri): Bitmap? =
        context.contentResolver.openInputStream(uri)?.use { decodeBoundedBitmap(it) }

    private fun save(context: Context, bitmap: Bitmap, notificationKey: String): String {
        val scaled = downscale(bitmap)
        val file = File(NotificationAttachmentStore.dir(context), NotificationAttachmentStore.fileNameFor(notificationKey))
        FileOutputStream(file).use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out) }
        return file.absolutePath
    }

    private fun downscale(bitmap: Bitmap): Bitmap {
        val longestSide = maxOf(bitmap.width, bitmap.height)
        if (longestSide <= MAX_ATTACHMENT_DIMENSION_PX) return bitmap
        val scale = MAX_ATTACHMENT_DIMENSION_PX.toFloat() / longestSide
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }
}

/**
 * Читает поток не больше [maxBytes]; если провайдер отдаёт больше — `null`, без полного
 * декада. Затем bounds + `inSampleSize`, чтобы итоговый bitmap не превышал [maxDimensionPx].
 */
internal fun decodeBoundedBitmap(
    input: InputStream,
    maxDimensionPx: Int = MAX_ATTACHMENT_DIMENSION_PX,
    maxBytes: Int = MAX_ATTACHMENT_BYTES,
): Bitmap? {
    val bytes = readCapped(input, maxBytes) ?: return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val decode = BitmapFactory.Options().apply {
        inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxDimensionPx)
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decode)
}

/** Степень двойки, достаточная чтобы длинная сторона стала ≤ [maxDimensionPx]. */
internal fun sampleSizeFor(width: Int, height: Int, maxDimensionPx: Int): Int {
    val longest = maxOf(width, height)
    var sample = 1
    while (longest / sample > maxDimensionPx) sample *= 2
    return sample
}

internal fun bitmapFromDrawableBounded(
    drawable: Drawable,
    maxDimensionPx: Int = MAX_ATTACHMENT_DIMENSION_PX,
): Bitmap {
    val srcW = drawable.intrinsicWidth
    val srcH = drawable.intrinsicHeight
    val (width, height) = if (srcW <= 0 || srcH <= 0) {
        maxDimensionPx to maxDimensionPx
    } else {
        val longest = maxOf(srcW, srcH)
        if (longest <= maxDimensionPx) {
            srcW to srcH
        } else {
            val scale = maxDimensionPx.toFloat() / longest
            (srcW * scale).toInt().coerceAtLeast(1) to (srcH * scale).toInt().coerceAtLeast(1)
        }
    }
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap
}

/** `null`, если поток длиннее [maxBytes] — не держим гигантский буфер «на всякий случай». */
internal fun readCapped(input: InputStream, maxBytes: Int): ByteArray? {
    val buffer = ByteArrayOutputStream()
    val chunk = ByteArray(8 * 1024)
    var total = 0
    while (true) {
        val n = input.read(chunk)
        if (n < 0) break
        total += n
        if (total > maxBytes) return null
        buffer.write(chunk, 0, n)
    }
    return buffer.toByteArray()
}
