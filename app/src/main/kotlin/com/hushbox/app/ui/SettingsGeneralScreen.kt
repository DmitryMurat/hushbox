package com.hushbox.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.hushbox.app.R

/** Экран «Настройки → Общие» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.SettingsGeneral]).
 * TODO: наполняется в следующем шаге разбиения SettingsScreen. */
@Composable
fun SettingsGeneralScreen(
    onBackClick: () -> Unit,
) {
    ScreenScaffold(
        title = stringResource(R.string.settings_general_title),
        onMenuClick = onBackClick,
        showBackArrow = true,
    ) { }
}
