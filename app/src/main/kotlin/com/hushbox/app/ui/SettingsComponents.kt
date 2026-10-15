package com.hushbox.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R

/**
 * Строка-переключатель настроек: заголовок + опциональное описание слева, [Switch] справа.
 * Общий вид, используемый на всех подэкранах «Настроек» (см. SettingsGeneralScreen,
 * SettingsNotificationsScreen, SettingsSecurityScreen).
 */
@Composable
fun SettingsSwitchRow(
    title: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle2: String? = null,
) {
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
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (subtitle2 != null) {
                Text(
                    text = subtitle2,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
        )
    }
}

/**
 * Кликабельная строка настроек: заголовок + до двух строк подзаголовка. Общий вид для строк,
 * открывающих диалог выбора или переходящих на другой экран. [trailing] — превью справа
 * (кружок выбранного цвета, образец шрифта), по вертикали по центру строки.
 */
@Composable
fun SettingsClickableRow(
    title: String,
    subtitle: String? = null,
    subtitle2: String? = null,
    enabled: Boolean = true,
    trailing: @Composable (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    // Unspecified — то же самое, что дефолт Text() без явного color (наследует LocalContentColor),
    // чтобы для enabled=true (подавляющее большинство вызовов) визуально ничего не менялось.
    val disabledColor = if (enabled) Color.Unspecified else LocalContentColor.current.copy(alpha = 0.38f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(16.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = disabledColor,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = disabledColor,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (subtitle2 != null) {
                Text(
                    text = subtitle2,
                    style = MaterialTheme.typography.bodySmall,
                    color = disabledColor,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (trailing != null) {
            Box(modifier = Modifier.padding(start = 16.dp)) {
                trailing()
            }
        }
    }
}

/**
 * Диалог выбора одного варианта из списка (радио-кнопки) — общий вид для диалогов настроек:
 * таймаут блокировки, язык, срок хранения, интервал бэкапа. [onSelect] сам решает, закрывать ли
 * диалог и применять ли выбор (обычно — закрыть всегда, применить только если значение изменилось).
 */
@Composable
fun <T> SingleChoiceDialog(
    title: String,
    options: List<T>,
    selectedOption: T,
    label: @Composable (T) -> String,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    AppDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    ) {
        Column {
            options.forEach { option ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(option) },
                ) {
                    RadioButton(
                        selected = option == selectedOption,
                        onClick = { onSelect(option) },
                    )
                    Text(label(option))
                }
            }
        }
    }
}
