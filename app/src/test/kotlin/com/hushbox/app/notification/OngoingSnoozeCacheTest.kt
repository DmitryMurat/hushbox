package com.hushbox.app.notification

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OngoingSnoozeCacheTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        context.getSharedPreferences(OngoingSnoozeCache.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun `remembered channel survives a new cache instance`() {
        val cache = OngoingSnoozeCache(context)
        cache.remember("com.google.android.projection.gearhead", "car")

        val reloaded = OngoingSnoozeCache(context)

        assertTrue(reloaded.contains("com.google.android.projection.gearhead", "car"))
        assertFalse(reloaded.contains("com.google.android.projection.gearhead", "other"))
    }

    @Test
    fun `forget and clear drop channels`() {
        val cache = OngoingSnoozeCache(context)
        cache.remember("com.example.vpn", "status")
        cache.remember("com.example.other", "status")

        cache.forget("com.example.vpn", "status")
        assertFalse(cache.contains("com.example.vpn", "status"))
        assertTrue(cache.contains("com.example.other", "status"))

        cache.clear()
        assertFalse(OngoingSnoozeCache(context).contains("com.example.other", "status"))
    }

    @Test
    fun `null channel matches the empty channel id`() {
        val cache = OngoingSnoozeCache(context)
        cache.remember("com.example.app", null)

        assertTrue(cache.contains("com.example.app", ""))
        assertEquals(
            OngoingSnoozeCache.channelKey("com.example.app", null),
            OngoingSnoozeCache.channelKey("com.example.app", ""),
        )
    }

    @Test
    fun `processing flag defaults to enabled and round-trips`() {
        val cache = OngoingSnoozeCache(context)
        assertTrue(cache.isProcessingEnabled())

        cache.setProcessingEnabled(false)
        assertFalse(OngoingSnoozeCache(context).isProcessingEnabled())

        cache.setProcessingEnabled(true)
        assertTrue(cache.isProcessingEnabled())
    }
}
