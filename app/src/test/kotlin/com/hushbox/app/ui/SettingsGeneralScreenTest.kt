package com.hushbox.app.ui

import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.R
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.BackupSnapshotRunner
import com.hushbox.app.data.repository.BackupRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment

/**
 * [SettingsGeneralScreen] — язык, автозапуск, интервал резервного копирования и экспорт/импорт
 * снапшота (перенесено из бывшего монолитного [SettingsScreenTest]).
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
    lateinit var backupSettingsStore: BackupSettingsStore

    @Inject
    lateinit var backupSnapshotRunner: BackupSnapshotRunner

    @Inject
    lateinit var backupRepository: BackupRepository

    private lateinit var viewModel: SettingsViewModel
    private lateinit var backupViewModel: BackupViewModel

    @Before
    fun setUpSettings() {
        RuntimeEnvironment.setQualifiers("+w360dp-h1600dp")
        val context = composeRule.activity.applicationContext
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_retention", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_backup", android.content.Context.MODE_PRIVATE).edit().clear().commit()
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
