package com.hushbox.app.ui

import android.app.Activity
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.hushbox.app.R
import com.hushbox.app.backup.BACKUP_INTERVAL_HOURS_OPTIONS
import com.hushbox.app.backup.crypto.BackupCrypto
import com.hushbox.app.notification.LANGUAGE_EN
import com.hushbox.app.notification.LANGUAGE_RU
import com.hushbox.app.notification.THEME_DARK
import com.hushbox.app.notification.THEME_LIGHT
import com.hushbox.app.notification.THEME_SYSTEM

internal fun languageLabelRes(language: String): Int = when (language) {
    LANGUAGE_RU -> R.string.language_russian
    else -> R.string.language_english
}

internal fun themeLabelRes(theme: String): Int = when (theme) {
    THEME_LIGHT -> R.string.theme_light
    THEME_DARK -> R.string.theme_dark
    else -> R.string.theme_system
}

internal fun backupIntervalLabelRes(hours: Int): Int = when (hours) {
    3 -> R.string.settings_backup_interval_3h
    6 -> R.string.settings_backup_interval_6h
    12 -> R.string.settings_backup_interval_12h
    24 -> R.string.settings_backup_interval_1d
    72 -> R.string.settings_backup_interval_3d
    else -> R.string.settings_backup_interval_7d
}

/** Действие, ради которого показывается [SetupPinScreen] с кодом резервного копирования —
 *  включение тумблера «Резервная копия» или ручное сохранение, когда код ещё не задан. */
private enum class PendingBackupCodeSetup { ENABLE_TOGGLE, EXPORT }

/** Тег переключателя «Резервная копия» — используется в UI-тестах. */
const val SETTINGS_BACKUP_ENABLED_SWITCH_TEST_TAG = "settings_backup_enabled_switch"

/** Экран «Настройки → Общие» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.SettingsGeneral]):
 * язык приложения, автозапуск, диплинк на автозапуск производителя, резервное копирование
 * (тумблер + частота, зашифрованные кодом) и экспорт/импорт снапшота в файл. */
