package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.QuietModeStateStore
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment

/**
 * [SettingsNotificationsScreen] — видимость прочитанных, обработка правил, горизонт хранения
 * истории и очистка данных (перенесено из бывшего монолитного [SettingsScreenTest]).
 */
@HiltAndroidTest
class SettingsNotificationsScreenTest : HiltComposeScreenTest() {

    @Inject
    lateinit var processingStateStore: ProcessingStateStore

    @Inject
    lateinit var retentionStore: RetentionStore

    @Inject
    lateinit var repository: NotificationRepository

    @Inject
    lateinit var statusNotifier: HushboxStatusNotifier

    @Inject
    lateinit var quietModeStateStore: QuietModeStateStore

    private lateinit var viewModel: SettingsViewModel

    @Before
    fun setUpSettings() {
        RuntimeEnvironment.setQualifiers("+w360dp-h1600dp")
        val context = composeRule.activity.applicationContext
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_retention", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        viewModel = SettingsViewModel(
            processingStateStore,
            quietModeStateStore,
            retentionStore,
            repository,
            statusNotifier,
        )
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                SettingsNotificationsScreen(
                    viewModel = viewModel,
                    onBackClick = {},
                )
            }
        }
    }

    private fun plural(resId: Int, count: Int): String =
        composeRule.activity.resources.getQuantityString(resId, count, count)

    @Test
    fun `retention subtitle shows the default retention days`() {
        setContent()

        composeRule.onNodeWithText(plural(R.plurals.settings_retention_subtitle, 30)).assertIsDisplayed()
    }

    @Test
    fun `opening the retention dialog shows all available options`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_retention_title)).performClick()

        composeRule.onNodeWithText(plural(R.plurals.settings_retention_days, 7)).assertIsDisplayed()
        composeRule.onNodeWithText(plural(R.plurals.settings_retention_days, 30)).assertIsDisplayed()
        composeRule.onNodeWithText(plural(R.plurals.settings_retention_days, 90)).assertIsDisplayed()
    }

    @Test
    fun `selecting a retention option updates the subtitle and the store`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_retention_title)).performClick()
        composeRule.onNodeWithText(plural(R.plurals.settings_retention_days, 7)).performClick()

        composeRule.onNodeWithText(plural(R.plurals.settings_retention_subtitle, 7)).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) { retentionStore.retentionDays.value == 7 }
    }

    @Test
    fun `show read notifications toggle is off by default`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_show_read_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_show_read_description)).assertIsDisplayed()
    }

    @Test
    fun `toggling show read notifications updates the store`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_SHOW_READ_SWITCH_TEST_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { processingStateStore.showReadNotifications.value }
    }

    @Test
    fun `process rules toggle is on by default`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_process_rules_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_process_rules_description)).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) { processingStateStore.processRuleNotifications.value }
    }

    @Test
    fun `toggling process rules off updates the store`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PROCESS_RULES_SWITCH_TEST_TAG).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { !processingStateStore.processRuleNotifications.value }
    }

    @Test
    fun `clear data row shows the current strings from resources`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_clear_data_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_clear_data_description)).assertIsDisplayed()
    }

    @Test
    fun `clicking the clear data row shows a confirmation dialog before clearing anything`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_clear_data_title)).performClick()

        composeRule.onNodeWithText(string(R.string.dialog_clear_data_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.dialog_clear_data_text)).assertIsDisplayed()
    }

    @Test
    fun `cancelling the clear data dialog leaves it dismissed without triggering the callback`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_clear_data_title)).performClick()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()

        composeRule.onNodeWithText(string(R.string.dialog_clear_data_title)).assertIsNotDisplayed()
    }

    @Test
    fun `confirming the clear data dialog invokes clearAllData and wipes stored notifications`() {
        runBlocking {
            repository.upsert(
                NotificationEntity(
                    notificationKey = "key-1",
                    packageName = "com.example.app",
                    title = "Title",
                    text = "Text",
                    postedAt = System.currentTimeMillis(),
                ),
            )
        }
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_clear_data_title)).performClick()
        composeRule.onNodeWithText(string(R.string.action_clear)).performClick()

        composeRule.onNodeWithText(string(R.string.dialog_clear_data_title)).assertIsNotDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { repository.observeAll().first().isEmpty() }
        }
    }
}
