package com.hushbox.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GlanceReplayIntentTest {

    @Test
    fun `replay keeps widget ids and targets the same receiver explicitly`() {
        val original = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(3, 8))
        }

        val replay = glanceReplayIntent(original, "com.hushbox.app", HushboxSummaryWidgetReceiver::class.java)

        assertEquals(AppWidgetManager.ACTION_APPWIDGET_UPDATE, replay.action)
        assertArrayEquals(intArrayOf(3, 8), replay.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS))
        assertEquals(ComponentName("com.hushbox.app", HushboxSummaryWidgetReceiver::class.java.name), replay.component)
        assertEquals("com.hushbox.app", replay.`package`)
    }
}
