package com.hushbox.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import kotlinx.coroutines.delay

/**
 * Экран установки/смены цифрового кода: сначала ввод нового кода, затем повторный ввод для
 * подтверждения. При несовпадении — сообщение об ошибке и возврат к первому шагу. Используется
 * как шаг онбординга ([OnboardingScreen]) и при смене PIN из «Настроек» (длина [pinLength] по
 * умолчанию, тексты [titleEnter]/[titleConfirm]/[mismatchText] по умолчанию), а также при задании
 * кода резервного копирования ([SettingsGeneralScreen], `pinLength = 8`, свои тексты) —
 * [com.hushbox.app.backup.crypto.BackupCrypto.BACKUP_CODE_LENGTH].
 *
 * [titleAtTop] — для встраивания в онбординг: заголовок сверху слева, как у остальных страниц.
 * По умолчанию false — весь блок по центру (настройки / вход в приложение).
 */
@Composable
fun SetupPinScreen(
    onPinConfirmed: suspend (String) -> Unit,
    modifier: Modifier = Modifier,
    onCancel: (() -> Unit)? = null,
    pinLength: Int = PIN_LENGTH,
    titleEnter: String = stringResource(R.string.security_setup_pin_title_enter),
    titleConfirm: String = stringResource(R.string.security_setup_pin_title_confirm),
    mismatchText: String = stringResource(R.string.security_setup_pin_mismatch),
    titleAtTop: Boolean = false,
) {
    var firstPin by remember { mutableStateOf<String?>(null) }
    var currentInput by remember { mutableStateOf("") }
    var showMismatchError by remember { mutableStateOf(false) }
    var shakeTrigger by remember { mutableIntStateOf(0) }
    var isConfirming by remember { mutableStateOf(false) }

    fun onDigit(digit: Int) {
        if (isConfirming) return
        if (currentInput.length >= pinLength) return
        currentInput += digit.toString()
    }

    // Обработка отложена на кадр после того, как введена последняя цифра — иначе currentInput
    // тут же перезаписывается (сброс/переход к следующему шагу) в той же синхронной функции,
    // и Compose ни разу не успевает отрисовать кадр с последней точкой PinDotsIndicator.
    LaunchedEffect(currentInput) {
        if (currentInput.length != pinLength) return@LaunchedEffect
        delay(150)

        val pendingFirstPin = firstPin
        if (pendingFirstPin == null) {
            firstPin = currentInput
            currentInput = ""
            showMismatchError = false
        } else if (currentInput == pendingFirstPin) {
            isConfirming = true
            try {
                onPinConfirmed(pendingFirstPin)
            } finally {
                isConfirming = false
            }
        } else {
            firstPin = null
            currentInput = ""
            showMismatchError = true
            shakeTrigger++
        }
    }

    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            // Клавиатура и точки остаются по центру горизонтали; при titleAtTop меняется только
            // вертикальное положение блока и выравнивание текста заголовка.
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (titleAtTop) Arrangement.Top else Arrangement.Center,
        ) {
            Text(
                text = if (firstPin == null) titleEnter else titleConfirm,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = if (titleAtTop) TextAlign.Start else TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(if (titleAtTop) 16.dp else 8.dp))
            Text(
                text = if (showMismatchError) mismatchText else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = if (titleAtTop) TextAlign.Start else TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(24.dp))
            PinDotsIndicator(enteredLength = currentInput.length, shakeTrigger = shakeTrigger, length = pinLength)
            Spacer(modifier = Modifier.height(32.dp))
            PinKeypad(onDigit = ::onDigit, onBackspace = { if (!isConfirming) currentInput = currentInput.dropLast(1) })
            if (onCancel != null) {
                Spacer(modifier = Modifier.height(16.dp))
                TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        }
    }
}
