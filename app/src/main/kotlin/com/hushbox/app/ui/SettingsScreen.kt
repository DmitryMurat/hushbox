package com.hushbox.app.ui

import android.app.Activity
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.backup.BACKUP_INTERVAL_HOURS_OPTIONS
import com.hushbox.app.backup.BACKUP_INTERVAL_MANUAL
import com.hushbox.app.notification.LANGUAGE_EN
import com.hushbox.app.notification.LANGUAGE_RU
import com.hushbox.app.notification.RETENTION_DAYS_OPTIONS
import com.hushbox.app.security.AppLockViewModel
import com.hushbox.app.security.LOCK_TIMEOUT_OPTIONS_MINUTES

private fun backupIntervalLabelRes(hours: Int): Int = when (hours) {
    BACKUP_INTERVAL_MANUAL -> R.string.settings_backup_interval_manual
    3 -> R.string.settings_backup_interval_3h
    6 -> R.string.settings_backup_interval_6h
    12 -> R.string.settings_backup_interval_12h
    24 -> R.string.settings_backup_interval_1d
    72 -> R.string.settings_backup_interval_3d
    else -> R.string.settings_backup_interval_7d
}

private fun lockTimeoutLabelRes(minutes: Int): Int = when (minutes) {
    0 -> R.string.settings_security_timeout_immediately
    30 -> R.string.settings_security_timeout_30m
    60 -> R.string.settings_security_timeout_1h
    180 -> R.string.settings_security_timeout_3h
    360 -> R.string.settings_security_timeout_6h
    720 -> R.string.settings_security_timeout_12h
    else -> R.string.settings_security_timeout_24h
}

/** Тег переключателя «Видимость прочитанных» — используется в UI-тестах. */
const val SETTINGS_SHOW_READ_SWITCH_TEST_TAG = "settings_show_read_switch"

/** Тег переключателя «Обработка правил» — используется в UI-тестах. */
const val SETTINGS_PROCESS_RULES_SWITCH_TEST_TAG = "settings_process_rules_switch"

/** Тег переключателя «PIN-код» — используется в UI-тестах. */
const val SETTINGS_PIN_LOCK_SWITCH_TEST_TAG = "settings_pin_lock_switch"

/** Тег переключателя «Вход по отпечатку» — используется в UI-тестах. */
const val SETTINGS_BIOMETRIC_SWITCH_TEST_TAG = "settings_biometric_switch"

