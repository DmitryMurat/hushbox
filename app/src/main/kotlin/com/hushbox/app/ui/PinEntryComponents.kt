package com.hushbox.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.ui.theme.Motion
import kotlin.math.roundToInt

/** Длина PIN-кода — фиксированная, экран разблокировки/установки отправляет значение
 * автоматически, как только введено столько цифр. */
const val PIN_LENGTH = 4

/** Ряд из [length] точек — закрашена столько, сколько цифр уже введено. Используется и на
 * экране установки PIN, и на экране разблокировки, и (с [length] = 8) на экранах кода
 * резервного копирования ([com.hushbox.app.backup.crypto.BackupCrypto.BACKUP_CODE_LENGTH]).
 * Цвет и размер точки при заполнении меняются плавно; каждое увеличение [shakeTrigger] (счётчик
 * ошибок ввода на вызывающей стороне) проигрывает горизонтальный shake, сигнализируя об ошибке. */
@Composable
fun PinDotsIndicator(enteredLength: Int, modifier: Modifier = Modifier, shakeTrigger: Int = 0, length: Int = PIN_LENGTH) {
    val offsetX = remember { Animatable(0f) }
    LaunchedEffect(shakeTrigger) {
        if (shakeTrigger == 0) return@LaunchedEffect
        offsetX.animateTo(
            targetValue = 0f,
            animationSpec = keyframes {
                durationMillis = Motion.DURATION_LONG_MS
                0f at 0
                (-12f) at 50
                12f at 100
                (-8f) at 150
                8f at 200
                (-4f) at 250
                0f at 350
            },
        )
    }
    Row(
        modifier = modifier.offset { IntOffset(offsetX.value.roundToInt(), 0) },
        horizontalArrangement = Arrangement.Center,
    ) {
        repeat(length) { index ->
            val filled = index < enteredLength
            val color by animateColorAsState(
                targetValue = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                animationSpec = Motion.softFade(Motion.DURATION_SHORT_MS),
                label = "pin_dot_color",
            )
            val scale by animateFloatAsState(
                targetValue = if (filled) 1f else 0.8f,
                animationSpec = Motion.softSpring(),
                label = "pin_dot_scale",
            )
            Box(
                modifier = Modifier
                    .padding(horizontal = 8.dp)
                    .size(16.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(CircleShape)
                    .background(color),
            )
        }
    }
}

/** Цифровая клавиатура 0-9 + backspace для ввода PIN. [onDigit] вызывается по цифре, [onBackspace] —
 * по нажатию на иконку удаления последней введённой цифры. Если передан [onBiometric], слева от
 * «0» показывается кнопка входа по отпечатку (иначе ячейка остаётся пустой, чтобы «0» не съезжал). */
@Composable
fun PinKeypad(
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    modifier: Modifier = Modifier,
    onBiometric: (() -> Unit)? = null,
) {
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
            if (onBiometric != null) {
                PinKeypadButton(modifier = Modifier.weight(1f), onClick = onBiometric) {
                    Icon(
                        Icons.Filled.Fingerprint,
                        contentDescription = stringResource(R.string.security_unlock_use_biometric),
                    )
                }
            } else {
                Box(modifier = Modifier.weight(1f))
            }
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
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessHigh),
        label = "pin_key_scale",
    )
    Box(
        modifier = modifier
            .aspectRatio(1.5f)
            .padding(8.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}
