package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.hushbox.app.R
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.test.HiltTestActivity
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [HistoryScreen] сам берёт [HistoryViewModel] через `hiltViewModel()` (в
 * отличие от [SettingsScreen], которому viewModel передают параметром) — поэтому единственный
 * способ прогнать её реальную empty/non-empty-ветку целиком, как в проде, это настоящий Hilt-граф
 * с in-memory БД, по образцу [MainScreenNavigationTest].
 *
 * Намеренно НЕ мигрирован на `junit4.v2.createAndroidComposeRule` (в отличие от остальных
 * тестовых классов в этом пакете). После рефакторинга [HistoryViewModel] (общий `stateIn`-upstream
 * вместо двух независимых `flatMapLatest` на `processRuleNotifications` + `SharingStarted.Eagerly`
 * для `hasHistory`/`availableHistoryPackages`) флейк `shows the notification once one exists in the
 * repository` под v2 (StandardTestDispatcher) на ПОЛНОМ прогоне (`./gradlew testDebugUnitTest`,
 * 666 тестов) сохранился примерно на том же уровне, что и до рефакторинга: 3 падения из 5 прогонов
 * подряд (~60%) по `ComposeTimeoutException` на `waitUntil`.
 *
 * Проверка также показала, что этот же тест иногда падает по той же причине и на v1
 * (`UnconfinedTestDispatcher`) — как на полном прогоне (1 падение из нескольких прогонов ещё на
 * исходном, не тронутом в этой сессии [HistoryViewModel]), так и разово при прогоне одного пакета
 * `com.hushbox.app.ui.*` (202 теста). То есть "гонки нет" для v1, зафиксированное в более ранней
 * версии этого комментария, — не строгая гарантия, а лишь наблюдение с меньшей частотой падений;
 * само падение, судя по всему, зависит от накопленного состояния JVM (GC/JIT/потоки) за прогон, а
 * не только от конкретного TestDispatcher или графа корутин в [HistoryViewModel]. Рефакторинг
 * архитектурно полезен сам по себе (меньше дублирующихся подписок на `processRuleNotifications`,
 * стримы стартуют вместе с ViewModel), но не решает эту более общую и, похоже, средовую проблему.
 * Оставлено на v1 как эмпирически более редкий вариант падения из измеренных здесь, без тестовых
 * костылей (увеличения таймаутов и т.п.) — по плану рефакторинга.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class HistoryScreenTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    @Inject
    lateinit var repository: NotificationRepository

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                HistoryScreen()
            }
        }
    }

    private fun string(resId: Int): String = composeRule.activity.getString(resId)

    @Test
    fun `shows the empty state when there is no history`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.history_empty)).assertIsDisplayed()
    }

    @Test
    fun `shows the notification once one exists in the repository`() {
        runBlocking {
            repository.upsert(
                NotificationEntity(
                    notificationKey = "history-key-1",
                    packageName = "com.example.app",
                    title = "History title",
                    text = "History text",
                    postedAt = System.currentTimeMillis(),
                ),
            )
        }

        setContent()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("History title").fetchSemanticsNodes().isNotEmpty()
        }
    }
}
