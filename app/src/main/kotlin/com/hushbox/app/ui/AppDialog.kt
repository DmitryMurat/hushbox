package com.hushbox.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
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
 * Подходит и для шагов выбора даты/времени в [SnoozeDialog] с [properties] =
 * `DialogProperties(usePlatformDefaultWidth = false)` и явной [modifier] = `Modifier.width(...)` —
 * тогда ширина диалога больше не зависит от платформенного минимума окна, а задаётся вызывающей
 * стороной напрямую (см. использование в [SnoozeDialog]). [color]/[tonalElevation] позволяют
 * точно подогнать фон [Surface] под фон вложенного контрола (например, DatePicker/TimePicker
 * рисуют собственный непрозрачный фон контейнера, не совпадающий по умолчанию с тонально
 * приподнятым фоном этого диалога) — по умолчанию совпадают с прежним поведением.
 */
@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    title: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
    color: Color = MaterialTheme.colorScheme.surface,
    tonalElevation: Dp = 6.dp,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        val dialogContent = @Composable {
            Surface(
                modifier = modifier,
                shape = MaterialTheme.shapes.extraLarge,
                color = color,
                tonalElevation = tonalElevation,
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
        if (properties.usePlatformDefaultWidth) {
            // Обычный случай: платформа сама и центрирует, и ограничивает ширину окна — лишний
            // Box(fillMaxSize) здесь не нужен и вреден: он растягивает composition root на весь
            // экран даже при WRAP_CONTENT-окне платформы, ломая позиционирование содержимого
            // (было обнаружено регрессией в AppDialogTest).
            dialogContent()
        } else {
            // usePlatformDefaultWidth = false (см. doc выше) — платформа перестаёт сама
            // центрировать контент, без этого Box диалог прижимается к левому верхнему углу экрана.
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                dialogContent()
            }
        }
    }
}
