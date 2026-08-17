package com.hushbox.app.ui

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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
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
import android.net.Uri
import com.hushbox.app.R
import com.hushbox.app.backup.BACKUP_INTERVAL_HOURS_OPTIONS
import com.hushbox.app.backup.BACKUP_INTERVAL_MANUAL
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

/** Экран «Настройки → Уведомления» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.SettingsNotifications]):
 * видимость прочитанных, обработка правил, горизонт хранения истории, интервал резервного
 * копирования и экспорт/импорт снапшота. */
@Composable
fun SettingsNotificationsScreen(
    viewModel: SettingsViewModel,
    backupViewModel: BackupViewModel,
    onBackClick: () -> Unit,
) {
    val showReadNotifications by viewModel.showReadNotifications.collectAsState()
    val processRuleNotifications by viewModel.processRuleNotifications.collectAsState()
    val retentionDays by viewModel.retentionDays.collectAsState()
    val backupIntervalHours by backupViewModel.backupIntervalHours.collectAsState()
    val lastSnapshotAt by backupViewModel.lastSnapshotAt.collectAsState()
    val exportState by backupViewModel.exportState.collectAsState()
    val importState by backupViewModel.importState.collectAsState()
    val context = LocalContext.current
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
        title = stringResource(R.string.settings_notifications_title),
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
            SettingsSwitchRow(
                title = stringResource(R.string.settings_show_read_title),
                description = stringResource(R.string.settings_show_read_description),
                checked = showReadNotifications,
                onCheckedChange = { viewModel.setShowReadNotifications(it) },
                modifier = Modifier.testTag(SETTINGS_SHOW_READ_SWITCH_TEST_TAG),
            )
            SettingsSwitchRow(
                title = stringResource(R.string.settings_process_rules_title),
                description = stringResource(R.string.settings_process_rules_description),
                checked = processRuleNotifications,
                onCheckedChange = { viewModel.setProcessRuleNotifications(it) },
                modifier = Modifier.testTag(SETTINGS_PROCESS_RULES_SWITCH_TEST_TAG),
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_retention_title),
                subtitle = pluralStringResource(R.plurals.settings_retention_subtitle, retentionDays, retentionDays),
                onClick = { showRetentionDialog = true },
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_backup_interval_title),
                subtitle = stringResource(
                    R.string.settings_backup_subtitle_frequency,
                    stringResource(backupIntervalLabelRes(backupIntervalHours)).replaceFirstChar { it.lowercase() },
                ),
                subtitle2 = if (lastSnapshotAt == 0L) {
                    stringResource(R.string.settings_backup_subtitle_never)
                } else {
                    stringResource(
                        R.string.settings_backup_subtitle_at,
                        DateFormat.format("dd.MM.yyyy HH:mm", lastSnapshotAt),
                    )
                },
                onClick = { showBackupIntervalDialog = true },
            )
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
        }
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
