package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.hushbox.app.R
import com.hushbox.app.data.repository.FeedbackRepository
import com.hushbox.app.test.HiltTestActivity
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.CompletableDeferred
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class GatedFakeFeedbackRepository : FeedbackRepository {
    var shouldFail = false
    val gate = CompletableDeferred<Unit>()

    override suspend fun submitFeedback(text: String, includeDeviceStats: Boolean) {
        gate.await()
        if (shouldFail) throw RuntimeException("network error")
    }
}

/**
 * [FeedbackScreen] — единственный экран, до сих пор не рендерившийся ни в одном тесте (ни
 * напрямую, ни через навигацию MainScreenNavigationTest, т.к. открывается кнопкой с AboutScreen,
 * а не пунктом бокового меню). Смоук-покрытие добавлено перед обновлением Compose BOM — форма
 * зависит от Material3-компонентов (OutlinedTextField/Switch/Snackbar), которые чаще всего меняют
 * поведение/вид между релизами библиотеки.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class FeedbackScreenTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    private lateinit var repository: GatedFakeFeedbackRepository
    private lateinit var viewModel: FeedbackViewModel

    @Before
    fun setUp() {
        hiltRule.inject()
        repository = GatedFakeFeedbackRepository()
        viewModel = FeedbackViewModel(repository)
    }

    private fun string(resId: Int): String = composeRule.activity.getString(resId)

    private fun setContent(onFeedbackSent: () -> Unit = {}) {
        composeRule.setContent {
            HushboxTheme {
                FeedbackScreen(onMenuClick = {}, onFeedbackSent = onFeedbackSent, viewModel = viewModel)
            }
        }
    }

    @Test
    fun `shows hint text and device stats switch, send button disabled while text is empty`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.feedback_hint)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.feedback_include_device_stats)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_send)).assertIsNotEnabled()
    }

    @Test
    fun `send button becomes enabled once text is entered`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.feedback_hint)).performTextInput("Some feedback")

        composeRule.onNodeWithText(string(R.string.action_send)).assertIsEnabled()
    }

    @Test
    fun `successful submission shows the sent snackbar and invokes onFeedbackSent`() {
        var sent = false
        setContent(onFeedbackSent = { sent = true })

        composeRule.onNodeWithText(string(R.string.feedback_hint)).performTextInput("Some feedback")
        composeRule.onNodeWithText(string(R.string.action_send)).performClick()
        repository.gate.complete(Unit)

        // onFeedbackSent() запускается только после того, как снекбар сам закроется (см.
        // FeedbackScreen.LaunchedEffect), поэтому дожидаться его показа отдельно уже нельзя —
        // к моменту, когда sent == true, снекбар неизбежно скрыт. Снекбар живёт 5с
        // (showTimedSnackbar) — таймаут ожидания взят с запасом.
        composeRule.waitUntil(timeoutMillis = 7_000) { sent }
    }

    @Test
    fun `failed submission resets to idle without clearing the entered text`() {
        setContent()
        repository.shouldFail = true

        composeRule.onNodeWithText(string(R.string.feedback_hint)).performTextInput("Some feedback")
        composeRule.onNodeWithText(string(R.string.action_send)).performClick()
        repository.gate.complete(Unit)

        // Снекбар с ошибкой сам скрывается ещё до того, как resetSendState() успевает отработать
        // (см. FeedbackScreen.LaunchedEffect) — ждём именно возврата в IDLE, а не видимости снекбара,
        // иначе проверка ловит гонку между показом и автоскрытием снекбара. Снекбар живёт 5с
        // (showTimedSnackbar) — таймаут ожидания взят с запасом.
        composeRule.waitUntil(timeoutMillis = 7_000) { viewModel.sendState.value == FeedbackSendState.IDLE }
        // Текст поля не сбрасывается при ошибке (в отличие от SENT) — пользователю не нужно вводить отзыв заново.
        composeRule.onNodeWithText("Some feedback").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_send)).assertIsEnabled()
    }
}
