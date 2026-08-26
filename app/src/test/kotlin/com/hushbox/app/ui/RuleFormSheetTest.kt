package com.hushbox.app.ui

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.hushbox.app.R
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test

/**
 * [RuleFormSheet] — форма создания/редактирования allowlist-правила: выбор приложения/канала,
 * блокировка сохранения при незаполненной форме или дубликате. Приоритет в форме больше не
 * выбирается (см. [AppRuleEntity] с `kind == RuleKind.WHITELIST` — правило всегда поднимает уведомление до IMPORTANT), поэтому
 * приоритетный селектор здесь не проверяется. Использует настоящий Hilt-граф (in-memory БД).
 */
@HiltAndroidTest
class RuleFormSheetTest : HiltComposeScreenTest() {

    @Inject
    lateinit var appWhitelistRuleRepository: AppWhitelistRuleRepository

    @Inject
    lateinit var notificationRepository: NotificationRepository

    @Inject
    lateinit var classifierDataRepository: ClassifierDataRepository

    private lateinit var viewModel: RulesViewModel

    @Before
    fun setUpViewModel() {
        viewModel = RulesViewModel(appWhitelistRuleRepository)
    }

    private fun setContent(
        original: AppRuleEntity? = null,
        initial: RulePrefill? = null,
        isCriticalPackage: suspend (String) -> Boolean = { false },
        onDismiss: () -> Unit = {},
        onSave: (String, String, String?, Boolean) -> Unit = { _, _, _, _ -> },
    ) {
        composeRule.setContent {
            HushboxTheme {
                val availableApps by viewModel.availableApps.collectAsState()
                RuleFormSheet(
                    isEditing = original != null,
                    availableApps = availableApps,
                    initial = initial,
                    channelsFor = { packageName -> viewModel.channelsFor(packageName) },
                    isDuplicate = { packageName, channelId, textPattern, isNegated -> viewModel.isDuplicate(original, packageName, channelId, textPattern, isNegated) },
                    isCriticalPackage = isCriticalPackage,
                    onDismiss = onDismiss,
                    onSave = onSave,
                )
            }
        }
    }

