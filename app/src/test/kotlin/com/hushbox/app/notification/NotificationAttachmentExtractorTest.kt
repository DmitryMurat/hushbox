package com.hushbox.app.notification

import android.app.Notification
import android.app.Person
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Извлечение изображения-вложения из extras уведомления (см. обсуждение с пользователем: доступны
 * только изображения, которые Telegram/WhatsApp и т.п. сами кладут в `BigPictureStyle`/
 * `MessagingStyle` для превью в развёрнутом виде — не оригинал файла, не видео/документы/голосовые).
 */
@RunWith(RobolectricTestRunner::class)
class NotificationAttachmentExtractorTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun `extracts and saves a BigPictureStyle EXTRA_PICTURE bitmap`() = runTest {
        val notification = Notification.Builder(context, "channel")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Photo")
            .setStyle(Notification.BigPictureStyle().bigPicture(solidBitmap(4, 4)))
            .build()

        val path = NotificationAttachmentExtractor.extract(context, notification, notificationKey = "key-1")

        assertNotNull(path)
        assertTrue("saved file should exist on disk", File(path!!).exists())
        assertNotNull("saved file should decode back to a bitmap", BitmapFactory.decodeFile(path))
    }

    @Test
    fun `returns null for a plain notification without any picture extras`() = runTest {
        val notification = Notification.Builder(context, "channel")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Hello")
            .setContentText("World")
            .build()

        val path = NotificationAttachmentExtractor.extract(context, notification, notificationKey = "key-1")

        assertNull(path)
    }

    @Test
    fun `extracts the image from a MessagingStyle message's image attachment`() = runTest {
        val imageUri = Uri.parse("content://com.example.chat/image/1")
        shadowOf(context.contentResolver).registerInputStream(imageUri, ByteArrayInputStream(pngBytes(4, 4)))
        val person = Person.Builder().setName("Alice").build()
        val message = Notification.MessagingStyle.Message("photo", System.currentTimeMillis(), person)
            .setData("image/png", imageUri)
        val notification = Notification.Builder(context, "channel")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setStyle(Notification.MessagingStyle(person).addMessage(message))
            .build()

        val path = NotificationAttachmentExtractor.extract(context, notification, notificationKey = "key-1")

        assertNotNull(path)
        assertNotNull(BitmapFactory.decodeFile(path))
    }

    @Test
    fun `ignores a MessagingStyle message whose attachment is not an image`() = runTest {
        val person = Person.Builder().setName("Alice").build()
        val message = Notification.MessagingStyle.Message("video", System.currentTimeMillis(), person)
            .setData("video/mp4", Uri.parse("content://com.example.chat/video/1"))
        val notification = Notification.Builder(context, "channel")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setStyle(Notification.MessagingStyle(person).addMessage(message))
            .build()

        val path = NotificationAttachmentExtractor.extract(context, notification, notificationKey = "key-1")

        assertNull(path)
    }

    @Test
    fun `re-extracting for the same notification key overwrites the same file instead of piling up`() = runTest {
        val notification = { bitmap: Bitmap ->
            Notification.Builder(context, "channel")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setStyle(Notification.BigPictureStyle().bigPicture(bitmap))
                .build()
        }

        val firstPath = NotificationAttachmentExtractor.extract(context, notification(solidBitmap(4, 4)), notificationKey = "key-1")
        val secondPath = NotificationAttachmentExtractor.extract(context, notification(solidBitmap(6, 6)), notificationKey = "key-1")

        assertEquals(firstPath, secondPath)
        assertEquals(1, NotificationAttachmentStore.dir(context).listFiles()?.size)
    }

    private fun solidBitmap(width: Int, height: Int): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    private fun pngBytes(width: Int, height: Int): ByteArray =
        ByteArrayOutputStream().also { solidBitmap(width, height).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}
