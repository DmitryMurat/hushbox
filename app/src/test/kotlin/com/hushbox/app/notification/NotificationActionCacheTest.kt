package com.hushbox.app.notification

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NotificationActionCacheTest {

    private fun somePendingIntent(): PendingIntent {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        return PendingIntent.getBroadcast(context, 0, Intent("some.action"), PendingIntent.FLAG_IMMUTABLE)
    }

    private fun action(title: String, withRemoteInput: Boolean = false): Notification.Action {
        val builder = Notification.Action.Builder(0, title, somePendingIntent())
        if (withRemoteInput) {
            builder.addRemoteInput(RemoteInput.Builder("key").build())
        }
        return builder.build()
    }

    @Test
    fun `an unknown key has no cached content intent or actions`() {
        val cache = NotificationActionCache()

        assertNull(cache.contentIntent("unknown-key"))
        assertTrue(cache.actions("unknown-key").isEmpty())
    }

    @Test
    fun `a cached entry is retrievable by its key`() {
        val cache = NotificationActionCache()
        val intent = somePendingIntent()

        cache.put("key-1", intent, actions = emptyList(), postedAt = 1_000L)

        assertSame(intent, cache.contentIntent("key-1"))
    }

    @Test
    fun `a cached entry is not removed by onNotificationRemoved-style cleanup`() {
        // Кэш не привязан к жизни исходного уведомления в шторке — put() один раз при постановке,
        // дальше запись живёт независимо от того, смахнул пользователь оригинал или нет: только
        // purgeOlderThan() вправе её убрать, здесь она не вызывается вовсе.
        val cache = NotificationActionCache()
        val intent = somePendingIntent()
        cache.put("key-1", intent, actions = emptyList(), postedAt = 1_000L)

        assertSame(intent, cache.contentIntent("key-1"))
    }

    @Test
    fun `entries older than the cutoff are purged, newer ones survive`() {
        val cache = NotificationActionCache()
        val oldIntent = somePendingIntent()
        val freshIntent = somePendingIntent()
        cache.put("old", oldIntent, actions = emptyList(), postedAt = 1_000L)
        cache.put("fresh", freshIntent, actions = emptyList(), postedAt = 5_000L)

        cache.purgeOlderThan(cutoffMillis = 3_000L)

        assertNull(cache.contentIntent("old"))
        assertSame(freshIntent, cache.contentIntent("fresh"))
    }

    @Test
    fun `a newer put for the same key replaces the older cached entry`() {
        val cache = NotificationActionCache()
        val staleIntent = somePendingIntent()
        val updatedIntent = somePendingIntent()
        cache.put("key-1", staleIntent, actions = emptyList(), postedAt = 1_000L)
        cache.put("key-1", updatedIntent, actions = emptyList(), postedAt = 10_000L)

        // Свежая запись не должна вычищаться порогом, под который подпадала бы старая.
        cache.purgeOlderThan(cutoffMillis = 5_000L)

        assertSame(updatedIntent, cache.contentIntent("key-1"))
    }

    @Test
    fun `plain actions without RemoteInput are cached as-is`() {
        val cache = NotificationActionCache()
        val archive = action("Archive")
        val markRead = action("Mark as read")

        cache.put("key-1", contentIntent = null, actions = listOf(archive, markRead), postedAt = 1_000L)

        assertEquals(listOf(archive, markRead), cache.actions("key-1"))
    }

    @Test
    fun `reply actions with RemoteInput are dropped, not just left unused`() {
        // P2 (Reply с текстовым вводом) сознательно не реализуется — actions с RemoteInput не
        // должны даже доезжать до UI, чтобы не появилась кнопка, которая тихо ничего не делает.
        val cache = NotificationActionCache()
        val archive = action("Archive")
        val reply = action("Reply", withRemoteInput = true)

        cache.put("key-1", contentIntent = null, actions = listOf(archive, reply), postedAt = 1_000L)

        assertEquals(listOf(archive), cache.actions("key-1"))
    }
}