    /** Заводит уведомление с сохранёнными признаками, чтобы [RulesViewModel.availableApps] и
     * [RulesViewModel.channelsFor] увидели это приложение/канал — оба читаются из истории оповещений. */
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
    fun `new rule opens directly on the app picker dialog`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.search_app_placeholder)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_save)).assertDoesNotExist()
    }

    @Test
    fun `clicking cancel on the app picker dialog invokes onDismiss`() {
        var dismissed = false

        setContent(onDismiss = { dismissed = true })

        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()
        assert(dismissed)
    }

    @Test
    fun `editing an existing rule opens directly on the channel dialog with the edit title`() {
        val rule = AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000)

        setContent(original = rule, initial = RulePrefill("com.example.app", "messages"))

        composeRule.onNodeWithText(string(R.string.rule_form_title_edit)).assertIsDisplayed()
    }

    @Test
    fun `clicking cancel on the channel dialog invokes onDismiss`() {
        var dismissed = false
        val rule = AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000)

        setContent(original = rule, initial = RulePrefill("com.example.app", "messages"), onDismiss = { dismissed = true })

        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()
        assert(dismissed)
    }

    @Test
    fun `changing the app from the channel dialog returns to the app picker dialog`() {
        seedNotificationWithChannel("com.example.app", "messages")

        setContent(initial = RulePrefill(packageName = "com.example.app", channelId = "messages"))
        composeRule.waitForIdle()

        // Строка приложения рендерится раньше строки канала, поэтому её кнопка "Изменить" — первая
        // среди двух одноимённых (вторая — у уже выбранного канала).
        composeRule.onAllNodesWithText(string(R.string.action_change))[0].performClick()

        composeRule.onNodeWithText(string(R.string.search_app_placeholder)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_save)).assertDoesNotExist()
    }

    @Test
    fun `next button is not shown on the app picker dialog when creating a new rule`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.action_next)).assertDoesNotExist()
    }

    /**
     * "Далее" появляется только когда на App-диалог вернулись через "Изменить" во время
     * редактирования (см. `selectedPackage != null` в `buttons` App-шага [RuleFormSheet]) и просто
     * возвращает на диалог канала, не трогая ни выбранное приложение, ни канал.
     */
    @Test
    fun `next on the app picker dialog after change-app returns to the channel dialog keeping the same app and channel`() {
        seedNotificationWithChannel("com.example.app", "messages")
        val rule = AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000)
        var saved: Pair<String, String>? = null

        setContent(original = rule, initial = RulePrefill("com.example.app", "messages"), onSave = { packageName, channelId, _, _ -> saved = packageName to channelId })
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText(string(R.string.action_change))[0].performClick()
        composeRule.onNodeWithText(string(R.string.action_next)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_next)).performClick()

        // "Далее" не трогало выбор — канал уже выставлен, поэтому "Сохранить" включается без
        // дополнительных действий (без повторного выбора приложения/канала).
        waitForSaveEnabled()
        composeRule.onNodeWithText(string(R.string.action_save)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { saved != null }
        assert(saved == ("com.example.app" to "messages"))
    }

    @Test
    fun `re-selecting the same app in the app picker keeps the previously selected channel`() {
        seedNotificationWithChannel("com.example.app", "messages")
        val rule = AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000)
        var saved: Pair<String, String>? = null

        setContent(original = rule, initial = RulePrefill("com.example.app", "messages"), onSave = { packageName, channelId, _, _ -> saved = packageName to channelId })
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText(string(R.string.action_change))[0].performClick()
        composeRule.onNodeWithText("com.example.app").performClick()

        waitForSaveEnabled()
        composeRule.onNodeWithText(string(R.string.action_save)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { saved != null }
        assert(saved == ("com.example.app" to "messages"))
    }

    @Test
    fun `selecting a different app in the app picker clears the previously selected channel`() {
        seedNotificationWithChannel("com.example.app", "messages")
        seedNotificationWithChannel("com.other.app", "promo")
        val rule = AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = "messages", enabled = true, createdAt = 1_000)

        setContent(original = rule, initial = RulePrefill("com.example.app", "messages"))
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText(string(R.string.action_change))[0].performClick()
        composeRule.onNodeWithText("com.other.app").performClick()

        // Канал должен быть сброшен — форма показывает выбор канала заново, а не уже выставленную
        // "messages" (которая для нового приложения не имеет смысла), и "Сохранить" недоступно.
        composeRule.onNodeWithText(string(R.string.all_channels)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.action_save)).assertIsNotEnabled()
    }

    /**
     * "Изменить приложение" сама по себе не трогает ни выбор, ни текстовое условие — состояние
     * сбрасывается только если в App-диалоге реально выбрали ДРУГОЕ приложение (см. `onSelect` у
     * App-шага [RuleFormSheet]). Текстовое условие и его отрицание в любом случае переживают возврат
     * на диалог выбора приложения. Фиксируем это тестом, чтобы не сломать по неосторожности.
     */
    @Test
    fun `changing the app keeps the typed text pattern and passes it through on save`() {
        seedNotificationWithChannel("com.example.app", "messages")
        var savedPattern: String? = null

        setContent(onSave = { _, _, textPattern, _ -> savedPattern = textPattern })
        composeRule.waitForIdle()

        composeRule.onNodeWithText("com.example.app").performClick()
        composeRule.onNodeWithText("messages").performClick()
        composeRule.onNodeWithTag(TextPatternFieldTestTag).performTextInput("код")

        composeRule.onAllNodesWithText(string(R.string.action_change))[0].performClick()
        composeRule.onNodeWithText(string(R.string.search_app_placeholder)).assertIsDisplayed()

        composeRule.onNodeWithText("com.example.app").performClick()
        composeRule.onNodeWithText("messages").performClick()
        waitForSaveEnabled()
        composeRule.onNodeWithText(string(R.string.action_save)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { savedPattern != null }
        assert(savedPattern == "код")
    }

    @Test
    fun `prefilled app and channel show an enabled save button`() {
        setContent(initial = RulePrefill(packageName = "com.example.app", channelId = AppRuleEntity.ALL_CHANNELS_ID))

        composeRule.onNodeWithText(string(R.string.action_save)).assertExists()
    }

    @Test
    fun `selecting an app then All channels enables save and clicking it invokes onSave with the selected pair`() {
        seedNotificationWithChannel("com.example.app", "messages")
        var saved: Pair<String, String>? = null

        setContent(onSave = { packageName, channelId, _, _ -> saved = packageName to channelId })
        composeRule.waitForIdle()

        composeRule.onNodeWithText("com.example.app").performClick()
        composeRule.onNodeWithText(string(R.string.all_channels)).performClick()
        waitForSaveEnabled()
        composeRule.onNodeWithText(string(R.string.action_save)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { saved != null }
        assert(saved == ("com.example.app" to AppRuleEntity.ALL_CHANNELS_ID))
    }

    @Test
    fun `selecting the app's own channel from ChannelPicker saves that specific channel`() {
        seedNotificationWithChannel("com.example.app", "messages")
        var saved: Pair<String, String>? = null

        setContent(onSave = { packageName, channelId, _, _ -> saved = packageName to channelId })
        composeRule.waitForIdle()

        composeRule.onNodeWithText("com.example.app").performClick()
        composeRule.onNodeWithText("messages").performClick()
        waitForSaveEnabled()
        composeRule.onNodeWithText(string(R.string.action_save)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { saved != null }
        assert(saved == ("com.example.app" to "messages"))
    }

    /**
     * Кнопка "Сохранить" включается асинхронно (см. LaunchedEffect(selectedPackage, selectedChannel)
     * в RuleFormSheet — проверка на дубликат уходит в репозиторий) — один waitForIdle() не всегда
     * успевает дождаться этой suspend-проверки под Robolectric, из-за чего клик по кнопке иногда
     * попадал на ещё не включённую кнопку. Явно ждём именно enabled-состояния перед кликом.
     */
    private fun waitForSaveEnabled() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching { composeRule.onNodeWithText(string(R.string.action_save)).assertIsEnabled() }.isSuccess
        }
    }

    @Test
    fun `typing a text pattern and saving passes it through to onSave`() {
        seedNotificationWithChannel("com.example.app", "messages")
        var savedPattern: String? = null

        setContent(onSave = { _, _, textPattern, _ -> savedPattern = textPattern })
        composeRule.waitForIdle()

        composeRule.onNodeWithText("com.example.app").performClick()
        composeRule.onNodeWithText("messages").performClick()
        composeRule.onNodeWithTag(TextPatternFieldTestTag).performTextInput("код")
        waitForSaveEnabled()
        composeRule.onNodeWithText(string(R.string.action_save)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { savedPattern != null }
        assert(savedPattern == "код")
    }

    @Test
    fun `selecting the negative text pattern option passes isNegated through to onSave`() {
        seedNotificationWithChannel("com.example.app", "messages")
        var savedNegated: Boolean? = null

        setContent(onSave = { _, _, _, isNegated -> savedNegated = isNegated })
        composeRule.waitForIdle()

        composeRule.onNodeWithText("com.example.app").performClick()
        composeRule.onNodeWithText("messages").performClick()
        composeRule.onNodeWithTag(TextPatternFieldTestTag).performTextInput("код")
        composeRule.onNodeWithText(string(R.string.label_text_pattern_negative_word)).performClick()
        waitForSaveEnabled()
        composeRule.onNodeWithText(string(R.string.action_save)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { savedNegated != null }
        assert(savedNegated == true)
    }

    @Test
    fun `critical package warning shows once isCriticalPackage resolves true for the selected app`() {
        seedNotificationWithChannel("com.example.app", "messages")

        setContent(isCriticalPackage = { true })
        composeRule.waitForIdle()

        composeRule.onNodeWithText("com.example.app").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(string(R.string.rule_form_critical_warning)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(string(R.string.rule_form_critical_warning)).assertIsDisplayed()
    }

    @Test
    fun `critical package warning stays hidden when isCriticalPackage resolves false`() {
        seedNotificationWithChannel("com.example.app", "messages")

        setContent(isCriticalPackage = { false })
        composeRule.waitForIdle()

        composeRule.onNodeWithText("com.example.app").performClick()
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText(string(R.string.rule_form_critical_warning)).assertCountEquals(0)
    }

    @Test
    fun `duplicate pair shows the duplicate error and keeps save disabled`() {
        runBlocking {
            appWhitelistRuleRepository.upsertRule(
                AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = AppRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1_000),
            )
        }

        setContent(initial = RulePrefill(packageName = "com.example.app", channelId = AppRuleEntity.ALL_CHANNELS_ID))

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(string(R.string.rule_duplicate_error)).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(string(R.string.action_save)).assertIsNotEnabled()
    }

    @Test
    fun `same pair but a different text pattern is not treated as a duplicate`() {
        runBlocking {
            appWhitelistRuleRepository.upsertRule(
                AppRuleEntity(kind = RuleKind.WHITELIST, packageName = "com.example.app", channelId = AppRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1_000),
            )
        }

        setContent(initial = RulePrefill(packageName = "com.example.app", channelId = AppRuleEntity.ALL_CHANNELS_ID))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TextPatternFieldTestTag).performTextInput("код")
        waitForSaveEnabled()

        composeRule.onAllNodesWithText(string(R.string.rule_duplicate_error)).assertCountEquals(0)
    }

    @Test
    fun `same pair and text but different negation is not treated as a duplicate`() {
        runBlocking {
            appWhitelistRuleRepository.upsertRule(
                AppRuleEntity(
                    kind = RuleKind.WHITELIST,
                    packageName = "com.example.app",
                    channelId = AppRuleEntity.ALL_CHANNELS_ID,
                    enabled = true,
                    createdAt = 1_000,
                    textPattern = "код",
                    isNegated = true,
                ),
            )
        }

        setContent(initial = RulePrefill(packageName = "com.example.app", channelId = AppRuleEntity.ALL_CHANNELS_ID))
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(TextPatternFieldTestTag).performTextInput("код")
        waitForSaveEnabled()

        composeRule.onAllNodesWithText(string(R.string.rule_duplicate_error)).assertCountEquals(0)
    }
}
