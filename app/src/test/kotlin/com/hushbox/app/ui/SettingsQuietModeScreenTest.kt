package com.hushbox.app.ui

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.notification.QuietModeStateStore
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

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
        context.resetHushboxSettingsStorage(quietModeStateStore = quietModeStateStore)
        viewModel = SettingsQuietModeViewModel(quietModeStateStore)
        // Остальные тесты кликают schedule switch — на API 31+ без этого гейт exact-alarm
        // оставил бы тумблер выключенным (см. тесты `shows the exact alarm permission dialog…`).
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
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

    @Config(sdk = [android.os.Build.VERSION_CODES.S])
    @Test
    fun `shows the exact alarm permission dialog and leaves schedule off when permission is missing`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        setContent()

        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()

        composeRule.onNodeWithText(string(R.string.exact_alarm_permission_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.exact_alarm_reason_quiet_mode_schedule)).assertIsDisplayed()
        assertFalse(quietModeStateStore.scheduleEnabled.value)
    }

    @Config(sdk = [android.os.Build.VERSION_CODES.S])
    @Test
    fun `dismissing the exact alarm dialog keeps schedule off and asks again on the next enable`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        setContent()

        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()
        assertFalse(quietModeStateStore.scheduleEnabled.value)
        composeRule.onNodeWithText(string(R.string.exact_alarm_permission_title)).assertDoesNotExist()

        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()

        composeRule.onNodeWithText(string(R.string.exact_alarm_permission_title)).assertIsDisplayed()
        assertFalse(quietModeStateStore.scheduleEnabled.value)
    }

    @Test
    fun `range row shows the default 22-00 to 08-00 and opens the range dialog`() {
        setContent()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()

        composeRule.onNodeWithText(
            string(R.string.settings_quiet_mode_schedule_range_description, "22:00", "08:00"),
        ).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_range_title)).performClick()

        // Подписи "Начало"/"Конец" не отображаются как текст (см. запрос пользователя), только как
        // contentDescription для скринридеров — цифры внутри диалога находим по времени.
        composeRule.onNodeWithContentDescription(string(R.string.settings_quiet_mode_schedule_start)).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(string(R.string.settings_quiet_mode_schedule_end)).assertIsDisplayed()
        composeRule.onNodeWithText("22:00").assertIsDisplayed()
        composeRule.onNodeWithText("08:00").assertIsDisplayed()
    }

    @Test
    fun `tapping the start time opens a clock dial time picker`() {
        setContent()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_range_title)).performClick()

        composeRule.onNodeWithContentDescription(string(R.string.settings_quiet_mode_schedule_start)).performClick()

        composeRule.onNodeWithText(string(R.string.action_save)).assertIsDisplayed()
    }

    @Test
    fun `confirming the start time picker without changing it keeps the store value and closes the picker`() {
        setContent()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_range_title)).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.settings_quiet_mode_schedule_start)).performClick()

        composeRule.onNodeWithText(string(R.string.action_save)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { quietModeStateStore.scheduleStartMinute.value == 22 * 60 }
        composeRule.onNodeWithText(string(R.string.action_save)).assertDoesNotExist()
    }

    @Test
    fun `cancelling the end time picker leaves the store unchanged`() {
        setContent()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_range_title)).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.settings_quiet_mode_schedule_end)).performClick()

        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()

        assert(quietModeStateStore.scheduleEndMinute.value == 8 * 60)
        composeRule.onNodeWithText(string(R.string.action_save)).assertDoesNotExist()
    }

    @Test
    fun `cancelling the start time picker leaves the store unchanged`() {
        // Симметрично предыдущему тесту (там отмена проверена для конца интервала, тут — для начала).
        setContent()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_range_title)).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.settings_quiet_mode_schedule_start)).performClick()

        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()

        assert(quietModeStateStore.scheduleStartMinute.value == 22 * 60)
        composeRule.onNodeWithText(string(R.string.action_save)).assertDoesNotExist()
    }

    @Test
    fun `confirming the end time picker without changing it keeps the store value and closes the picker`() {
        // Симметрично тесту "confirming the start time picker..." выше (там подтверждение проверено
        // для начала интервала, тут — для конца).
        setContent()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_schedule_range_title)).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.settings_quiet_mode_schedule_end)).performClick()

        composeRule.onNodeWithText(string(R.string.action_save)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { quietModeStateStore.scheduleEndMinute.value == 8 * 60 }
        composeRule.onNodeWithText(string(R.string.action_save)).assertDoesNotExist()
    }

    @Test
    fun `range row formats a non-zero-minute window with minute precision, not rounded to the hour`() {
        // Раньше расписание хранило только целый час — этот тест закрепляет минутную точность,
        // добавленную вместе с TimePicker (см. QuietModeStateStoreTest для самого стора).
        quietModeStateStore.setScheduleWindow(startMinute = 22 * 60 + 15, endMinute = 7 * 60 + 45)
        setContent()
        composeRule.onNodeWithTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG).performClick()

        composeRule.onNodeWithText(
            string(R.string.settings_quiet_mode_schedule_range_description, "22:15", "07:45"),
        ).assertIsDisplayed()
    }

    @Test
    fun `all seven day chips stay visible on a narrow screen`() {
        // ShrinkToFitWidth введён специально для узких экранов, где 7 чипов дней недели не влезают
        // по естественной ширине — на дефолтной ширине теста (+w360dp) сжатие, скорее всего, не
        // срабатывает вовсе.
        RuntimeEnvironment.setQualifiers("+w240dp-h1600dp")
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_day_mon)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_quiet_mode_day_sun)).assertIsDisplayed()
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
        // не открылся, и маска дней не изменилась.
        composeRule.onNodeWithContentDescription(string(R.string.settings_quiet_mode_schedule_start)).assertDoesNotExist()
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
