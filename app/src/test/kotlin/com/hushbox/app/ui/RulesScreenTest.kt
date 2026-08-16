package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.hushbox.app.R
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.repository.AppBlacklistRuleRepository
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.NotificationRepository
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
import org.robolectric.annotation.Config

/**
 * [RulesScreen] — вкладки «Белый список»/«Чёрный список» поверх общих [RuleFormSheet] и списка
 * правил. [RuleFormSheetTest] покрывает саму форму в изоляции; здесь — сквозная проверка, что
 * вкладка «Чёрный список» реально ходит в [AppBlacklistRuleRepository] через
 * [BlacklistRulesViewModel] (hiltViewModel() внутри RulesScreen, поэтому нужен настоящий
 * Hilt-граф — как в [MainScreenNavigationTest]).
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class RulesScreenTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    @Inject
    lateinit var notificationRepository: NotificationRepository

    @Inject
    lateinit var appBlacklistRuleRepository: AppBlacklistRuleRepository

    @Inject
    lateinit var classifierDataRepository: ClassifierDataRepository

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                RulesScreen()
            }
        }
    }

    private fun string(resId: Int, vararg args: Any): String = composeRule.activity.getString(resId, *args)

    /** Кликает последний узел с этим текстом — используется, когда та же строка уже отображена в
     *  списке правил под открытой шторкой формы (сама форма добавлена в дерево позже). */
    private fun clickLastNodeWithText(text: String) {
        val count = composeRule.onAllNodesWithText(text).fetchSemanticsNodes().size
        composeRule.onAllNodesWithText(text)[count - 1].performClick()
    }

    /** Заводит уведомление с сохранёнными признаками, чтобы форма увидела это приложение/канал —
     * оба читаются из истории оповещений (см. [RuleFormSheetTest.seedNotificationWithChannel]). */
    private fun seedNotificationWithChannel(packageName: String, channelId: String) = runBlocking {
        val id = notificationRepository.upsert(
            NotificationEntity(
                notificationKey = "key-$packageName-$channelId",
                packageName = packageName,
                title = "Title",
                text = "Text",
                postedAt = System.currentTimeMillis(),
            ),
        )
        classifierDataRepository.saveFeatures(
            NotificationFeatureEntity(
                notificationId = id,
                appCategory = null,
                channelId = channelId,
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 12,
            ),
        )
    }

    @Test
    fun `starts on the allowlist tab with both tab labels visible`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.tab_allowlist)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.tab_blocklist)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.rules_empty)).assertIsDisplayed()
    }

    @Test
    fun `switching to the blocklist tab shows its own empty state`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.tab_blocklist)).performClick()

        composeRule.onNodeWithText(string(R.string.rules_empty)).assertIsDisplayed()
    }

    @Test
    fun `adding a rule on the blocklist tab persists it via AppBlacklistRuleRepository`() {
        seedNotificationWithChannel("com.example.app", "messages")
        setContent()

        composeRule.onNodeWithText(string(R.string.tab_blocklist)).performClick()
        composeRule.onNodeWithContentDescription(string(R.string.cd_add_rule)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("com.example.app").performClick()
        composeRule.onNodeWithText(string(R.string.all_channels)).performClick()
        // Кнопка "Сохранить" включается асинхронно (suspend-проверка на дубликат и на критичный
        // пакет уходят в репозиторий) — один waitForIdle() не всегда успевает дождаться под
        // Robolectric, поэтому ждём именно enabled-состояния перед кликом.
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching { composeRule.onNodeWithText(string(R.string.action_save)).assertIsEnabled() }.isSuccess
        }
        composeRule.onNodeWithText(string(R.string.action_save)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { appBlacklistRuleRepository.ruleExists("com.example.app", AppRuleEntity.ALL_CHANNELS_ID, textPattern = null) }
        }
    }

    @Test
    fun `adding a rule with the same app plus channel but a different text pattern does not replace the existing one`() {
        seedNotificationWithChannel("com.example.app", "messages")
        runBlocking {
            appBlacklistRuleRepository.upsertRule(
                AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = AppRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1_000),
            )
        }
        setContent()

        composeRule.onNodeWithText(string(R.string.tab_blocklist)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("com.example.app").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription(string(R.string.cd_add_rule)).performClick()
        composeRule.waitForIdle()
        // "com.example.app"/"All channels" встречаются и в уже существующей строке списка правил
        // под шторкой, и в самой форме — см. clickLastNodeWithText.
        clickLastNodeWithText("com.example.app")
        clickLastNodeWithText(string(R.string.all_channels))
        composeRule.onNodeWithTag(TextPatternFieldTestTag).performTextInput("промо")
        // См. комментарий в "adding a rule on the blocklist tab..." — дожидаемся именно
        // enabled-состояния кнопки: проверка на дубликат уходит в репозиторий асинхронно.
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching { composeRule.onNodeWithText(string(R.string.action_save)).assertIsEnabled() }.isSuccess
        }
        composeRule.onNodeWithText(string(R.string.action_save)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { appBlacklistRuleRepository.observeRules().first().size == 2 }
        }
        assert(
            runBlocking {
                appBlacklistRuleRepository.ruleExists("com.example.app", AppRuleEntity.ALL_CHANNELS_ID, textPattern = "промо")
            },
        )
        assert(
            runBlocking {
                appBlacklistRuleRepository.ruleExists("com.example.app", AppRuleEntity.ALL_CHANNELS_ID, textPattern = null)
            },
        )

        // Обе строки должны реально отрисоваться в списке (а не просто существовать в БД) —
        // именно на этом падал LazyColumn, когда ключом элемента была пара app+channel, а не id.
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("com.example.app").fetchSemanticsNodes().size == 2
        }
    }

    @Test
    fun `deleting a rule on the blocklist tab removes it via AppBlacklistRuleRepository`() {
        runBlocking {
            appBlacklistRuleRepository.upsertRule(
                AppRuleEntity(kind = RuleKind.BLACKLIST, packageName = "com.example.app", channelId = AppRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1_000),
            )
        }
        setContent()

        composeRule.onNodeWithText(string(R.string.tab_blocklist)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("com.example.app").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription(string(R.string.cd_rule_actions)).performClick()
        composeRule.onNodeWithText(string(R.string.action_delete_rule)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { appBlacklistRuleRepository.observeRules().first().isEmpty() }
        }
    }
}
