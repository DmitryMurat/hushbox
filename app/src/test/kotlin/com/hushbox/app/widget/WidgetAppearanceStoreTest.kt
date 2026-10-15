package com.hushbox.app.widget

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.flushHushboxSettingsDataStore
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.testApplicationScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WidgetAppearanceStoreTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val updater = CountingWidgetUpdater()
    private lateinit var store: WidgetAppearanceStore

    @Before
    fun setUp() {
        context.resetHushboxSettingsStorage()
        updater.updates = 0
        store = WidgetAppearanceStore(context, testApplicationScope(), updater)
    }

    @Test
    fun `setFontFamily ignores an unknown family and does not redraw`() {
        store.setFontFamily("not-a-font")

        assertEquals(WidgetFont.SANS.family, store.appearance.value.fontFamily)
        assertEquals(0, updater.updates)
    }

    @Test
    fun `setTransparencyPercent persists and asks widgets to redraw`() = runBlocking {
        store.setTransparencyPercent(40)
        context.flushHushboxSettingsDataStore()
        awaitRedraw()

        assertEquals(40, store.appearance.value.transparencyPercent)
        assertEquals(1, updater.updates)
        val reloaded = WidgetAppearanceStore(context, testApplicationScope(), CountingWidgetUpdater())
        assertEquals(40, reloaded.appearance.value.transparencyPercent)
    }

    @Test
    fun `setFontColor and setBackgroundColor update the shared appearance`() = runBlocking {
        store.setFontColor(Color.Black.toArgb())
        store.setBackgroundColor(NOISY_COLOR.toArgb())
        context.flushHushboxSettingsDataStore()
        awaitRedraw()

        assertEquals(Color.Black.toArgb(), store.appearance.value.fontColorArgb)
        assertEquals(NOISY_COLOR.toArgb(), store.appearance.value.backgroundColorArgb)
        assertEquals(2, updater.updates)
    }

    private suspend fun awaitRedraw() {
        repeat(40) {
            if (updater.updates > 0) return
            delay(50)
        }
    }
}

private class CountingWidgetUpdater : WidgetUpdater {
    var updates: Int = 0
    override suspend fun updateAll() {
        updates++
    }
}
