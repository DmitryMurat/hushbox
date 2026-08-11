package com.hushbox.app.debug

import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.NotificationEntity
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Юнит-тест на [NotificationRawDumper.exportHistory] — сериализацию истории уведомлений в XML.
 * Тестовые сборки собираются как debug (см. BuildConfig.DEBUG в testDebugUnitTest), так что
 * реальный вызов не глушится гейтом `if (!BuildConfig.DEBUG) return`.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationRawDumperTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun dumpFile(): File = File(context.getExternalFilesDir(null), "notification_history_dump.xml")

    private fun entity(
        id: Long,
        key: String,
        packageName: String = "com.example.app",
        title: String? = "Title",
        text: String? = "Text",
        postedAt: Long = 1_000L,
    ) = NotificationEntity(
        id = id,
        notificationKey = key,
        packageName = packageName,
        title = title,
        text = text,
        postedAt = postedAt,
    )

    @Test
    fun `exportHistory writes an n tag per entry with expected attributes and cdata`() {
        val entries = listOf(
            Triple("com.example.app", "messages", entity(id = 1, key = "key-1", postedAt = 111L)),
        )

        NotificationRawDumper.exportHistory(context, entries)

        val content = dumpFile().readText()
        assertTrue(content.contains("pkg=\"com.example.app\""))
        assertTrue(content.contains("channel=\"messages\""))
        assertTrue(content.contains("postedAt=\"111\""))
        assertTrue(content.contains("<title><![CDATA[Title]]></title>"))
        assertTrue(content.contains("<text><![CDATA[Text]]></text>"))
    }

    @Test
    fun `null channelId is serialized as empty channel attribute`() {
        val entries = listOf(
            Triple("com.example.app", null, entity(id = 1, key = "key-1")),
        )

        NotificationRawDumper.exportHistory(context, entries)

        assertTrue(dumpFile().readText().contains("channel=\"\""))
    }

    @Test
    fun `null title and text produce empty tags without cdata`() {
        val entries = listOf(
            Triple("com.example.app", "messages", entity(id = 1, key = "key-1", title = null, text = null)),
        )

        NotificationRawDumper.exportHistory(context, entries)

        val content = dumpFile().readText()
        assertTrue(content.contains("<title />") || content.contains("<title></title>"))
        assertTrue(content.contains("<text />") || content.contains("<text></text>"))
        assertFalse(content.contains("<title><![CDATA"))
        assertFalse(content.contains("<text><![CDATA"))
    }

    @Test
    fun `a second call overwrites the file instead of appending`() {
        val firstEntries = listOf(Triple("com.example.first", "c1", entity(id = 1, key = "key-1")))
        val secondEntries = listOf(Triple("com.example.second", "c2", entity(id = 2, key = "key-2")))

        NotificationRawDumper.exportHistory(context, firstEntries)
        NotificationRawDumper.exportHistory(context, secondEntries)

        val content = dumpFile().readText()
        assertFalse(content.contains("com.example.first"))
        assertTrue(content.contains("com.example.second"))
    }

    @Test
    fun `an empty entries list still creates the file, with empty contents`() {
        NotificationRawDumper.exportHistory(context, emptyList())

        val file = dumpFile()
        assertTrue(file.exists())
        assertEquals("", file.readText())
    }
}
