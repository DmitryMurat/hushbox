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
 * Экран подтверждения уже установленного цифрового кода — используется перед сменой PIN и перед
 * отключением блокировки (длина [pinLength] по умолчанию), а также перед восстановлением
 * зашифрованного снапшота настроек на новой установке (`pinLength = 8`, свой [wrongCodeText],
 * [subtitle] с пояснением и [cancelText] = «Пропустить») — см.
 * [com.hushbox.app.backup.crypto.BackupCrypto.BACKUP_CODE_LENGTH].
 */
@Composable
fun VerifyPinScreen(
    title: String,
    verifyPin: suspend (String) -> Boolean,
    onVerified: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    pinLength: Int = PIN_LENGTH,
    wrongCodeText: String = stringResource(R.string.security_unlock_wrong_pin),
    subtitle: String? = null,
    cancelText: String = stringResource(R.string.action_cancel),
) {
    var currentInput by remember { mutableStateOf("") }
    var showWrongPinError by remember { mutableStateOf(false) }
    var shakeTrigger by remember { mutableIntStateOf(0) }
    var isVerifying by remember { mutableStateOf(false) }

    fun onDigit(digit: Int) {
        if (isVerifying) return
        if (currentInput.length >= pinLength) return
        showWrongPinError = false
        currentInput += digit.toString()
    }

    // Отложено на кадр после ввода последней цифры — та же причина, что и в AppLockScreen/
    // SetupPinScreen: иначе Compose не успевает отрисовать кадр с последней точкой.
    LaunchedEffect(currentInput) {
        if (currentInput.length != pinLength) return@LaunchedEffect
        delay(150)

        isVerifying = true
        try {
            if (verifyPin(currentInput)) {
                onVerified()
            } else {
                showWrongPinError = true
                shakeTrigger++
                currentInput = ""
            }
        } finally {
            isVerifying = false
        }
    }

    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(text = title, style = MaterialTheme.typography.headlineSmall)
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (showWrongPinError) wrongCodeText else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(modifier = Modifier.height(24.dp))
            PinDotsIndicator(enteredLength = currentInput.length, shakeTrigger = shakeTrigger, length = pinLength)
            Spacer(modifier = Modifier.height(32.dp))
            PinKeypad(
                onDigit = ::onDigit,
                onBackspace = { if (!isVerifying) currentInput = currentInput.dropLast(1) },
            )
            Spacer(modifier = Modifier.height(16.dp))
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
                Text(cancelText)
            }
        }
    }
}
