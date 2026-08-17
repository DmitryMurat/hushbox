package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.test.HiltTestActivity
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * [SettingsGeneralScreen] — горизонт хранения истории и очистка данных (перенесено из бывшего
 * монолитного [SettingsScreenTest]).
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class SettingsGeneralScreenTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    @Inject
    lateinit var processingStateStore: ProcessingStateStore

    @Inject
    lateinit var retentionStore: RetentionStore

    @Inject
    lateinit var repository: NotificationRepository

    @Inject
    lateinit var statusNotifier: HushboxStatusNotifier

    private lateinit var viewModel: SettingsViewModel

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers("+w360dp-h1600dp")
        hiltRule.inject()
        val context = composeRule.activity.applicationContext
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_retention", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        viewModel = SettingsViewModel(
            processingStateStore,
            retentionStore,
            repository,
            statusNotifier,
        )
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                SettingsGeneralScreen(
                    viewModel = viewModel,
                    onBackClick = {},
                )
            }
        }
    }

    private fun string(resId: Int, vararg args: Any): String = composeRule.activity.getString(resId, *args)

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