@Composable
fun SettingsGeneralScreen(
    viewModel: SettingsViewModel,
    backupViewModel: BackupViewModel,
    onBackClick: () -> Unit,
) {
    val autostartEnabled by viewModel.autostartEnabled.collectAsState()
    val appLanguage by viewModel.appLanguage.collectAsState()
    val appTheme by viewModel.appTheme.collectAsState()
    val backupEnabled by backupViewModel.backupEnabled.collectAsState()
    val backupIntervalHours by backupViewModel.backupIntervalHours.collectAsState()
    val lastSnapshotAt by backupViewModel.lastSnapshotAt.collectAsState()
    val exportState by backupViewModel.exportState.collectAsState()
    val importState by backupViewModel.importState.collectAsState()
    val importStep by backupViewModel.importStep.collectAsState()
    val context = LocalContext.current
    val activity = context as? Activity
    val manufacturerAutostartTarget = remember { ManufacturerAutostart.resolve(context) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showBackupFrequencyDialog by remember { mutableStateOf(false) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var pendingBackupCodeSetup by remember { mutableStateOf<PendingBackupCodeSetup?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val exportSuccessMessage = stringResource(R.string.settings_backup_export_success)
    val exportErrorMessage = stringResource(R.string.settings_backup_export_error)
    val importSuccessMessage = stringResource(R.string.settings_backup_import_success)
    val importErrorMessage = stringResource(R.string.settings_backup_import_error)

    val exportSnapshotLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { backupViewModel.exportSnapshotTo(it) }
    }
    val importSnapshotLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingImportUri = uri
    }

    fun launchExport() {
        val fileName = "hushbox-backup-${DateFormat.format("yyyyMMdd-HHmmss", System.currentTimeMillis())}.json"
        exportSnapshotLauncher.launch(fileName)
    }

    LaunchedEffect(exportState) {
        // reset*State() — в finally, а не сразу перед/после runTimedSnackbar: LaunchedEffect
        // привязан к тому же exportState, который сбрасывает reset*State(), так что вызов ДО
        // runTimedSnackbar обрывает эту же корутину сменой ключа раньше, чем снэкбар успевает
        // показаться. finally гарантирует сброс и при обычном завершении, и если пользователь
        // уйдёт с вкладки раньше, чем снэкбар закроется (тогда корутина отменяется, но finally
        // всё равно выполняется, т.к. resetExportState() не suspend-вызов) — без этого при
        // следующем открытии вкладки снэкбар показался бы снова.
        when (exportState) {
            AsyncOpState.SUCCESS -> {
                try {
                    runTimedSnackbar(snackbarHostState, context, exportSuccessMessage)
                } finally {
                    backupViewModel.resetExportState()
                }
            }
            AsyncOpState.ERROR -> {
                try {
                    runTimedSnackbar(snackbarHostState, context, exportErrorMessage)
                } finally {
                    backupViewModel.resetExportState()
                }
            }
            AsyncOpState.IDLE, AsyncOpState.IN_PROGRESS -> Unit
        }
    }
    LaunchedEffect(importState) {
        when (importState) {
            AsyncOpState.SUCCESS -> {
                try {
                    runTimedSnackbar(snackbarHostState, context, importSuccessMessage)
                } finally {
                    backupViewModel.resetImportState()
                }
            }
            AsyncOpState.ERROR -> {
                try {
                    runTimedSnackbar(snackbarHostState, context, importErrorMessage)
                } finally {
                    backupViewModel.resetImportState()
                }
            }
            AsyncOpState.IDLE, AsyncOpState.IN_PROGRESS -> Unit
        }
    }

    pendingBackupCodeSetup?.let { purpose ->
        SetupPinScreen(
            onPinConfirmed = { code ->
                backupViewModel.setBackupCode(code)
                when (purpose) {
                    PendingBackupCodeSetup.ENABLE_TOGGLE -> backupViewModel.setBackupEnabled(true)
                    PendingBackupCodeSetup.EXPORT -> launchExport()
                }
                pendingBackupCodeSetup = null
            },
            onCancel = { pendingBackupCodeSetup = null },
            pinLength = BackupCrypto.BACKUP_CODE_LENGTH,
            titleEnter = stringResource(R.string.settings_backup_code_setup_title_enter),
            titleConfirm = stringResource(R.string.settings_backup_code_setup_title_confirm),
            mismatchText = stringResource(R.string.settings_backup_code_setup_mismatch),
        )
        return
    }

    (importStep as? BackupImportStep.NeedsCode)?.let { step ->
        VerifyPinScreen(
            title = stringResource(R.string.settings_backup_code_verify_title),
            verifyPin = { code -> backupViewModel.verifyAndImport(step.bytes, code) },
            onVerified = {},
            onCancel = { backupViewModel.cancelImport() },
            pinLength = BackupCrypto.BACKUP_CODE_LENGTH,
            wrongCodeText = stringResource(R.string.settings_backup_code_wrong),
        )
        return
    }

    ScreenScaffold(
        title = stringResource(R.string.settings_general_title),
        onMenuClick = onBackClick,
        showBackArrow = true,
        snackbarHost = { HushboxSnackbarHost(snackbarHostState) },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            GeneralSettingsSection(
                appLanguage = appLanguage,
                appTheme = appTheme,
                autostartEnabled = autostartEnabled,
                manufacturerAutostartTarget = manufacturerAutostartTarget,
                onLanguageClick = { showLanguageDialog = true },
                onThemeClick = { showThemeDialog = true },
                onAutostartChange = { viewModel.setAutostartEnabled(it) },
                onManufacturerAutostartClick = {
                    manufacturerAutostartTarget?.let { ManufacturerAutostart.launch(context, it.intent) }
                },
            )
            BackupSettingsSection(
                backupEnabled = backupEnabled,
                backupIntervalHours = backupIntervalHours,
                lastSnapshotAt = lastSnapshotAt,
                onBackupToggle = { enable ->
                    if (enable) {
                        pendingBackupCodeSetup = PendingBackupCodeSetup.ENABLE_TOGGLE
                    } else {
                        backupViewModel.setBackupEnabled(false)
                    }
                },
                onFrequencyClick = { showBackupFrequencyDialog = true },
                onExportClick = {
                    if (backupViewModel.isBackupCodeSet()) {
                        launchExport()
                    } else {
                        pendingBackupCodeSetup = PendingBackupCodeSetup.EXPORT
                    }
                },
                onImportClick = { importSnapshotLauncher.launch(arrayOf("application/json")) },
            )
        }
    }

    if (showLanguageDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_language_title),
            options = listOf(LANGUAGE_EN, LANGUAGE_RU),
            selectedOption = appLanguage,
            label = { stringResource(languageLabelRes(it)) },
            onDismiss = { showLanguageDialog = false },
            onSelect = { language ->
                showLanguageDialog = false
                if (language != appLanguage) {
                    viewModel.setAppLanguage(language)
                    if (shouldManuallyRecreateForLanguageChange(Build.VERSION.SDK_INT)) {
                        activity?.recreate()
                    }
                }
            },
        )
    }

    if (showThemeDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_theme_title),
            options = listOf(THEME_SYSTEM, THEME_LIGHT, THEME_DARK),
            selectedOption = appTheme,
            label = { stringResource(themeLabelRes(it)) },
            onDismiss = { showThemeDialog = false },
            onSelect = { theme ->
                showThemeDialog = false
                if (theme != appTheme) viewModel.setAppTheme(theme)
            },
        )
    }

    if (showBackupFrequencyDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_backup_frequency_title),
            options = BACKUP_INTERVAL_HOURS_OPTIONS,
            selectedOption = backupIntervalHours,
            label = { stringResource(backupIntervalLabelRes(it)) },
            onDismiss = { showBackupFrequencyDialog = false },
            onSelect = { hours ->
                showBackupFrequencyDialog = false
                if (hours != backupIntervalHours) backupViewModel.setBackupIntervalHours(hours)
            },
        )
    }

    pendingImportUri?.let { uri ->
        ImportBackupConfirmDialog(
            onConfirm = {
                backupViewModel.beginImport(uri)
                pendingImportUri = null
            },
            onDismiss = { pendingImportUri = null },
        )
    }
}

/** На API 33+ система сама асинхронно пересоздаёт Activity при смене
 * LocaleManager.applicationLocales (см. [com.hushbox.app.notification.ProcessingStateStore.setAppLanguage]).
 * Дублирующий ручной recreate() на этих версиях создавал гонку двух пересозданий подряд, из-за
 * которой навигационный back stack не успевал восстановиться и пользователя выбрасывало на
 * стартовый экран вместо экрана настроек. На более старых версиях системного recreate нет, и
 * ручной вызов по-прежнему нужен. */
internal fun shouldManuallyRecreateForLanguageChange(sdkInt: Int): Boolean =
    sdkInt < Build.VERSION_CODES.TIRAMISU
