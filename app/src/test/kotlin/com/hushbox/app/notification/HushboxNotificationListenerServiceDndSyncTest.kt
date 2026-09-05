package com.hushbox.app.notification

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.quietModeStateStore
import android.content.Context
import android.service.notification.NotificationListenerService
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Покрывает [applySystemDndSync] — тело [HushboxNotificationListenerService.onInterruptionFilterChanged],
 * вынесенное в отдельную функцию (сам сервис создаётся системой, а не Hilt-графом, недоступным под
 * Robolectric — тот же прецедент, что и у [HushboxNotificationListenerServiceLogicTest]). Само
 * распознавание "включён ли системный DND" по значению фильтра покрыто отдельно в
 * [HushboxNotificationListenerServiceLogicTest] ([isSystemDndOn]).
 */
@RunWith(RobolectricTestRunner::class)
class HushboxNotificationListenerServiceDndSyncTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var quietModeStateStore: QuietModeStateStore

    @Before
    fun setUp() {
        context.resetHushboxSettingsStorage()
        quietModeStateStore = context.quietModeStateStore()
    }

    @Test
    fun `system DND turning on mirrors into manual quiet mode when sync is enabled`() {
        quietModeStateStore.setSyncSystemDnd(true)

        applySystemDndSync(quietModeStateStore, NotificationListenerService.INTERRUPTION_FILTER_PRIORITY)

        assertTrue(quietModeStateStore.manualEnabled.value)
    }

    @Test
    fun `system DND turning off mirrors into disabling manual quiet mode when sync is enabled`() {
        quietModeStateStore.setSyncSystemDnd(true)
        quietModeStateStore.enableManual()

        applySystemDndSync(quietModeStateStore, NotificationListenerService.INTERRUPTION_FILTER_ALL)

        assertFalse(quietModeStateStore.manualEnabled.value)
    }

    @Test
    fun `system DND changes are ignored in both directions when sync is disabled`() {
        applySystemDndSync(quietModeStateStore, NotificationListenerService.INTERRUPTION_FILTER_PRIORITY)
        assertFalse(quietModeStateStore.manualEnabled.value)

        quietModeStateStore.enableManual()
        applySystemDndSync(quietModeStateStore, NotificationListenerService.INTERRUPTION_FILTER_ALL)
        assertTrue(quietModeStateStore.manualEnabled.value)
    }
}
