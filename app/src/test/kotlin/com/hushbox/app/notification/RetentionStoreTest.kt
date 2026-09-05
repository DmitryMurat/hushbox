package com.hushbox.app.notification

import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.flushHushboxRetentionDataStore
import com.hushbox.app.data.local.resetHushboxRetentionStorage
import com.hushbox.app.data.local.retentionStore
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RetentionStoreTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun setUp() {
        context.resetHushboxRetentionStorage()
    }

    @Test
    fun `fresh instance defaults to DEFAULT_RETENTION_DAYS and never-pruned`() {
        val store = context.retentionStore()

        assertEquals(DEFAULT_RETENTION_DAYS, store.retentionDays.value)
        assertEquals(0L, store.lastPruneAt)
    }

    @Test
    fun `setRetentionDays updates the in-memory flow immediately`() {
        val store = context.retentionStore()

        store.setRetentionDays(7)

        assertEquals(7, store.retentionDays.value)
    }

    @Test
    fun `the saved retention days survive recreating the store, simulating a process restart`() {
        val store = context.retentionStore()
        store.setRetentionDays(90)
        context.flushHushboxRetentionDataStore()

        val recreated = context.retentionStore()

        assertEquals(90, recreated.retentionDays.value)
    }

    @Test
    fun `the saved lastPruneAt survives recreating the store, simulating a process restart`() {
        val store = context.retentionStore()
        store.lastPruneAt = 123_456_789L
        context.flushHushboxRetentionDataStore()

        val recreated = context.retentionStore()

        assertEquals(123_456_789L, recreated.lastPruneAt)
    }
}
