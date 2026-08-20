package com.hushbox.app.notification

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/** Максимальная сторона сохранённого превью — Telegram/WhatsApp и так кладут в extras уже
 *  уменьшенное превью, ограничение только на случай, если пришло что-то крупнее. */
private const val MAX_DIMENSION_PX = 1024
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
            val bitmap = runCatching { extractBitmap(context, notification.extras) }.getOrNull() ?: return@withContext null
            runCatching { save(context, bitmap, notificationKey) }.getOrNull()
        }

    private fun extractBitmap(context: Context, extras: Bundle): Bitmap? {
        getParcelableCompat(extras, Notification.EXTRA_PICTURE, Bitmap::class.java)?.let { return it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getParcelableCompat(extras, Notification.EXTRA_PICTURE_ICON, Icon::class.java)
                ?.let { loadFromIcon(context, it) }
                ?.let { return it }
        }
        // MessagingStyle: берём последнее (самое свежее) сообщение с картинкой — если в
        // уведомлении несколько сообщений подряд, но с изображением только одно из них.
        @Suppress("DEPRECATION")
        val messages = Notification.MessagingStyle.Message.getMessagesFromBundleArray(
            extras.getParcelableArray(Notification.EXTRA_MESSAGES),
        )
        val imageUri = messages?.asReversed()?.firstNotNullOfOrNull { message ->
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
        runCatching { icon.loadDrawable(context) }.getOrNull()?.let { drawable ->
            val width = drawable.intrinsicWidth.coerceAtLeast(1)
            val height = drawable.intrinsicHeight.coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
            bitmap
        }

    private fun loadFromUri(context: Context, uri: Uri): Bitmap? =
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }

    private fun save(context: Context, bitmap: Bitmap, notificationKey: String): String {
        val scaled = downscale(bitmap)
        val file = File(NotificationAttachmentStore.dir(context), fileNameFor(notificationKey))
        FileOutputStream(file).use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out) }
        return file.absolutePath
    }

    private fun downscale(bitmap: Bitmap): Bitmap {
        val longestSide = maxOf(bitmap.width, bitmap.height)
        if (longestSide <= MAX_DIMENSION_PX) return bitmap
        val scale = MAX_DIMENSION_PX.toFloat() / longestSide
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    /** Стабильное имя файла на основе ключа уведомления — при повторной постановке того же
     *  уведомления (см. [com.hushbox.app.data.local.NotificationDao.upsert]) файл перезаписывается
     *  на месте, а не плодится заново. */
    private fun fileNameFor(notificationKey: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(notificationKey.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) } + ".jpg"
    }
}
