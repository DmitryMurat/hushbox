package com.hushbox.app.notification

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProcessingStateStoreTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        context.getSharedPreferences("hushbox_settings", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `enabled defaults to true before anything was ever saved`() {
        val store = ProcessingStateStore(context)

        assertEquals(true, store.enabled.value)
    }

    @Test
    fun `setEnabled updates the in-memory flow`() {
        val store = ProcessingStateStore(context)

        store.setEnabled(false)

        assertEquals(false, store.enabled.value)
    }

    @Test
    fun `the saved value survives recreating the store, simulating a process restart`() {
        val store = ProcessingStateStore(context)
        store.setEnabled(false)

        val recreated = ProcessingStateStore(context)

        assertEquals(false, recreated.enabled.value)
    }
}
