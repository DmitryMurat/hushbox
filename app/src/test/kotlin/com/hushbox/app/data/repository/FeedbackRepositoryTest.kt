package com.hushbox.app.data.repository

import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.notification.LANGUAGE_EN
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FeedbackRepositoryTest {

    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var retentionStore: RetentionStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        processingStateStore = ProcessingStateStore(context)
        retentionStore = RetentionStore(context)
    }

    @Test
    fun `collectDeviceStats includes every user-facing setting`() {
        processingStateStore.setEnabled(false)
        processingStateStore.setCriticalAppsProcessingEnabled(true)
        processingStateStore.setAllowlistProcessingEnabled(true)
        processingStateStore.setAutostartEnabled(true)
        processingStateStore.setAppLanguage(LANGUAGE_EN)
        retentionStore.setRetentionDays(90)

        val stats = collectDeviceStats(
            ApplicationProvider.getApplicationContext(),
            processingStateStore,
            retentionStore,
        )

        assertEquals(false, stats["processingEnabled"])
        assertEquals(true, stats["criticalAppsProcessingEnabled"])
        assertEquals(true, stats["allowlistProcessingEnabled"])
        assertEquals(true, stats["autostartEnabled"])
        assertEquals(LANGUAGE_EN, stats["appLanguage"])
        assertEquals(90, stats["retentionDays"])
    }

    @Test
    fun `collectDeviceStats reflects default settings when nothing was changed`() {
        val stats = collectDeviceStats(
            ApplicationProvider.getApplicationContext(),
            processingStateStore,
            retentionStore,
        )

        assertEquals(true, stats["processingEnabled"])
        assertEquals(false, stats["criticalAppsProcessingEnabled"])
        assertEquals(false, stats["allowlistProcessingEnabled"])
        assertEquals(false, stats["autostartEnabled"])
        assertEquals(30, stats["retentionDays"])
    }

    @Test
    fun `collectDeviceStats never includes a user or device identifier`() {
        val stats = collectDeviceStats(
            ApplicationProvider.getApplicationContext(),
            processingStateStore,
            retentionStore,
        )

        val forbiddenKeys = setOf("androidId", "deviceId", "advertisingId", "imei", "userId")
        assertEquals(emptySet<String>(), stats.keys intersect forbiddenKeys)
    }
}
