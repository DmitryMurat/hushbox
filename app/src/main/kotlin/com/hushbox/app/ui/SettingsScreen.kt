package com.hushbox.app.ui

import android.app.Activity
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.backup.BACKUP_INTERVAL_HOURS_OPTIONS
import com.hushbox.app.backup.BACKUP_INTERVAL_MANUAL
import com.hushbox.app.notification.LANGUAGE_EN
import com.hushbox.app.notification.LANGUAGE_RU
import com.hushbox.app.notification.RETENTION_DAYS_OPTIONS

private fun backupIntervalLabelRes(hours: Int): Int = when (hours) {
    BACKUP_INTERVAL_MANUAL -> R.string.settings_backup_interval_manual
    3 -> R.string.settings_backup_interval_3h
    6 -> R.string.settings_backup_interval_6h
    12 -> R.string.settings_backup_interval_12h
    24 -> R.string.settings_backup_interval_1d
    72 -> R.string.settings_backup_interval_3d
    else -> R.string.settings_backup_interval_7d
}

/** Тег переключателя «Видимость прочитанных» — используется в UI-тестах. */
const val SETTINGS_SHOW_READ_SWITCH_TEST_TAG = "settings_show_read_switch"

/** Тег переключателя «Обработка правил» — используется в UI-тестах. */
const val SETTINGS_PROCESS_RULES_SWITCH_TEST_TAG = "settings_process_rules_switch"

/** Экран «Настройки» (маршрут [com.hushbox.app.ui.nav.HushboxDestinations.SETTINGS]). */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    backupViewModel: BackupViewModel,
    onMenuClick: () -> Unit,
) {
    val autostartEnabled by viewModel.autostartEnabled.collectAsState()
    val showReadNotifications by viewModel.showReadNotifications.collectAsState()
    val processRuleNotifications by viewModel.processRuleNotifications.collectAsState()
    val appLanguage by viewModel.appLanguage.collectAsState()
    val retentionDays by viewModel.retentionDays.collectAsState()
    val backupIntervalHours by backupViewModel.backupIntervalHours.collectAsState()
    val lastSnapshotAt by backupViewModel.lastSnapshotAt.collectAsState()
    val lastRestoredSnapshotAt by backupViewModel.lastRestoredSnapshotAt.collectAsState()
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
                snackbarHostState.showSnackbar(exportSuccessMessage)
                backupViewModel.resetExportState()
            }
            BackupTransferState.ERROR -> {
                snackbarHostState.showSnackbar(exportErrorMessage)
                backupViewModel.resetExportState()
            }
            BackupTransferState.IDLE -> Unit
        }
    }
    LaunchedEffect(importState) {
        when (importState) {
            BackupTransferState.SUCCESS -> {
                snackbarHostState.showSnackbar(importSuccessMessage)
                backupViewModel.resetImportState()
            }
            BackupTransferState.ERROR -> {
                snackbarHostState.showSnackbar(importErrorMessage)
                backupViewModel.resetImportState()
            }
            BackupTransferState.IDLE -> Unit
        }
    }

    ScreenScaffold(title = stringResource(R.string.screen_settings), onMenuClick = onMenuClick) { paddingValues ->
        Box(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize(),
        ) {
        Column(
            modifier = Modifier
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
            // приложения (запуск обработки после перезагрузки), а эта кнопка — диплинк на системный
            // экран автозапуска/энергосбережения конкретного производителя устройства (см.
            // ManufacturerAutostart), который часть OEM-прошивок требует настроить отдельно.
            if (manufacturerAutostartTarget != null) {
                OutlinedButton(
                    onClick = { ManufacturerAutostart.launch(context, manufacturerAutostartTarget.intent) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    Text(stringResource(manufacturerAutostartTarget.labelRes))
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
                    text = stringResource(R.string.settings_retention_subtitle, retentionDays),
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
            if (lastRestoredSnapshotAt != 0L) {
                Text(
                    text = stringResource(
                        R.string.settings_backup_restored_at,
                        DateFormat.format("dd.MM.yyyy HH:mm", lastRestoredSnapshotAt),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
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
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
        ) { data ->
            Snackbar { Text(data.visuals.message) }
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
                            Text(stringResource(R.string.settings_retention_days, days))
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
