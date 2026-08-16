package com.hushbox.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.hushbox.app.R
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

private enum class SnoozeDialogStep { DATE, TIME }

/**
 * Диалог "Отложить уведомление" — вызывается из пункта меню карточки (см.
 * [NotificationCard]/[com.hushbox.app.notification.SnoozeAlarmReceiver]). Если уведомление уже
 * отложено ([existingSnoozedUntil] != null), показывает только уже выбранные дату/время и кнопку
 * отмены — повторно менять время нельзя, нужно сначала снять текущую отложенность.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnoozeDialog(
    existingSnoozedUntil: Long?,
    onDismiss: () -> Unit,
    onConfirm: (until: Long) -> Unit,
    onCancelSnooze: () -> Unit,
) {
    if (existingSnoozedUntil != null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.snooze_dialog_already_snoozed_title)) },
            text = {
                // Короткие время/дата в формате текущей локали (например, dd.MM.yyyy для ru,
                // M/d/yyyy для en-US) — а не единый DateFormat.getDateTimeInstance, чтобы текст
                // читался как "появится в <время> <дата>", а не единой строкой с датой первой.
                val (time, date) = remember(existingSnoozedUntil) {
                    val instant = Date(existingSnoozedUntil)
                    DateFormat.getTimeInstance(DateFormat.SHORT).format(instant) to
                        DateFormat.getDateInstance(DateFormat.SHORT).format(instant)
                }
                Text(stringResource(R.string.snooze_dialog_already_snoozed_message, time, date))
            },
            confirmButton = {
                TextButton(onClick = onCancelSnooze) {
                    Text(stringResource(R.string.snooze_dialog_cancel_snooze))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            },
        )
        return
    }

    val context = LocalContext.current
    var step by remember { mutableStateOf(SnoozeDialogStep.DATE) }
    var timeError by remember { mutableStateOf(false) }
    val nowCalendar = remember { Calendar.getInstance() }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = nowCalendar.timeInMillis)
    val timePickerState = rememberTimePickerState(
        initialHour = nowCalendar.get(Calendar.HOUR_OF_DAY),
        initialMinute = nowCalendar.get(Calendar.MINUTE),
        is24Hour = android.text.format.DateFormat.is24HourFormat(context),
    )

    when (step) {
        SnoozeDialogStep.DATE -> DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(onClick = { step = SnoozeDialogStep.TIME }) {
                    Text(stringResource(R.string.action_next))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            },
        ) {
            // showModeToggle = false — сетку/ввод больше не нужно переключать (сетка всегда
            // доступна), убирает лишнюю кнопку-переключатель в шапке, немного сокращая высоту.
            DatePicker(state = datePickerState, showModeToggle = false)
        }

        SnoozeDialogStep.TIME -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.snooze_dialog_pick_time_title)) },
            text = {
                Column {
                    TimePicker(state = timePickerState)
                    if (timeError) {
                        Text(
                            text = stringResource(R.string.snooze_dialog_time_in_past),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        // DatePicker хранит выбранную дату как полночь UTC — берём из неё только
                        // год/месяц/день, а время суток — из TimePicker в текущем часовом поясе.
                        val selectedDateMillis = datePickerState.selectedDateMillis ?: nowCalendar.timeInMillis
                        val utcDate = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                            timeInMillis = selectedDateMillis
                        }
                        val target = Calendar.getInstance().apply {
                            set(Calendar.YEAR, utcDate.get(Calendar.YEAR))
                            set(Calendar.MONTH, utcDate.get(Calendar.MONTH))
                            set(Calendar.DAY_OF_MONTH, utcDate.get(Calendar.DAY_OF_MONTH))
                            set(Calendar.HOUR_OF_DAY, timePickerState.hour)
                            set(Calendar.MINUTE, timePickerState.minute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        if (target.timeInMillis <= System.currentTimeMillis()) {
                            timeError = true
                        } else {
                            onConfirm(target.timeInMillis)
                        }
                    },
                ) {
                    Text(stringResource(R.string.action_snooze))
                }
            },
            dismissButton = {
                TextButton(onClick = { step = SnoozeDialogStep.DATE }) {
                    Text(stringResource(R.string.action_back))
                }
            },
        )
    }
}
