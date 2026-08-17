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
 * [SettingsGeneralScreen] — язык, автозапуск и очистка данных (перенесено из бывшего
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

    // Регрессия: на API 33+ смена LocaleManager.applicationLocales (см.
    // ProcessingStateStore.setAppLanguage) сама асинхронно пересоздаёт Activity. Дублирующий
    // ручной activity.recreate() здесь создавал гонку двух пересозданий подряд, из-за которой
    // навигационный back stack не успевал восстановиться и пользователя выбрасывало на стартовый
    // экран (Notifications) вместо экрана настроек, с которого он менял язык.
    @Test
    fun `manual recreate is skipped on API 33+ since the system already recreates the activity`() {
        assert(!shouldManuallyRecreateForLanguageChange(sdkInt = 33)) {
            "API 33 (TIRAMISU) already recreates the activity via LocaleManager — manual recreate() would race with it"
        }
        assert(!shouldManuallyRecreateForLanguageChange(sdkInt = 34)) {
            "newer API levels must not manually recreate either"
        }
    }

    @Test
    fun `manual recreate is still needed below API 33 since there is no system-triggered recreate`() {
        assert(shouldManuallyRecreateForLanguageChange(sdkInt = 32)) {
            "below API 33 there is no LocaleManager-driven recreate, so the manual call must remain"
        }
    }
}
