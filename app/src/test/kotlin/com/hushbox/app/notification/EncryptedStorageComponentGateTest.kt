package com.hushbox.app.notification

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.widget.loadWidgetSummary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlinx.coroutines.test.runTest

/**
 * Регрессия: при недоступном `libsqlcipher.so` Hilt-резолв AppDatabase бросает
 * [com.hushbox.app.data.local.DatabaseUnavailableException] и убивает процесс.
 * UI уже на экране восстановления; listener / receiver'ы / виджеты должны no-op
 * до обращения к EntryPoint (под Robolectric Hilt-графа нет — любой resolve упал бы).
 * MainActivity гейтит иначе: DB-зависимости — `dagger.Lazy` (см. MainActivitySqlCipherInjectGateTest),
 * а lifecycle после DatabaseUnavailableScreen не резолвит граф.
 */
@RunWith(RobolectricTestRunner::class)
class EncryptedStorageComponentGateTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun setUp() {
        SqlCipherNative.resetForTesting()
        SqlCipherNative.markUnavailableForTesting()
    }

    @After
    fun tearDown() {
        SqlCipherNative.resetForTesting()
    }

    @Test
    fun `listener onCreate does not throw when SQLCipher is unavailable`() {
        val controller = Robolectric.buildService(HushboxNotificationListenerService::class.java)
        controller.create()
        controller.get().onInterruptionFilterChanged(
            android.service.notification.NotificationListenerService.INTERRUPTION_FILTER_ALL,
        )
        controller.destroy()
    }

    @Test
    fun `date change receiver is a no-op when SQLCipher is unavailable`() {
        DateChangeReceiver().onReceive(context, Intent(Intent.ACTION_DATE_CHANGED))
    }

    @Test
    fun `snooze receiver is a no-op when SQLCipher is unavailable`() {
        val intent = Intent().putExtra(EXTRA_SNOOZE_NOTIFICATION_ID, 1L)
        SnoozeAlarmReceiver().onReceive(context, intent)
    }

    @Test
    fun `quiet mode schedule end receiver is a no-op when SQLCipher is unavailable`() {
        QuietModeScheduleEndReceiver().onReceive(context, Intent())
    }

    @Test
    fun `quiet mode toggle receiver is a no-op when SQLCipher is unavailable`() {
        QuietModeToggleReceiver().onReceive(context, Intent())
    }

    @Test
    fun `notification disable receiver is a no-op when SQLCipher is unavailable`() {
        NotificationDisableReceiver().onReceive(context, Intent())
    }

    @Test
    fun `widget summary is empty when SQLCipher is unavailable`() = runTest {
        assertEquals(WidgetSummary.UNAVAILABLE, loadWidgetSummary(context))
        assertFalse(SqlCipherNative.isAvailable)
    }
}
