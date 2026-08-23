package com.hushbox.app.permission

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.hushbox.app.R
import com.hushbox.app.ui.AppDialog

/**
 * Диалог "не хватает разрешения на точные будильники" — общий для всех вызывающих фич (не знает,
 * кто его показал), сама причина передаётся текстом ([reason]). "ОК" оставлен на усмотрение
 * вызывающей стороны (обычно `context.startActivity(ExactAlarmPermission.settingsIntent(context))`),
 * "Отмена" просто закрывает диалог без побочных эффектов.
 */
@Composable
fun ExactAlarmPermissionDialog(
    reason: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.exact_alarm_permission_title), style = MaterialTheme.typography.headlineSmall) },
        buttons = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_open_settings)) }
        },
    ) {
        Text(reason)
    }
}
