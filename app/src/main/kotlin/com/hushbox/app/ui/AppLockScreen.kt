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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import kotlinx.coroutines.delay

/**
 * Экран разблокировки приложения (см. гейт в MainActivity): ввод PIN, а при включённой
 * биометрии — ещё и кнопка входа по отпечатку, автоматически предлагаемая при открытии экрана.
 */
@Composable
fun AppLockScreen(
    onUnlocked: () -> Unit,
    verifyPin: (String) -> Boolean,
    biometricEnabled: Boolean,
    onBiometricRequested: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var currentInput by remember { mutableStateOf("") }
    var showWrongPinError by remember { mutableStateOf(false) }
    var shakeTrigger by remember { mutableStateOf(0) }

    fun onDigit(digit: Int) {
        if (currentInput.length >= PIN_LENGTH) return
        showWrongPinError = false
        currentInput += digit.toString()
    }

    // Отложено на кадр после ввода последней цифры — иначе currentInput тут же сбрасывается
    // (при неверном PIN) в той же синхронной функции, и Compose ни разу не успевает
    // отрисовать кадр с четвёртой точкой PinDotsIndicator.
    LaunchedEffect(currentInput) {
        if (currentInput.length != PIN_LENGTH) return@LaunchedEffect
        delay(150)

        if (verifyPin(currentInput)) {
            onUnlocked()
        } else {
            showWrongPinError = true
            shakeTrigger++
            currentInput = ""
        }
    }

    LaunchedEffect(biometricEnabled) {
        if (biometricEnabled) onBiometricRequested()
    }

    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(R.string.security_unlock_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = if (showWrongPinError) stringResource(R.string.security_unlock_wrong_pin) else "",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(modifier = Modifier.height(24.dp))
            PinDotsIndicator(enteredLength = currentInput.length, shakeTrigger = shakeTrigger)
            Spacer(modifier = Modifier.height(32.dp))
            PinKeypad(onDigit = ::onDigit, onBackspace = { currentInput = currentInput.dropLast(1) })
            if (biometricEnabled) {
                Spacer(modifier = Modifier.height(16.dp))
                TextButton(onClick = onBiometricRequested, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.security_unlock_use_biometric))
                }
            }
        }
    }
}
