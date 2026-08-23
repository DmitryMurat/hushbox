package com.hushbox.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.hushbox.app.R

/** Подтверждение импорта выбранного файла резервной копии в [SettingsGeneralScreen] — импорт
 *  необратимо заменяет текущие настройки/правила, поэтому требует явного подтверждения. */
@Composable
internal fun ImportBackupConfirmDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_import_backup_title), style = MaterialTheme.typography.headlineSmall) },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.action_load))
            }
        },
    ) {
        Text(stringResource(R.string.dialog_import_backup_text))
    }
}
