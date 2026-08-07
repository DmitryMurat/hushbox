package com.hushbox.app.ui

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.ProcessingStateStore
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
 * Навигационный каркас MainScreen (Фаза "Navigation-Compose"): переходы по боковому меню,
 * заголовки экранов, диалог отключения обработки, передача RulePrefill между главным списком
 * и экраном правил. Использует настоящий Hilt-граф (с in-memory БД вместо продовой) — иначе
 * RulesScreen/NotificationHistoryScreen/Debug-экран, сами берущие hiltViewModel(), не соберутся.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class MainScreenNavigationTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    @Inject
    lateinit var repository: NotificationRepository

    @Inject
    lateinit var processingStateStore: ProcessingStateStore

    @Before
    fun setUp() {
        hiltRule.inject()
        // Робелектрик может переиспользовать один и тот же файл SharedPreferences между тестами.
        val context = composeRule.activity.applicationContext
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                MainScreen()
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
    fun `initial screen is the main notifications list with the drawer closed`() {
        setContent()

        composeRule.onNodeWithTag(SCREEN_TITLE_TEST_TAG).assertIsDisplayed().assert(hasText("Notifications"))
        composeRule.onNodeWithText("Allowlist").assertIsNotDisplayed()
    }

    @Test
    fun `drawer navigation updates the screen title for every destination`() {
        setContent()

        val destinations = listOf("Allowlist", "History", "Settings", "About", "Debug")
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

    @Test
    fun `processing indicator starts enabled and clicking it while enabled asks for confirmation`() {
        setContent()

        composeRule.onNodeWithContentDescription("Menu").performClick()
        composeRule.onNodeWithText("🟢").assertIsDisplayed()
        composeRule.onNodeWithText("🟢").performClick()

        composeRule.onNodeWithText("Disable notification processing?").assertIsDisplayed()
    }

    @Test
    fun `cancelling the disable dialog leaves processing enabled`() {
        setContent()

        composeRule.onNodeWithContentDescription("Menu").performClick()
        composeRule.onNodeWithText("🟢").performClick()
        composeRule.onNodeWithText("Cancel").performClick()

        composeRule.onNodeWithText("Disable notification processing?").assertIsNotDisplayed()
        assert(processingStateStore.enabled.value)
    }

    @Test
    fun `confirming the disable dialog turns processing off`() {
        setContent()

        composeRule.onNodeWithContentDescription("Menu").performClick()
        composeRule.onNodeWithText("🟢").performClick()
        composeRule.onNodeWithText("Disable").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            !processingStateStore.enabled.value
        }
        composeRule.onNodeWithText("🔴").assertIsDisplayed()
    }

    @Test
    fun `creating a rule from a notification card navigates to the rules screen prefilled`() {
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

        // Уведомление без сохранённых признаков (saveFeatures не вызывался) по умолчанию получает
        // Priority.IMPORTANT — см. NotificationListViewModel.toListItem — поэтому оно на вкладке
        // "Important", а не на стартовой "Critical".
        composeRule.onNodeWithText("Important").performClick()

        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Create rule").performClick()

        composeRule.onNodeWithTag(SCREEN_TITLE_TEST_TAG).assertIsDisplayed().assert(hasText("Allowlist"))
        composeRule.onNodeWithText("New rule").assertIsDisplayed()
    }
}
