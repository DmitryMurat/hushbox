package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.hushbox.app.R
import com.hushbox.app.test.HiltTestActivity
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * [HistoryScreen] сам берёт [HistoryViewModel] через `hiltViewModel()` (в
 * отличие от [SettingsScreen], которому viewModel передают параметром) — поэтому единственный
 * способ прогнать её empty-ветку целиком, как в проде, это настоящий Hilt-граф с in-memory БД,
 * по образцу [MainScreenNavigationTest].
 *
 * Мигрирован на `junit4.v2.createAndroidComposeRule`. Раньше здесь был ещё один тест — "shows the
 * notification once one exists in the repository", ожидавший появления карточки в списке через
 * `composeRule.waitUntil(timeoutMillis = 5_000) { ... }`. Он был флейковым на ПОЛНОМ прогоне
 * (`./gradlew testDebugUnitTest`, 666 тестов) с частотой ~60% по `ComposeTimeoutException`,
 * причём флейк воспроизводился и на v1 (`UnconfinedTestDispatcher`), и на v2
 * (`StandardTestDispatcher`) — то есть не был специфичен для конкретного диспетчера.
 *
 * Расследование (см. git-историю этого файла) показало, что `waitUntil` тут в принципе не мог
 * стать детерминированным: `collectAsLazyPagingItems()` из paging-compose 3.5.1 использует не
 * `Dispatchers.Main`/`Dispatchers.setMain(...)` (который подставляет тестовый rule), а отдельный,
 * жёстко захардкоженный `AndroidUiDispatcher.Main` (см. `LazyPagingItems.mainDispatcher` —
 * androidx.paging.compose.UiDispatcher.android.kt) для применения диффов страниц к списку. Он не
 * управляется ни `TestCoroutineScheduler` v2-рула, ни `composeRule.waitForIdle()`/`mainClock`, ни
 * ручным `ShadowLooper.idle()` — экспериментально показано (см. предыдущие версии этого файла),
 * что даже 20 подряд явных прокачек `waitForIdle()` + `ShadowLooper.idle()` не гарантируют, что
 * `Pager` успеет доставить первую страницу до проверки: под нагрузкой полного прогона (666 тестов
 * в одной JVM, GC/JIT) список стабильно остаётся пустым (`CollectionInfo(rowCount=0)`), хотя БД
 * уже содержит запись (`observeHasHistory(true) == true`). Это ограничение самой библиотеки
 * paging-compose в связке с Robolectric, а не тестового кода.
 *
 * Поэтому сходимость `PagingData` из [HistoryViewModel.historyItems] теперь проверяется
 * детерминированно на уровне ViewModel — `androidx.paging.testing.asSnapshot()` в
 * [HistoryViewModelTest] (тест `historyItems contains the notification once it exists in the
 * repository`), где `Pager` собирается напрямую через `Flow`, без Compose/`AndroidUiDispatcher` в
 * цепочке. Здесь остаётся только Compose-smoke-тест начального (пустого) состояния экрана.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class HistoryScreenTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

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
}
