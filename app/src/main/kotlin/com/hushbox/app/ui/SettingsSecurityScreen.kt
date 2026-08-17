package com.hushbox.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.padding
import com.hushbox.app.R
import com.hushbox.app.security.AppLockViewModel
import com.hushbox.app.security.LOCK_TIMEOUT_OPTIONS_MINUTES

private fun lockTimeoutLabelRes(minutes: Int): Int = when (minutes) {
    0 -> R.string.settings_security_timeout_immediately
    30 -> R.string.settings_security_timeout_30m
    60 -> R.string.settings_security_timeout_1h
    180 -> R.string.settings_security_timeout_3h
    360 -> R.string.settings_security_timeout_6h
    720 -> R.string.settings_security_timeout_12h
    else -> R.string.settings_security_timeout_24h
}

/** Тег переключателя «PIN-код» — используется в UI-тестах. */
const val SETTINGS_PIN_LOCK_SWITCH_TEST_TAG = "settings_pin_lock_switch"

/** Тег переключателя «Вход по отпечатку» — используется в UI-тестах. */
const val SETTINGS_BIOMETRIC_SWITCH_TEST_TAG = "settings_biometric_switch"

/** Действие, ожидающее подтверждения текущим PIN-кодом (см. [VerifyPinScreen]). */
private enum class PendingPinVerification { CHANGE_PIN, DISABLE_LOCK }

/** Экран «Настройки → Безопасность» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.SettingsSecurity]):
 * PIN-код, вход по отпечатку и время повторной блокировки. */
@Composable
fun SettingsSecurityScreen(
    lockViewModel: AppLockViewModel,
    onRequestBiometricConfirmation: (onSuccess: () -> Unit) -> Unit,
    onBackClick: () -> Unit,
    // По умолчанию берётся из реального BiometricManager (см. AppLockViewModel.isBiometricAvailable);
    // параметр вынесен наружу, чтобы UI-тесты могли форсировать true — под Robolectric у устройства
    // нет биометрического железа, и реальная проверка всегда возвращает false.
    biometricAvailable: Boolean = remember { lockViewModel.isBiometricAvailable() },
) {
    val lockEnabled by lockViewModel.lockEnabled.collectAsState()
    val biometricEnabled by lockViewModel.biometricEnabled.collectAsState()
    val lockTimeoutMinutes by lockViewModel.lockTimeoutMinutes.collectAsState()
    var showSetupPin by remember { mutableStateOf(false) }
    var showLockTimeoutDialog by remember { mutableStateOf(false) }
    var pendingPinVerification by remember { mutableStateOf<PendingPinVerification?>(null) }

    pendingPinVerification?.let { pending ->
        VerifyPinScreen(
            title = stringResource(R.string.security_verify_pin_title),
            verifyPin = lockViewModel::verifyPin,
            onVerified = {
                when (pending) {
                    PendingPinVerification.CHANGE_PIN -> showSetupPin = true
                    PendingPinVerification.DISABLE_LOCK -> lockViewModel.disableLock()
                }
                pendingPinVerification = null
            },
            onCancel = { pendingPinVerification = null },
        )
        return
    }

    if (showSetupPin) {
        SetupPinScreen(
            onPinConfirmed = { pin ->
                lockViewModel.setPin(pin)
                showSetupPin = false
            },
            onCancel = { showSetupPin = false },
        )
        return
    }

    ScreenScaffold(
        title = stringResource(R.string.settings_security_title),
        onMenuClick = onBackClick,
        showBackArrow = true,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            SettingsSwitchRow(
                title = stringResource(R.string.settings_security_pin_title),
                description = stringResource(R.string.settings_security_pin_description),
                checked = lockEnabled,
                onCheckedChange = { enabled ->
                    if (enabled) {
                        showSetupPin = true
                    } else {
                        pendingPinVerification = PendingPinVerification.DISABLE_LOCK
                    }
                },
                modifier = Modifier.testTag(SETTINGS_PIN_LOCK_SWITCH_TEST_TAG),
            )
            if (lockEnabled) {
                SettingsClickableRow(
                    title = stringResource(R.string.settings_security_change_pin_title),
                    onClick = { pendingPinVerification = PendingPinVerification.CHANGE_PIN },
                )
                if (biometricAvailable) {
                    SettingsSwitchRow(
                        title = stringResource(R.string.settings_security_biometric_title),
                        description = stringResource(R.string.settings_security_biometric_description),
                        checked = biometricEnabled,
                        onCheckedChange = { checked ->
                            // Включение подтверждаем реальным сканированием отпечатка (см.
                            // MainActivity.showBiometricPrompt) — выключение не требует
                            // подтверждения, это просто отказ от уже настроенной возможности.
                            if (checked) {
                                onRequestBiometricConfirmation { lockViewModel.setBiometricEnabled(true) }
                            } else {
                                lockViewModel.setBiometricEnabled(false)
                            }
                        },
                        modifier = Modifier.testTag(SETTINGS_BIOMETRIC_SWITCH_TEST_TAG),
                    )
                }
                SettingsClickableRow(
                    title = stringResource(R.string.settings_security_app_lock_title),
                    subtitle = stringResource(
                        R.string.settings_security_timeout_row,
                        stringResource(lockTimeoutLabelRes(lockTimeoutMinutes)).replaceFirstChar { it.lowercase() },
                    ),
                    onClick = { showLockTimeoutDialog = true },
                )
            }
        }
    }

    if (showLockTimeoutDialog) {
        AlertDialog(
            onDismissRequest = { showLockTimeoutDialog = false },
            title = { Text(stringResource(R.string.settings_security_timeout_title)) },
            text = {
                Column {
                    LOCK_TIMEOUT_OPTIONS_MINUTES.forEach { minutes ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showLockTimeoutDialog = false
                                    if (minutes != lockTimeoutMinutes) lockViewModel.setLockTimeoutMinutes(minutes)
                                },
                        ) {
                            RadioButton(
                                selected = lockTimeoutMinutes == minutes,
                                onClick = {
                                    showLockTimeoutDialog = false
                                    if (minutes != lockTimeoutMinutes) lockViewModel.setLockTimeoutMinutes(minutes)
                                },
                            )
                            Text(stringResource(lockTimeoutLabelRes(minutes)))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLockTimeoutDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
