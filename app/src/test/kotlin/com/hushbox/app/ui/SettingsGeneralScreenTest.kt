package com.hushbox.app.ui

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.resetHushboxRetentionStorage
import com.hushbox.app.data.local.resetHushboxBackupStorage
import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.backup.BackupCodeStore
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.FakeBackupCodeStore
import com.hushbox.app.backup.BackupSnapshotRunner
import com.hushbox.app.backup.crypto.BackupCrypto
import com.hushbox.app.data.repository.BackupRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.HideDecisionCache
import com.hushbox.app.notification.HideDecisionCacheInvalidator
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.QuietModeStateStore
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment

/**
 * [SettingsGeneralScreen] — язык, автозапуск, резервное копирование (тумблер + частота + код) и
 * экспорт/импорт снапшота (перенесено из бывшего монолитного [SettingsScreenTest]).
 */
@HiltAndroidTest
class SettingsGeneralScreenTest : HiltComposeScreenTest() {

    @Inject
    lateinit var processingStateStore: ProcessingStateStore

    @Inject
    lateinit var retentionStore: RetentionStore

    @Inject
    lateinit var repository: NotificationRepository

    @Inject
    lateinit var statusNotifier: HushboxStatusNotifier

    @Inject
    lateinit var quietModeStateStore: QuietModeStateStore

    @Inject
    lateinit var backupSettingsStore: BackupSettingsStore

    @Inject
    lateinit var backupRepository: BackupRepository

    private lateinit var backupCodeStore: BackupCodeStore
    private lateinit var viewModel: SettingsViewModel
    private lateinit var backupViewModel: BackupViewModel

