package com.hushbox.app.ui

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.resetHushboxNavigationStateStorage
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.ui.nav.HushboxDestination
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Навигационный каркас MainScreen (Фаза "Navigation-Compose"): переходы по боковому меню,
 * заголовки экранов, диалог отключения обработки. Использует настоящий Hilt-граф (с in-memory
 * БД вместо продовой) — иначе RulesScreen/HistoryScreen/Debug-экран, сами берущие
 * hiltViewModel(), не соберутся.
 */
@HiltAndroidTest
class MainScreenNavigationTest : HiltComposeScreenTest() {

    @Inject
    lateinit var processingStateStore: ProcessingStateStore

    @Inject
    lateinit var lastScreenStore: LastScreenStore

    @Before
    fun clearSharedPreferences() {
        // Робелектрик может переиспользовать один и тот же файл SharedPreferences между тестами.
        val context = composeRule.activity.applicationContext
        context.resetHushboxSettingsStorage(processingStateStore = processingStateStore)
        context.resetHushboxNavigationStateStorage(lastScreenStore = lastScreenStore)
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                MainScreen()
            }
        }
    }

    // ComposeTestRule.setContent() можно вызвать только один раз для данной Activity. Чтобы
    // сэмулировать полностью новую композицию MainScreen (новый NavController, стартующий с
    // MAIN — как после finish() и следующего запуска), вручную ставим новый ComposeView поверх
    // уже существующей Activity вместо повторного вызова setContent() у rule.
    private fun setFreshContent() {
        composeRule.runOnUiThread {
            val activity = composeRule.activity
            val composeView = androidx.compose.ui.platform.ComposeView(activity)
            activity.setContentView(composeView)
            composeView.setContent {
                HushboxTheme {
                    MainScreen()
                }
            }
        }
    }

    // Пункт бокового меню и заголовок TopAppBar показывают одинаковый текст маршрута (например,
    // "Settings") — оба одновременно в дереве, пока drawer открыт поверх предыдущего экрана.
    // hasClickAction() отличает кликабельный NavigationDrawerItem от статичного заголовка.
    private fun clickDrawerItem(label: String) {
        composeRule.onNode(hasText(label) and hasClickAction()).performClick()
    }

    @Test
    fun `initial screen is the main today list with the drawer closed`() {
        setContent()

        composeRule.onNodeWithTag(SCREEN_TITLE_TEST_TAG).assertIsDisplayed().assert(hasText("Today"))
        composeRule.onNodeWithText("Rules").assertIsNotDisplayed()
    }

    @Test
    fun `drawer navigation updates the screen title for every destination`() {
        setContent()

        val destinations = listOf("Rules", "History", "Settings", "About", "Debug")
        for (menuLabel in destinations) {
            composeRule.onNodeWithContentDescription("Menu").performClick()
            clickDrawerItem(menuLabel)
            composeRule.onNodeWithTag(SCREEN_TITLE_TEST_TAG).assertIsDisplayed().assert(hasText(menuLabel))
        }
    }

    @Test
    fun `reopening an already selected destination does not crash and keeps its title`() {
        setContent()

        composeRule.onNodeWithContentDescription("Menu").performClick()
        clickDrawerItem("Settings")
        composeRule.onNodeWithContentDescription("Menu").performClick()
        clickDrawerItem("Settings")

        composeRule.onNodeWithTag(SCREEN_TITLE_TEST_TAG).assertIsDisplayed().assert(hasText("Settings"))
    }

    // Регрессия: закрытие приложения по системной кнопке "Назад" с экрана "История" уничтожает
    // Activity целиком (finish()) — при следующем запуске MainScreen пересоздаётся с нуля, и
    // NavHost всегда стартует с MAIN. Раньше LaunchedEffect(currentRoute) на первом же кадре
    // безусловно перезаписывал last_route значением MAIN, затирая сохранённое "history". Второй
    // setContent() здесь эмулирует именно такое пересоздание (новый NavController с нуля), а не
    // просто рекомпозицию/recreate() Activity, которая переиспользовала бы сохранённое состояние.
    @Test
    fun `last route survives a fresh MainScreen composition after navigating to History`() {
        setContent()

        composeRule.onNodeWithContentDescription("Menu").performClick()
        clickDrawerItem("History")
        composeRule.waitForIdle()

        assert(lastScreenStore.getLastRoute() == "history") {
            "expected last route to be recorded as 'history', was ${lastScreenStore.getLastRoute()}"
        }

        setFreshContent()
        composeRule.waitForIdle()

        assert(lastScreenStore.getLastRoute() == "history") {
            "fresh MainScreen composition overwrote last route with ${lastScreenStore.getLastRoute()}"
        }
    }

    // Регрессия: холодный старт из шторки (EXTRA_FROM_SHADE) или после ввода PIN может открыть
    // приложение сразу на последнем посещённом экране (LastScreenStore), включая подэкраны
    // настроек. Раньше onBackClick у SettingsGeneral/Notifications/Security/Feedback вызывал
    // голый backStack.removeLastOrNull() в обход защиты popUnlessLast(), и при backStack из
    // одного элемента NavDisplay падал с IllegalArgumentException("backstack cannot be empty") —
    // тот же класс краша, что чинили в MainScreenBackStackTest, но в других местах кода. Простое
    // "ничего не делать" на стеке из одного элемента (как в popUnlessLast) не крашит, но и не
    // возвращает пользователя никуда — withParentChain() решает это, изначально засеивая backStack
    // логическим родителем экрана (Settings для подэкранов настроек).
    // Регрессия: открытие из шторки на вкладку «Скрытые» (override → MAIN + LOW) при
    // устаревшем last_route="settings" не меняло back stack (уже Main) — recordRoute не
    // срабатывал, и после прочтения всех скрытых следующее открытие из шторки вело в Настройки.
    @Test
    fun `launch target to Main records main route when back stack already starts on Main`() {
        lastScreenStore.setLastRoute(HushboxDestination.Settings.routeId)

        composeRule.setContent {
            HushboxTheme {
                MainScreen(
                    launchTarget = LaunchTarget(HushboxDestination.Main, priority = Priority.LOW, id = 1),
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals(HushboxDestination.Main.routeId, lastScreenStore.getLastRoute())
        assertEquals(Priority.LOW, lastScreenStore.getLastTabPriority())
        composeRule.onNodeWithTag(SCREEN_TITLE_TEST_TAG).assertIsDisplayed().assert(hasText("Today"))
    }

    // Регрессия: NavDisplay кэширует NavEntry по back stack, поэтому тап по шторке, пока
    // «Сегодня» уже на экране (onNewIntent), не должен терять launchTarget. Иначе вкладка
    // «Скрытые» не открывается, а повторный тап на уже открытой «Скрытые» не скроллит.
    @Test
    fun `launch target after composition switches to the Hidden tab`() {
        lastScreenStore.setLastTabPriority(Priority.IMPORTANT)
        val launchTarget = mutableStateOf<LaunchTarget?>(null)

        composeRule.setContent {
            HushboxTheme {
                MainScreen(
                    launchTarget = launchTarget.value,
                    onLaunchTargetConsumed = { launchTarget.value = null },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasText(string(R.string.tab_important)) and hasClickAction()).assertIsSelected()

        launchTarget.value = LaunchTarget(HushboxDestination.Main, priority = Priority.LOW, id = 1)
        composeRule.waitForIdle()

        composeRule.onNode(hasText(string(R.string.tab_low)) and hasClickAction()).assertIsSelected()
        assertEquals(Priority.LOW, lastScreenStore.getLastTabPriority())
    }

    @Test
    fun `launch target to Hidden while Hidden is already selected keeps the Hidden tab`() {
        lastScreenStore.setLastTabPriority(Priority.LOW)
        val launchTarget = mutableStateOf<LaunchTarget?>(null)

        composeRule.setContent {
            HushboxTheme {
                MainScreen(
                    launchTarget = launchTarget.value,
                    onLaunchTargetConsumed = { launchTarget.value = null },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasText(string(R.string.tab_low)) and hasClickAction()).assertIsSelected()

        launchTarget.value = LaunchTarget(HushboxDestination.Main, priority = Priority.LOW, id = 2)
        composeRule.waitForIdle()

        composeRule.onNode(hasText(string(R.string.tab_low)) and hasClickAction()).assertIsSelected()
        assertEquals(Priority.LOW, lastScreenStore.getLastTabPriority())
    }

    @Test
    fun `pressing back on a cold start that opens directly on Settings General returns to the Settings menu`() {
        composeRule.setContent {
            HushboxTheme {
                MainScreen(launchTarget = LaunchTarget(HushboxDestination.SettingsGeneral, priority = null, id = 1))
            }
        }

        composeRule.onNodeWithContentDescription(string(R.string.cd_back)).performClick()

        composeRule.onNodeWithTag(SCREEN_TITLE_TEST_TAG).assertIsDisplayed().assert(hasText("Settings"))
    }

    @Test
    fun `processing indicator starts enabled and clicking it while enabled asks for confirmation`() {
        setContent()

        composeRule.onNodeWithTag(PROCESSING_INDICATOR_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithTag(PROCESSING_INDICATOR_TEST_TAG).performClick()

        composeRule.onNodeWithText("Disable processing?").assertIsDisplayed()
    }

    @Test
    fun `cancelling the disable dialog leaves processing enabled`() {
        setContent()

        composeRule.onNodeWithTag(PROCESSING_INDICATOR_TEST_TAG).performClick()
        composeRule.onNodeWithText("Cancel").performClick()

        composeRule.onNodeWithText("Disable processing?").assertIsNotDisplayed()
        assert(processingStateStore.enabled.value)
    }

    @Test
    fun `confirming the disable dialog turns processing off`() {
        setContent()

        composeRule.onNodeWithTag(PROCESSING_INDICATOR_TEST_TAG).performClick()
        composeRule.onNodeWithText("Disable").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            !processingStateStore.enabled.value
        }
        composeRule.onNodeWithTag(PROCESSING_INDICATOR_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("🔴").assertIsDisplayed()
    }

    @Test
    fun `shows exact alarm permission dialog when the store flag is set and cancel dismisses it`() {
        processingStateStore.markExactAlarmPermissionNeeded()
        setContent()

        composeRule.onNodeWithText(string(R.string.exact_alarm_permission_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.exact_alarm_reason_revoked)).assertIsDisplayed()

        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()

        composeRule.onNodeWithText(string(R.string.exact_alarm_permission_title)).assertIsNotDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            !processingStateStore.exactAlarmPermissionNeeded.value
        }
    }
}