/** Экран «Настройки» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.Settings]). */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    backupViewModel: BackupViewModel,
    lockViewModel: AppLockViewModel,
    onRequestBiometricConfirmation: (onSuccess: () -> Unit) -> Unit,
    onMenuClick: () -> Unit,
) {
    val lockEnabled by lockViewModel.lockEnabled.collectAsState()
    val biometricEnabled by lockViewModel.biometricEnabled.collectAsState()
    val lockTimeoutMinutes by lockViewModel.lockTimeoutMinutes.collectAsState()
    val biometricAvailable = remember { lockViewModel.isBiometricAvailable() }
    var showSetupPin by remember { mutableStateOf(false) }
    var showLockTimeoutDialog by remember { mutableStateOf(false) }

    if (showSetupPin) {
        SetupPinScreen(
            onPinConfirmed = { pin ->
                lockViewModel.setPin(pin)
                showSetupPin = false
            },
            onCancel = { showSetupPin = false },
        )
        return
    }

    val autostartEnabled by viewModel.autostartEnabled.collectAsState()
    val showReadNotifications by viewModel.showReadNotifications.collectAsState()
    val processRuleNotifications by viewModel.processRuleNotifications.collectAsState()
    val appLanguage by viewModel.appLanguage.collectAsState()
    val retentionDays by viewModel.retentionDays.collectAsState()
    val backupIntervalHours by backupViewModel.backupIntervalHours.collectAsState()
    val lastSnapshotAt by backupViewModel.lastSnapshotAt.collectAsState()
    val exportState by backupViewModel.exportState.collectAsState()
    val importState by backupViewModel.importState.collectAsState()
    val context = LocalContext.current
    val activity = context as? Activity
    val manufacturerAutostartTarget = remember { ManufacturerAutostart.resolve(context) }
    var showClearDataConfirm by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showRetentionDialog by remember { mutableStateOf(false) }
    var showBackupIntervalDialog by remember { mutableStateOf(false) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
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

    LaunchedEffect(exportState) {
        when (exportState) {
            BackupTransferState.SUCCESS -> {
                runTimedSnackbar(snackbarHostState, context, exportSuccessMessage)
                backupViewModel.resetExportState()
            }
            BackupTransferState.ERROR -> {
                runTimedSnackbar(snackbarHostState, context, exportErrorMessage)
                backupViewModel.resetExportState()
            }
            BackupTransferState.IDLE -> Unit
        }
    }
    LaunchedEffect(importState) {
        when (importState) {
            BackupTransferState.SUCCESS -> {
                runTimedSnackbar(snackbarHostState, context, importSuccessMessage)
                backupViewModel.resetImportState()
            }
            BackupTransferState.ERROR -> {
                runTimedSnackbar(snackbarHostState, context, importErrorMessage)
                backupViewModel.resetImportState()
            }
            BackupTransferState.IDLE -> Unit
        }
    }

    ScreenScaffold(
        title = stringResource(R.string.screen_settings),
        onMenuClick = onMenuClick,
        snackbarHost = { HushboxSnackbarHost(snackbarHostState) },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showLanguageDialog = true }
                    .padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_language_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = if (appLanguage == LANGUAGE_RU) {
                        stringResource(R.string.language_russian)
                    } else {
                        stringResource(R.string.language_english)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_autostart_title),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.settings_autostart_description),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Switch(
                    checked = autostartEnabled,
                    onCheckedChange = { viewModel.setAutostartEnabled(it) },
                )
            }
            // Не путать с тумблером выше: тот включает/выключает собственный BootCompletedReceiver
            // приложения (запуск обработки после перезагрузки), а этот пункт — диплинк на системный
            // экран автозапуска/энергосбережения конкретного производителя устройства (см.
            // ManufacturerAutostart), который часть OEM-прошивок требует настроить отдельно.
            if (manufacturerAutostartTarget != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { ManufacturerAutostart.launch(context, manufacturerAutostartTarget.intent) }
                        .padding(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_battery_optimization_title),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.settings_battery_optimization_description),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_show_read_title),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.settings_show_read_description),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Switch(
                    checked = showReadNotifications,
                    onCheckedChange = { viewModel.setShowReadNotifications(it) },
                    modifier = Modifier.testTag(SETTINGS_SHOW_READ_SWITCH_TEST_TAG),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_process_rules_title),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.settings_process_rules_description),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Switch(
                    checked = processRuleNotifications,
                    onCheckedChange = { viewModel.setProcessRuleNotifications(it) },
                    modifier = Modifier.testTag(SETTINGS_PROCESS_RULES_SWITCH_TEST_TAG),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showRetentionDialog = true }
                    .padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_retention_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = pluralStringResource(R.plurals.settings_retention_subtitle, retentionDays, retentionDays),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showBackupIntervalDialog = true }
                    .padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_backup_interval_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(
                        R.string.settings_backup_subtitle_frequency,
                        stringResource(backupIntervalLabelRes(backupIntervalHours)).replaceFirstChar { it.lowercase() },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Text(
                    text = if (lastSnapshotAt == 0L) {
                        stringResource(R.string.settings_backup_subtitle_never)
                    } else {
                        stringResource(
                            R.string.settings_backup_subtitle_at,
                            DateFormat.format("dd.MM.yyyy HH:mm", lastSnapshotAt),
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        val fileName = "hushbox-backup-${DateFormat.format("yyyyMMdd-HHmmss", System.currentTimeMillis())}.json"
                        exportSnapshotLauncher.launch(fileName)
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.settings_backup_export_action))
                }
                OutlinedButton(
                    onClick = { importSnapshotLauncher.launch(arrayOf("application/json")) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.settings_backup_import_action))
                }
            }
            Text(
                text = stringResource(R.string.settings_security_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_security_pin_title),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.settings_security_pin_description),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Switch(
                    checked = lockEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled) showSetupPin = true else lockViewModel.disableLock()
                    },
                    modifier = Modifier.testTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG),
                )
            }
            if (lockEnabled) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showSetupPin = true }
                        .padding(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_security_change_pin_title),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                if (biometricAvailable) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 16.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_security_biometric_title),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = stringResource(R.string.settings_security_biometric_description),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        Switch(
                            checked = biometricEnabled,
                            onCheckedChange = { checked ->
                                // Включение подтверждаем реальным сканированием отпечатка (см.
                                // MainActivity.showBiometricPrompt) — выключение не требует
                                // подтверждения, это просто отказ от уже настроенной возможности.
                                if (checked) {
                                    onRequestBiometricConfirmation { lockViewModel.setBiometricEnabled(true) }
                                } else {
                                    lockViewModel.setBiometricEnabled(false)
                                }
                            },
                            modifier = Modifier.testTag(SETTINGS_BIOMETRIC_SWITCH_TEST_TAG),
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showLockTimeoutDialog = true }
                        .padding(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.settings_security_app_lock_title),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_security_timeout_row,
                            stringResource(lockTimeoutLabelRes(lockTimeoutMinutes)).replaceFirstChar { it.lowercase() },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showClearDataConfirm = true }
                    .padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_clear_data_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.settings_clear_data_description),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }

    if (showClearDataConfirm) {
        AlertDialog(
            onDismissRequest = { showClearDataConfirm = false },
            title = { Text(stringResource(R.string.dialog_clear_data_title)) },
            text = {
                Text(stringResource(R.string.dialog_clear_data_text))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllData()
                        showClearDataConfirm = false
                    },
                ) {
                    Text(stringResource(R.string.action_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDataConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(stringResource(R.string.settings_language_title)) },
            text = {
                Column {
                    listOf(
                        LANGUAGE_EN to R.string.language_english,
                        LANGUAGE_RU to R.string.language_russian,
                    ).forEach { (language, labelRes) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showLanguageDialog = false
                                    if (language != appLanguage) {
                                        viewModel.setAppLanguage(language)
                                        activity?.recreate()
                                    }
                                },
                        ) {
                            RadioButton(
                                selected = appLanguage == language,
                                onClick = {
                                    showLanguageDialog = false
                                    if (language != appLanguage) {
                                        viewModel.setAppLanguage(language)
                                        activity?.recreate()
                                    }
                                },
                            )
                            Text(stringResource(labelRes))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showRetentionDialog) {
        AlertDialog(
            onDismissRequest = { showRetentionDialog = false },
            title = { Text(stringResource(R.string.settings_retention_title)) },
            text = {
                Column {
                    RETENTION_DAYS_OPTIONS.forEach { days ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showRetentionDialog = false
                                    if (days != retentionDays) viewModel.setRetentionDays(days)
                                },
                        ) {
                            RadioButton(
                                selected = retentionDays == days,
                                onClick = {
                                    showRetentionDialog = false
                                    if (days != retentionDays) viewModel.setRetentionDays(days)
                                },
                            )
                            Text(pluralStringResource(R.plurals.settings_retention_days, days, days))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRetentionDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showBackupIntervalDialog) {
        AlertDialog(
            onDismissRequest = { showBackupIntervalDialog = false },
            title = { Text(stringResource(R.string.settings_backup_interval_title)) },
            text = {
                Column {
                    BACKUP_INTERVAL_HOURS_OPTIONS.forEach { hours ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showBackupIntervalDialog = false
                                    if (hours != backupIntervalHours) backupViewModel.setBackupIntervalHours(hours)
                                },
                        ) {
                            RadioButton(
                                selected = backupIntervalHours == hours,
                                onClick = {
                                    showBackupIntervalDialog = false
                                    if (hours != backupIntervalHours) backupViewModel.setBackupIntervalHours(hours)
                                },
                            )
                            Text(stringResource(backupIntervalLabelRes(hours)))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBackupIntervalDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showLockTimeoutDialog) {
        AlertDialog(
            onDismissRequest = { showLockTimeoutDialog = false },
            title = { Text(stringResource(R.string.settings_security_timeout_title)) },
            text = {
                Column {
                    LOCK_TIMEOUT_OPTIONS_MINUTES.forEach { minutes ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showLockTimeoutDialog = false
                                    if (minutes != lockTimeoutMinutes) lockViewModel.setLockTimeoutMinutes(minutes)
                                },
                        ) {
                            RadioButton(
                                selected = lockTimeoutMinutes == minutes,
                                onClick = {
                                    showLockTimeoutDialog = false
                                    if (minutes != lockTimeoutMinutes) lockViewModel.setLockTimeoutMinutes(minutes)
                                },
                            )
                            Text(stringResource(lockTimeoutLabelRes(minutes)))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLockTimeoutDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    pendingImportUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImportUri = null },
            title = { Text(stringResource(R.string.dialog_import_backup_title)) },
            text = {
                Text(stringResource(R.string.dialog_import_backup_text))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        backupViewModel.importSnapshotFrom(uri)
                        pendingImportUri = null
                    },
                ) {
                    Text(stringResource(R.string.action_load))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportUri = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
