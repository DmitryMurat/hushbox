package com.hushbox.app.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.hushbox.app.R

/** Подтверждение выключения перехвата уведомлений тапом на индикатор в [MainDrawerContent] —
 *  необратимо теряет входящие уведомления, пока пользователь не включит обратно, поэтому требует
 *  явного подтверждения (в отличие от включения, которое применяется сразу). */
@Composable
internal fun DisableProcessingConfirmDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_disable_processing_title)) },
        text = { Text(stringResource(R.string.dialog_disable_processing_text)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.action_disable))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
