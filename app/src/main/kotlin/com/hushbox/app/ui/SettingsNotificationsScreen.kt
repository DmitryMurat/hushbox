package com.hushbox.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.hushbox.app.R
import com.hushbox.app.notification.RETENTION_DAYS_OPTIONS

/** Тег переключателя «Видимость прочитанных» — используется в UI-тестах. */
const val SETTINGS_SHOW_READ_SWITCH_TEST_TAG = "settings_show_read_switch"

/** Тег переключателя «Обработка правил» — используется в UI-тестах. */
const val SETTINGS_PROCESS_RULES_SWITCH_TEST_TAG = "settings_process_rules_switch"

/** Экран «Настройки → Уведомления» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.SettingsNotifications]):
 * видимость прочитанных, обработка правил, горизонт хранения истории и очистка данных. */
@Composable
fun SettingsNotificationsScreen(
    viewModel: SettingsViewModel,
    onBackClick: () -> Unit,
) {
    val showReadNotifications by viewModel.showReadNotifications.collectAsState()
    val processRuleNotifications by viewModel.processRuleNotifications.collectAsState()
    val retentionDays by viewModel.retentionDays.collectAsState()
    var showRetentionDialog by remember { mutableStateOf(false) }
    var showClearDataConfirm by remember { mutableStateOf(false) }

    ScreenScaffold(
        title = stringResource(R.string.settings_notifications_title),
        onMenuClick = onBackClick,
        showBackArrow = true,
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
                title = stringResource(R.string.settings_clear_data_title),
                subtitle = stringResource(R.string.settings_clear_data_description),
                onClick = { showClearDataConfirm = true },
            )
        }
    }

    if (showRetentionDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_retention_title),
            options = RETENTION_DAYS_OPTIONS,
            selectedOption = retentionDays,
            label = { pluralStringResource(R.plurals.settings_retention_days, it, it) },
            onDismiss = { showRetentionDialog = false },
            onSelect = { days ->
                showRetentionDialog = false
                if (days != retentionDays) viewModel.setRetentionDays(days)
            },
        )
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
}
