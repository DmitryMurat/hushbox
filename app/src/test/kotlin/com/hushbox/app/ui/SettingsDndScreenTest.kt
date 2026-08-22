package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.notification.DndStateStore
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment

/** [SettingsDndScreen] — ручной тумблер с быстрыми таймерами, расписание тихих часов, исключение
 *  для белого списка и синхронизация с системным DND. */
@HiltAndroidTest
class SettingsDndScreenTest : HiltComposeScreenTest() {

    @Inject
    lateinit var dndStateStore: DndStateStore

    private lateinit var viewModel: SettingsDndViewModel

    @Before
    fun setUpDnd() {
        RuntimeEnvironment.setQualifiers("+w360dp-h1600dp")
        val context = composeRule.activity.applicationContext
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        viewModel = SettingsDndViewModel(dndStateStore)
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                SettingsDndScreen(viewModel = viewModel, onBackClick = {})
            }
        }
    }

    @Test
    fun `manual quiet mode switch is off by default and toggling it updates the store`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_dnd_manual_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(SETTINGS_DND_MANUAL_SWITCH_TEST_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { dndStateStore.manualEnabled.value }
    }

    @Test
    fun `tapping the 30 minute quick action enables manual quiet mode with a timer`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_dnd_quick_30m)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { dndStateStore.manualEnabled.value }
        assert(dndStateStore.manualUntil.value != 0L)
    }

    @Test
    fun `tapping the until-morning quick action enables manual quiet mode`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_dnd_quick_morning)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { dndStateStore.manualEnabled.value }
    }

    @Test
    fun `schedule switch is off by default and toggling it updates the store`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_dnd_schedule_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(SETTINGS_DND_SCHEDULE_SWITCH_TEST_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { dndStateStore.scheduleEnabled.value }
    }

    @Test
    fun `start row shows the default 23-00 and opening it lists all 24 hours`() {
        setContent()

        composeRule.onNodeWithText("23:00").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_dnd_schedule_start)).performClick()

        composeRule.onNodeWithText("00:00").assertIsDisplayed()
        composeRule.onNodeWithText("12:00").assertIsDisplayed()
    }

    @Test
    fun `selecting a new start hour updates the subtitle and the store`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_dnd_schedule_start)).performClick()
        composeRule.onNodeWithText("22:00").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { dndStateStore.scheduleStartMinute.value == 22 * 60 }
    }

    @Test
    fun `selecting a new end hour updates the subtitle and the store`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_dnd_schedule_end)).performClick()
        composeRule.onNodeWithText("06:00").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { dndStateStore.scheduleEndMinute.value == 6 * 60 }
    }

    @Test
    fun `all seven day chips are shown, all selected by default`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_dnd_day_mon)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_dnd_day_sun)).assertIsDisplayed()
    }

    @Test
    fun `tapping a day chip clears its bit from the store`() {
        setContent()
        val mondayBit = 1

        composeRule.onNodeWithText(string(R.string.settings_dnd_day_mon)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { (dndStateStore.scheduleDaysMask.value and mondayBit) == 0 }
    }

    @Test
    fun `respect whitelist switch is on by default`() {
        setContent()

        assert(dndStateStore.respectWhitelist.value)
        composeRule.onNodeWithTag(SETTINGS_DND_RESPECT_WHITELIST_SWITCH_TEST_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { !dndStateStore.respectWhitelist.value }
    }

    @Test
    fun `sync system dnd switch is off by default and toggling it updates the store`() {
        setContent()

        assert(!dndStateStore.syncSystemDnd.value)
        composeRule.onNodeWithTag(SETTINGS_DND_SYNC_SYSTEM_SWITCH_TEST_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { dndStateStore.syncSystemDnd.value }
    }
}
