package com.hushbox.app.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.notification.LANGUAGE_RU
import com.hushbox.app.ui.theme.HushboxButtonShape

/** «Язык», «Тема», «Автозапуск» и, если применимо к производителю устройства, диплинк на его
 *  системный экран автозапуска/энергосбережения — вынесено из [SettingsGeneralScreen], который
 *  занимался и этим блоком, и резервным копированием в одном большом composable. */
@Composable
internal fun GeneralSettingsSection(
    appLanguage: String,
    appTheme: String,
    autostartEnabled: Boolean,
    manufacturerAutostartTarget: ManufacturerAutostartTarget?,
    onLanguageClick: () -> Unit,
    onThemeClick: () -> Unit,
    onAutostartChange: (Boolean) -> Unit,
    onManufacturerAutostartClick: () -> Unit,
) {
    SettingsClickableRow(
        title = stringResource(R.string.settings_language_title),
        subtitle = if (appLanguage == LANGUAGE_RU) {
            stringResource(R.string.language_russian)
        } else {
            stringResource(R.string.language_english)
        },
        onClick = onLanguageClick,
    )
    SettingsClickableRow(
        title = stringResource(R.string.settings_theme_title),
        subtitle = stringResource(themeLabelRes(appTheme)),
        onClick = onThemeClick,
    )
    SettingsSwitchRow(
        title = stringResource(R.string.settings_autostart_title),
        description = stringResource(R.string.settings_autostart_description),
        checked = autostartEnabled,
        onCheckedChange = onAutostartChange,
    )
    // Не путать с тумблером выше: тот включает/выключает собственный BootCompletedReceiver
    // приложения (запуск обработки после перезагрузки), а этот пункт — диплинк на системный
    // экран автозапуска/энергосбережения конкретного производителя устройства (см.
    // ManufacturerAutostart), который часть OEM-прошивок требует настроить отдельно.
    if (manufacturerAutostartTarget != null) {
        SettingsClickableRow(
            title = stringResource(R.string.settings_battery_optimization_title),
            subtitle = stringResource(R.string.settings_battery_optimization_description),
            onClick = onManufacturerAutostartClick,
        )
    }
}

/** Тумблер+частота резервного копирования и кнопки экспорта/импорта файла снапшота — вынесено из
 *  [SettingsGeneralScreen] тем же порядком, что и [GeneralSettingsSection]. */
@Composable
internal fun BackupSettingsSection(
    backupEnabled: Boolean,
    backupIntervalHours: Int,
    lastSnapshotAt: Long,
    onBackupToggle: (Boolean) -> Unit,
    onFrequencyClick: () -> Unit,
    onExportClick: () -> Unit,
    onImportClick: () -> Unit,
) {
    val lastSnapshotSubtitle = if (lastSnapshotAt == 0L) {
        stringResource(R.string.settings_backup_subtitle_never)
    } else {
        stringResource(R.string.settings_backup_subtitle_at, DateFormat.format("dd.MM.yyyy HH:mm", lastSnapshotAt))
    }
    SettingsSwitchRow(
        title = stringResource(R.string.settings_backup_interval_title),
        description = stringResource(R.string.settings_backup_toggle_description),
        checked = backupEnabled,
        onCheckedChange = onBackupToggle,
        modifier = Modifier.testTag(SETTINGS_BACKUP_ENABLED_SWITCH_TEST_TAG),
        subtitle2 = lastSnapshotSubtitle,
    )
    SettingsClickableRow(
        title = stringResource(R.string.settings_backup_frequency_title),
        subtitle = stringResource(
            R.string.settings_backup_subtitle_frequency,
            stringResource(backupIntervalLabelRes(backupIntervalHours)).replaceFirstChar { it.lowercase() },
        ),
        enabled = backupEnabled,
        onClick = onFrequencyClick,
    )
    Text(
        text = stringResource(R.string.settings_backup_file_section_title),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        OutlinedButton(onClick = onExportClick, modifier = Modifier.weight(1f), shape = HushboxButtonShape) {
            Text(stringResource(R.string.settings_backup_export_action))
        }
        OutlinedButton(onClick = onImportClick, modifier = Modifier.weight(1f), shape = HushboxButtonShape) {
            Text(stringResource(R.string.settings_backup_import_action))
        }
    }
}
