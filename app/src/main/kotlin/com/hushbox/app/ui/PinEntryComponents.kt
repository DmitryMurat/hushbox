package com.hushbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R

/** Длина PIN-кода — фиксированная, экран разблокировки/установки отправляет значение
 * автоматически, как только введено столько цифр. */
const val PIN_LENGTH = 4

/** Ряд из [PIN_LENGTH] точек — закрашена столько, сколько цифр уже введено. Используется и на
 * экране установки PIN, и на экране разблокировки. */
@Composable
fun PinDotsIndicator(enteredLength: Int, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Center,
    ) {
        repeat(PIN_LENGTH) { index ->
            Box(
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(
                        if (index < enteredLength) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    ),
            )
        }
    }
}

/** Цифровая клавиатура 0-9 + backspace для ввода PIN. [onDigit] вызывается по цифре, [onBackspace] —
 * по нажатию на иконку удаления последней введённой цифры. */
@Composable
fun PinKeypad(onDigit: (Int) -> Unit, onBackspace: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth()) {
        listOf(1..3, 4..6, 7..9).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth()) {
                row.forEach { digit ->
                    PinKeypadButton(modifier = Modifier.weight(1f), onClick = { onDigit(digit) }) {
                        Text(digit.toString(), style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.weight(1f))
            PinKeypadButton(modifier = Modifier.weight(1f), onClick = { onDigit(0) }) {
                Text("0", style = MaterialTheme.typography.headlineSmall)
            }
            PinKeypadButton(modifier = Modifier.weight(1f), onClick = onBackspace) {
                Icon(
                    Icons.AutoMirrored.Filled.Backspace,
                    contentDescription = stringResource(R.string.action_pin_backspace),
                )
            }
        }
    }
}

@Composable
private fun PinKeypadButton(modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .aspectRatio(1.5f)
            .padding(8.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
