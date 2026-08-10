package com.hushbox.app.notification

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RetentionStoreTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        context.getSharedPreferences("hushbox_retention", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `fresh instance defaults to DEFAULT_RETENTION_DAYS and never-pruned`() {
        val store = RetentionStore(context)

        assertEquals(DEFAULT_RETENTION_DAYS, store.retentionDays.value)
        assertEquals(0L, store.lastPruneAt)
    }

    @Test
    fun `setRetentionDays updates the in-memory flow immediately`() {
        val store = RetentionStore(context)

        store.setRetentionDays(7)

        assertEquals(7, store.retentionDays.value)
    }

    @Test
    fun `the saved retention days survive recreating the store, simulating a process restart`() {
        val store = RetentionStore(context)
        store.setRetentionDays(90)

        val recreated = RetentionStore(context)

        assertEquals(90, recreated.retentionDays.value)
    }

    @Test
    fun `the saved lastPruneAt survives recreating the store, simulating a process restart`() {
        val store = RetentionStore(context)
        store.lastPruneAt = 123_456_789L

        val recreated = RetentionStore(context)

        assertEquals(123_456_789L, recreated.lastPruneAt)
    }
}
