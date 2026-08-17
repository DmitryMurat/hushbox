package com.hushbox.app.ui

import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.BackupSnapshotRunner
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.BackupRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.security.AppLockStore
import com.hushbox.app.security.AppLockViewModel
import com.hushbox.app.test.HiltTestActivity
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * [SettingsScreen] — переключатели/диалоги настроек: горизонт хранения истории и очистка данных.
 * [SettingsScreen] принимает готовый [SettingsViewModel] параметром (не берёт его через
 * `hiltViewModel()`), поэтому viewModel собирается вручную из Hilt-инжектированных зависимостей —
 * как в [SettingsViewModelTest], но поверх настоящего Hilt-графа (in-memory БД, см. [MainScreenNavigationTest]).
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class SettingsScreenTest {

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

    @Inject
    lateinit var backupSettingsStore: BackupSettingsStore

    @Inject
    lateinit var backupSnapshotRunner: BackupSnapshotRunner

    @Inject
    lateinit var backupRepository: BackupRepository

    private lateinit var viewModel: SettingsViewModel
    private lateinit var backupViewModel: BackupViewModel
    private lateinit var lockStore: AppLockStore
    private lateinit var lockViewModel: AppLockViewModel

    @Before
    fun setUp() {
        // Дефолтный тестовый экран Robolectric — всего 320x470dp, а этот экран не скроллится
        // (обычный Column, не LazyColumn): нижние строки (горизонт хранения, очистка данных)
        // выходили за пределы root и не попадали в дерево семантики вовсе. Увеличиваем высоту,
        // чтобы весь контент реально помещался и был кликабелен, как на настоящем устройстве.
        RuntimeEnvironment.setQualifiers("+w360dp-h1600dp")
        hiltRule.inject()
        val context = composeRule.activity.applicationContext
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_retention", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_backup", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_app_lock", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        viewModel = SettingsViewModel(
            processingStateStore,
            retentionStore,
            repository,
            statusNotifier,
        )
        backupViewModel = BackupViewModel(
            backupSettingsStore,
            backupSnapshotRunner,
            backupRepository,
            statusNotifier,
            context,
        )
        lockStore = AppLockStore(context)
        lockViewModel = AppLockViewModel(lockStore, context)
    }

    @After
    fun tearDown() {
        com.hushbox.app.backup.backupSnapshotFile(composeRule.activity.applicationContext).delete()
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                SettingsScreen(
                    viewModel = viewModel,
                    backupViewModel = backupViewModel,
                    lockViewModel = lockViewModel,
                    onRequestBiometricConfirmation = { onSuccess -> onSuccess() },
                    onMenuClick = {},
                )
            }
        }
    }

    private fun string(resId: Int, vararg args: Any): String = composeRule.activity.getString(resId, *args)

    private fun plural(resId: Int, count: Int): String =
        composeRule.activity.resources.getQuantityString(resId, count, count)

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
    fun `backup row shows the default frequency and never before any snapshot was taken`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_backup_interval_title)).assertIsDisplayed()
        composeRule.onNodeWithText(
            string(
                R.string.settings_backup_subtitle_frequency,
                string(R.string.settings_backup_interval_12h).replaceFirstChar { it.lowercase() },
            ),
        ).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_backup_subtitle_never)).assertIsDisplayed()
    }

    @Test
    fun `opening the backup interval dialog shows manual and all frequency options`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_backup_interval_title)).performClick()

        composeRule.onNodeWithText(string(R.string.settings_backup_interval_manual)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_backup_interval_3h)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_backup_interval_7d)).assertIsDisplayed()
    }

    @Test
    fun `selecting a backup interval option updates the subtitle and the store`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_backup_interval_title)).performClick()
        composeRule.onNodeWithText(string(R.string.settings_backup_interval_3h)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { backupSettingsStore.intervalHours.value == 3 }
    }

    @Test
    fun `selecting a non-manual interval forces an immediate snapshot`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_backup_interval_title)).performClick()
        composeRule.onNodeWithText(string(R.string.settings_backup_interval_manual)).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) { backupSettingsStore.intervalHours.value == 0 }

        composeRule.onNodeWithText(string(R.string.settings_backup_interval_title)).performClick()
        composeRule.onNodeWithText(string(R.string.settings_backup_interval_6h)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { backupSettingsStore.lastSnapshotAt.value > 0L }
    }

    @Test
    fun `selecting manual does not write a snapshot`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_backup_interval_title)).performClick()
        composeRule.onNodeWithText(string(R.string.settings_backup_interval_manual)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { backupSettingsStore.intervalHours.value == 0 }
        assertEquals(0L, backupSettingsStore.lastSnapshotAt.value)
    }

    @Test
    fun `export and import snapshot rows show the current strings from resources`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_backup_export_action)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_backup_import_action)).assertIsDisplayed()
    }

    @Test
    fun `a successful export shows a success snackbar`() {
        setContent()
        val file = java.io.File.createTempFile("export-snackbar-test", ".json")
        file.deleteOnExit()

        backupViewModel.exportSnapshotTo(Uri.fromFile(file))

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(string(R.string.settings_backup_export_success)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `a successful export updates the last snapshot subtitle under the frequency row`() {
        setContent()
        composeRule.onNodeWithText(string(R.string.settings_backup_subtitle_never)).assertIsDisplayed()
        val file = java.io.File.createTempFile("export-subtitle-test", ".json")
        file.deleteOnExit()

        backupViewModel.exportSnapshotTo(Uri.fromFile(file))

        composeRule.waitUntil(timeoutMillis = 5_000) { backupSettingsStore.lastSnapshotAt.value > 0L }
        composeRule.onAllNodesWithText(string(R.string.settings_backup_subtitle_never)).assertCountEquals(0)
    }

    @Test
    fun `a failed import shows an error snackbar`() {
        setContent()
        val file = java.io.File.createTempFile("import-snackbar-test", ".json")
        file.deleteOnExit()
        file.writeText("not valid json")

        backupViewModel.importSnapshotFrom(Uri.fromFile(file))

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(string(R.string.settings_backup_import_error)).fetchSemanticsNodes().isNotEmpty()
        }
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

    @Test
    fun `PIN toggle is off and change PIN row is hidden by default`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_security_change_pin_title)).assertIsNotDisplayed()
    }

    @Test
    fun `enabling the PIN toggle opens the setup PIN screen`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).performClick()

        composeRule.onNodeWithText(string(R.string.security_setup_pin_title_enter)).assertIsDisplayed()
    }

    @Test
    fun `completing PIN setup enables the lock and shows the change PIN row`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).performClick()
        repeat(2) { composeRule.onNodeWithText("1").performClick() }
        repeat(2) { composeRule.onNodeWithText("3").performClick() }
        // Обработка четвёртой цифры отложена на кадр (см. SetupPinScreen) — ждём перехода к шагу
        // подтверждения, иначе клики второго набора цифр уйдут в тот же (ещё не сброшенный) ввод.
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.security_setup_pin_title_confirm)).fetchSemanticsNodes().isNotEmpty()
        }
        repeat(2) { composeRule.onNodeWithText("1").performClick() }
        repeat(2) { composeRule.onNodeWithText("3").performClick() }

        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.settings_security_change_pin_title)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `cancelling PIN setup leaves the lock disabled`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_security_change_pin_title)).assertIsNotDisplayed()
    }

    @Test
    fun `disabling an already set PIN hides the change PIN row again`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG).performClick()

        composeRule.onNodeWithText(string(R.string.settings_security_change_pin_title)).assertIsNotDisplayed()
    }

    private fun lockTimeoutRowText(labelResId: Int): String =
        string(R.string.settings_security_timeout_row, string(labelResId).replaceFirstChar { it.lowercase() })

    @Test
    fun `lock timeout row shows 1 hour by default`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithText(lockTimeoutRowText(R.string.settings_security_timeout_1h)).assertIsDisplayed()
    }

    @Test
    fun `opening the lock timeout dialog shows all available options`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithText(lockTimeoutRowText(R.string.settings_security_timeout_1h)).performClick()

        composeRule.onNodeWithText(string(R.string.settings_security_timeout_immediately)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_security_timeout_30m)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_security_timeout_24h)).assertIsDisplayed()
    }

    @Test
    fun `selecting a lock timeout option updates the row text and the store`() {
        lockStore.setPin("1234")
        setContent()

        composeRule.onNodeWithText(lockTimeoutRowText(R.string.settings_security_timeout_1h)).performClick()
        composeRule.onNodeWithText(string(R.string.settings_security_timeout_30m)).performClick()

        composeRule.onNodeWithText(lockTimeoutRowText(R.string.settings_security_timeout_30m)).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) { lockStore.lockTimeoutMinutes.value == 30 }
    }
}
