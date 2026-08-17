package com.hushbox.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.hushbox.app.R

/** Экран «Настройки → Безопасность» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.SettingsSecurity]).
 * TODO: наполняется в следующем шаге разбиения SettingsScreen. */
@Composable
fun SettingsSecurityScreen(
    onBackClick: () -> Unit,
    onRequestBiometricConfirmation: (onSuccess: () -> Unit) -> Unit,
) {
    ScreenScaffold(
        title = stringResource(R.string.settings_security_title),
        onMenuClick = onBackClick,
        showBackArrow = true,
    ) { }
}
