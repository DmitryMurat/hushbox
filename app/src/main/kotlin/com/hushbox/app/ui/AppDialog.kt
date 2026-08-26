package com.hushbox.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Отступ "верх окна -> заголовок" и "заголовок -> контент", единый для всех диалогов приложения
 *  (см. [AppDialog]). Используется и в [SnoozeDialog], который не может опереться на сам [AppDialog]
 *  (см. его doc-комментарий), но должен визуально совпадать с остальными диалогами. */
internal val DIALOG_TOP_GAP = 24.dp

/** Отступ "контент -> кнопки" и "кнопки -> низ окна" (обе стороны единого padding вокруг ряда
 *  кнопок) — единый для всех диалогов приложения, вдвое меньше [DIALOG_TOP_GAP]. */
internal val DIALOG_BOTTOM_GAP = 12.dp

/** Горизонтальный отступ заголовка и контента от боковых границ окна. */
internal val DIALOG_HORIZONTAL_PADDING = 24.dp

/**
 * Общая обвязка диалогового окна приложения: [Dialog] + [Surface] с единым для всех диалогов
 * вертикальным ритмом отступов — верх окна -> заголовок = заголовок -> контент = [DIALOG_TOP_GAP],
 * контент -> кнопки = кнопки -> низ окна = [DIALOG_BOTTOM_GAP]. [title] опционален — например,
 * диалог выбора времени в [SettingsQuietModeScreen] обходится без заголовка, тогда верхний отступ
 * применяется прямо к [content].
 *
 * Не подходит для шагов выбора даты/времени в [SnoozeDialog] — там ширина диалога и ряд кнопок
 * вручную подгоняются под DatePicker/TimePicker собственным [androidx.compose.ui.layout.Layout],
 * несовместимым с этой (платформенной) моделью ширины окна; те шаги сохраняют свою обвязку, но
 * используют те же значения отступов ([DIALOG_TOP_GAP]/[DIALOG_BOTTOM_GAP]) для визуального
 * единообразия. Ветка "уже отложено" того же диалога (без DatePicker/TimePicker) уже построена на
 * [AppDialog].
 */
@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    title: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        Surface(
            modifier = modifier,
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Column {
                if (title != null) {
                    Box(
                        modifier = Modifier.padding(
                            start = DIALOG_HORIZONTAL_PADDING,
                            end = DIALOG_HORIZONTAL_PADDING,
                            top = DIALOG_TOP_GAP,
                            bottom = DIALOG_TOP_GAP,
                        ),
                    ) {
                        title()
                    }
                }
                Box(
                    modifier = Modifier.padding(
                        start = DIALOG_HORIZONTAL_PADDING,
                        end = DIALOG_HORIZONTAL_PADDING,
                        top = if (title == null) DIALOG_TOP_GAP else 0.dp,
                    ),
                ) {
                    content()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(DIALOG_BOTTOM_GAP),
                    horizontalArrangement = Arrangement.End,
                    content = buttons,
                )
            }
        }
    }
}
