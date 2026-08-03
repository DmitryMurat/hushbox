package com.hushbox.app.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class NotificationChannelResolverTest {

    @Test
    fun `resolves the channel for a known ranking key`() {
        val channel = NotificationChannel("channel-id", "Channel", NotificationManager.IMPORTANCE_HIGH)
        val rankingMap = rankingMapOf(key = "key-1", channel = channel)

        assertEquals(channel, resolveChannel(rankingMap, "key-1"))
    }

    @Test
    fun `returns null when the key is not present in the ranking map`() {
        val rankingMap = rankingMapOf(
            key = "key-1",
            channel = NotificationChannel("channel-id", "Channel", NotificationManager.IMPORTANCE_HIGH),
        )

        assertNull(resolveChannel(rankingMap, "unknown-key"))
    }

    /**
     * `RankingMap`/`Ranking` have no builder usable from the compile-time SDK stub: the
     * `RankingMap(Ranking[])` constructor and `Ranking.populate(...)` are hidden from
     * `android.jar` even though the real (Robolectric) runtime class has them, so both are
     * reached via reflection instead of a direct call.
     */
    private fun rankingMapOf(key: String, channel: NotificationChannel): RankingMap {
        val ranking = Ranking()
        val keyField = Ranking::class.java.getDeclaredField("mKey").apply { isAccessible = true }
        keyField.set(ranking, key)
        shadowOf(ranking).setChannel(channel)

        val rankingArrayClass = java.lang.reflect.Array.newInstance(Ranking::class.java, 0).javaClass
        val constructor = RankingMap::class.java.getDeclaredConstructor(rankingArrayClass).apply { isAccessible = true }
        val rankings = java.lang.reflect.Array.newInstance(Ranking::class.java, 1)
        java.lang.reflect.Array.set(rankings, 0, ranking)
        return constructor.newInstance(rankings) as RankingMap
    }
}