    @Before
    fun setUpSettings() {
        RuntimeEnvironment.setQualifiers("+w360dp-h1600dp")
        val context = composeRule.activity.applicationContext
        context.resetHushboxSettingsStorage(processingStateStore = processingStateStore)
        context.resetHushboxRetentionStorage(retentionStore = retentionStore)
        context.resetHushboxBackupStorage(backupSettingsStore = backupSettingsStore)
        context.getSharedPreferences("hushbox_backup_code_store", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        viewModel = SettingsViewModel(
            processingStateStore,
            quietModeStateStore,
            retentionStore,
            repository,
            statusNotifier,
            HideDecisionCacheInvalidator.forTests(HideDecisionCache()),
        )
        backupCodeStore = FakeBackupCodeStore(context)
        // Не через Hilt: реальный DI-граф собрал бы настоящий BackupCodeStore (Keystore), а
        // Robolectric не умеет шаддить провайдер AndroidKeyStore — см. докстринг BackupCodeStore.
        val backupSnapshotRunner = BackupSnapshotRunner(backupRepository, backupSettingsStore, backupCodeStore, context, CoroutineScope(SupervisorJob()))
        backupViewModel = BackupViewModel(
            backupSettingsStore,
            backupCodeStore,
            backupSnapshotRunner,
            backupRepository,
            statusNotifier,
            context,
        )
    }

    @After
    fun tearDown() {
        com.hushbox.app.backup.backupSnapshotFile(composeRule.activity.applicationContext).delete()
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                SettingsGeneralScreen(
                    viewModel = viewModel,
                    backupViewModel = backupViewModel,
                    onBackClick = {},
                )
            }
        }
    }

    private fun enterCode(code: String) {
        code.forEach { digit -> composeRule.onNodeWithText(digit.toString()).performClick() }
    }

    private fun setUpBackupCode(code: String = "12345678") {
        composeRule.onNodeWithTag(SETTINGS_BACKUP_ENABLED_SWITCH_TEST_TAG).performClick()
        enterCode(code)
        composeRule.waitUntil(timeoutMillis = 2_000) {
            composeRule.onAllNodesWithText(string(R.string.settings_backup_code_setup_title_confirm)).fetchSemanticsNodes().isNotEmpty()
        }
        enterCode(code)
        composeRule.waitUntil(timeoutMillis = 5_000) { backupCodeStore.isCodeSet() }
    }

    @Test
    fun `backup toggle is off and frequency row is disabled by default`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_BACKUP_ENABLED_SWITCH_TEST_TAG).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_backup_frequency_title)).assertIsDisplayed()

        composeRule.onNodeWithText(string(R.string.settings_backup_frequency_title)).performClick()

        composeRule.onAllNodesWithText(string(R.string.settings_backup_interval_3h)).assertCountEquals(0)
    }

    @Test
    fun `last snapshot subtitle is shown under the toggle, not under the frequency row`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_backup_subtitle_never)).assertIsDisplayed()

        setUpBackupCode()

        composeRule.waitUntil(timeoutMillis = 5_000) { backupSettingsStore.lastSnapshotAt.value > 0L }
        composeRule.onAllNodesWithText(string(R.string.settings_backup_subtitle_never)).assertCountEquals(0)
    }

    @Test
    fun `enabling the backup toggle opens the backup code setup screen`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_BACKUP_ENABLED_SWITCH_TEST_TAG).performClick()

        composeRule.onNodeWithText(string(R.string.settings_backup_code_setup_title_enter)).assertIsDisplayed()
    }

    @Test
    fun `cancelling backup code setup leaves the toggle disabled`() {
        setContent()

        composeRule.onNodeWithTag(SETTINGS_BACKUP_ENABLED_SWITCH_TEST_TAG).performClick()
        composeRule.onNodeWithText(string(R.string.action_cancel)).performClick()

        composeRule.onNodeWithText(string(R.string.settings_backup_frequency_title)).assertIsDisplayed()
        assertEquals(false, backupSettingsStore.backupEnabled.value)
    }

    @Test
    fun `completing backup code setup enables the toggle, shows the default frequency and writes a snapshot`() {
        setContent()

        setUpBackupCode()

        composeRule.onNodeWithText(
            string(
                R.string.settings_backup_subtitle_frequency,
                string(R.string.settings_backup_interval_12h).replaceFirstChar { it.lowercase() },
            ),
        ).assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) { backupSettingsStore.lastSnapshotAt.value > 0L }
    }

    @Test
    fun `disabling the backup toggle does not ask for the code`() {
        setContent()
        setUpBackupCode()

        composeRule.onNodeWithTag(SETTINGS_BACKUP_ENABLED_SWITCH_TEST_TAG).performClick()

        composeRule.onNodeWithText(string(R.string.settings_backup_code_setup_title_enter)).assertIsNotDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) { !backupSettingsStore.backupEnabled.value }
        composeRule.onNodeWithText(string(R.string.settings_backup_frequency_title)).assertIsDisplayed()

        composeRule.onNodeWithText(string(R.string.settings_backup_frequency_title)).performClick()
        composeRule.onAllNodesWithText(string(R.string.settings_backup_interval_3h)).assertCountEquals(0)
    }

    @Test
    fun `opening the backup frequency dialog shows all frequency options without manual`() {
        setContent()
        setUpBackupCode()

        composeRule.onNodeWithText(string(R.string.settings_backup_frequency_title)).performClick()

        composeRule.onNodeWithText(string(R.string.settings_backup_interval_3h)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_backup_interval_7d)).assertIsDisplayed()
    }

    @Test
    fun `selecting a backup frequency option updates the subtitle and the store`() {
        setContent()
        setUpBackupCode()

        composeRule.onNodeWithText(string(R.string.settings_backup_frequency_title)).performClick()
        composeRule.onNodeWithText(string(R.string.settings_backup_interval_3h)).performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) { backupSettingsStore.intervalHours.value == 3 }
    }

    @Test
    fun `save settings to file section header and export-import rows are shown`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_backup_file_section_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_backup_export_action)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.settings_backup_import_action)).assertIsDisplayed()
    }

    @Test
    fun `tapping Save without a backup code opens the code setup screen instead of exporting`() {
        setContent()

        composeRule.onNodeWithText(string(R.string.settings_backup_export_action)).performClick()

        composeRule.onNodeWithText(string(R.string.settings_backup_code_setup_title_enter)).assertIsDisplayed()
    }

    @Test
    fun `a successful export shows a success snackbar`() {
        setContent()
        runBlocking { backupCodeStore.setCode("12345678") }

        val file = java.io.File.createTempFile("export-snackbar-test", ".json")
        file.deleteOnExit()
        backupViewModel.exportSnapshotTo(Uri.fromFile(file))

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(string(R.string.settings_backup_export_success)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `a failed import of invalid JSON shows an error snackbar`() {
        setContent()
        val file = java.io.File.createTempFile("import-snackbar-test", ".json")
        file.deleteOnExit()
        file.writeText("not valid json")

        backupViewModel.beginImport(Uri.fromFile(file))

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(string(R.string.settings_backup_import_error)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `importing an encrypted file asks for the code and applies it once entered correctly`() {
        setContent()
        val code = "87654321"
        val salt = BackupCrypto.generateSalt()
        val snapshot = runBlocking { backupRepository.buildSnapshot(1L) }
        val plaintext = com.hushbox.app.backup.BackupSnapshotSerializer.toJson(snapshot).toByteArray(Charsets.UTF_8)
        val file = java.io.File.createTempFile("import-encrypted-test", ".json")
        file.deleteOnExit()
        file.writeBytes(BackupCrypto.encrypt(plaintext, BackupCrypto.deriveKey(code, salt), salt))

        backupViewModel.beginImport(Uri.fromFile(file))

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(string(R.string.settings_backup_code_verify_title)).fetchSemanticsNodes().isNotEmpty()
        }
        enterCode(code)

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(string(R.string.settings_backup_code_verify_title)).fetchSemanticsNodes().isEmpty()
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
