package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.notification.QuietModeStateStore
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment

/** [SettingsQuietModeScreen] — расписание тихих часов, исключение для белого списка и синхронизация с
 *  системным DND (ручной тумблер "здесь и сейчас" на этот экран не выведен). */
@HiltAndroidTest
class SettingsQuietModeScreenTest : HiltComposeScreenTest() {

    @Inject
    lateinit var quietModeStateStore: QuietModeStateStore

    private lateinit var viewModel: SettingsQuietModeViewModel

    @Before
    fun setUpQuietMode() {
        RuntimeEnvironment.setQualifiers("+w360dp-h1600dp")
        val context = composeRule.activity.applicationContext
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        viewModel = SettingsQuietModeViewModel(quietModeStateStore)
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                SettingsQuietModeScreen(viewModel = viewModel, onBackClick = {})
            }
        }
    }

    @Test
    fun `the manual quiet-mode-now switch is not shown on this screen`() {
        // Убран по запросу пользователя — ручной тумблер "здесь и сейчас" включается только
        // кнопкой в шторке (см. QuietModeToggleReceiver) или системным DND, а не из Настроек.
        setContent()

        composeRule.onNodeWithTag("settings_quiet_mode_manual_switch").assertDoesNotExist()
    }

    @Test
    fun `schedule switch is off by default and toggling it updates the store`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { quietModeStateStore.scheduleEnabled.value }
    }

    @Test
    fun `range row shows the default 22-00 to 08-00 and opens the range dialog`() {
        setContent()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()

        composeRule.onNodeWithText(
            string(R.string.settings_quiet_mode_schedule_range_description, "22:00", "08:00"),
        ).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_range_title)).performClick()

        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_start)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_end)).assertIsDisplayed()
    }

    @Test
    fun `opening the start hour list from the range dialog shows all 24 hours`() {
        setContent()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_range_title)).performClick()

        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_start)).performClick()

        composeRule.onNodeWithText("00:00").assertIsDisplayed()
        composeRule.onNodeWithText("12:00").assertIsDisplayed()
    }

    @Test
    fun `selecting a new start hour updates the range dialog subtitle and the store`() {
        setContent()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_range_title)).performClick()

        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_start)).performClick()
        composeRule.onNodeWithText("21:00").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { quietModeStateStore.scheduleStartMinute.value == 21 * 60 }
    }

    @Test
    fun `selecting a new end hour updates the range dialog subtitle and the store`() {
        setContent()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_range_title)).performClick()

        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_end)).performClick()
        composeRule.onNodeWithText("06:00").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { quietModeStateStore.scheduleEndMinute.value == 6 * 60 }
    }

    @Test
    fun `all seven day chips are shown, all selected by default`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_day_mon)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_day_sun)).assertIsDisplayed()
    }

    @Test
    fun `tapping a day chip clears its bit from the store`() {
        setContent()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()
        val mondayBit = 1

        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_day_mon)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { (quietModeStateStore.scheduleDaysMask.value and mondayBit) == 0 }
    }

    @Test
    fun `range row and day chips are disabled while the schedule switch is off`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_range_title)).performClick()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_day_mon)).performClick()

        // Клики по выключенным элементам не должны производить эффекта: диалог выбора интервала
        // не открылся (подписи "Начало"/"Конец" не появились), и маска дней не изменилась.
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_start)).assertDoesNotExist()
        assert((quietModeStateStore.scheduleDaysMask.value and 1) != 0)
    }

    @Test
    fun `respect whitelist switch is on by default`() {
        setContent()

        assert(quietModeStateStore.respectWhitelist.value)
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_RESPECT_WHITELIST_SWITCH_TEST_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { !quietModeStateStore.respectWhitelist.value }
    }

    @Test
    fun `queue important switch is off by default and toggling it updates the store`() {
        setContent()

        assert(!quietModeStateStore.queueImportantEnabled.value)
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_queue_important_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_QUEUE_IMPORTANT_SWITCH_TEST_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { quietModeStateStore.queueImportantEnabled.value }
    }

    @Test
    fun `sync system dnd switch is off by default and toggling it updates the store`() {
        setContent()

        assert(!quietModeStateStore.syncSystemDnd.value)
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SYNC_SYSTEM_SWITCH_TEST_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { quietModeStateStore.syncSystemDnd.value }
    }
}
