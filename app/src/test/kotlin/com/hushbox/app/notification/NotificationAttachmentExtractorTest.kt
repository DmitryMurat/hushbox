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

    @Test
    fun `sampleSizeFor stays 1 when the image already fits the cap`() {
        assertEquals(1, sampleSizeFor(width = 512, height = 256, maxDimensionPx = 1024))
        assertEquals(1, sampleSizeFor(width = 1024, height = 1024, maxDimensionPx = 1024))
    }

    @Test
    fun `sampleSizeFor doubles until the longest side would fit the cap`() {
        assertEquals(2, sampleSizeFor(width = 2048, height = 1024, maxDimensionPx = 1024))
        assertEquals(2, sampleSizeFor(width = 2000, height = 100, maxDimensionPx = 1024))
        assertEquals(4, sampleSizeFor(width = 4096, height = 100, maxDimensionPx = 1024))
    }

    @Test
    fun `readCapped returns the bytes when they fit the limit`() {
        val data = ByteArray(16) { it.toByte() }
        val result = readCapped(ByteArrayInputStream(data), maxBytes = 16)
        assertTrue(result.contentEquals(data))
    }

    @Test
    fun `readCapped returns null when the stream exceeds the byte cap`() {
        val data = ByteArray(32) { 1 }
        assertNull(readCapped(ByteArrayInputStream(data), maxBytes = 16))
    }

    @Test
    fun `decodeBoundedBitmap returns null for an oversized stream without decoding it`() {
        val oversized = ByteArray(MAX_ATTACHMENT_BYTES + 1) { 0xFF.toByte() }
        assertNull(decodeBoundedBitmap(ByteArrayInputStream(oversized)))
    }

    @Test
    fun `decodeBoundedBitmap subsamples a large PNG so the longest side fits the cap`() {
        // Узкий 2048×N, а не полный 2048×1536: Robolectric пишет PNG почти без сжатия, и
        // 2048×1536×4 байта сразу упирается в MAX_ATTACHMENT_BYTES ещё до декада.
        val png = pngBytes(2048, 32)
        val bitmap = decodeBoundedBitmap(ByteArrayInputStream(png), maxDimensionPx = 1024)
        assertNotNull(bitmap)
        assertTrue(
            "decoded longest side should be <= 1024, was ${bitmap!!.width}x${bitmap.height}",
            maxOf(bitmap.width, bitmap.height) <= 1024,
        )
    }

    @Test
    fun `bitmapFromDrawableBounded caps a drawable whose intrinsic size exceeds the limit`() {
        val drawable = android.graphics.drawable.ColorDrawable(android.graphics.Color.RED).apply {
            setBounds(0, 0, 4000, 2000)
        }
        // ColorDrawable reports -1 intrinsic size — the bounded helper must still allocate
        // at most maxDimensionPx, not a 4000px canvas.
        val bitmap = bitmapFromDrawableBounded(drawable, maxDimensionPx = 128)
        assertEquals(128, bitmap.width)
        assertEquals(128, bitmap.height)
    }

    @Test
    fun `bitmapFromDrawableBounded scales a BitmapDrawable with a real intrinsic size`() {
        val drawable = android.graphics.drawable.BitmapDrawable(context.resources, solidBitmap(400, 200))
        val bitmap = bitmapFromDrawableBounded(drawable, maxDimensionPx = 100)
        assertEquals(100, bitmap.width)
        assertEquals(50, bitmap.height)
    }

    @Test
    fun `extract still saves a MessagingStyle image after bounded decode`() = runTest {
        val imageUri = Uri.parse("content://com.example.chat/image/bounded")
        shadowOf(context.contentResolver).registerInputStream(imageUri, ByteArrayInputStream(pngBytes(32, 24)))
        val person = Person.Builder().setName("Alice").build()
        val message = Notification.MessagingStyle.Message("photo", System.currentTimeMillis(), person)
            .setData("image/png", imageUri)
        val notification = Notification.Builder(context, "channel")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setStyle(Notification.MessagingStyle(person).addMessage(message))
            .build()

        val path = NotificationAttachmentExtractor.extract(context, notification, notificationKey = "key-bounded")

        assertNotNull(path)
        val decoded = BitmapFactory.decodeFile(path)
        assertNotNull(decoded)
        assertTrue(maxOf(decoded!!.width, decoded.height) <= MAX_ATTACHMENT_DIMENSION_PX)
    }

    private fun solidBitmap(width: Int, height: Int): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

    private fun pngBytes(width: Int, height: Int): ByteArray =
        ByteArrayOutputStream().also { solidBitmap(width, height).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}
