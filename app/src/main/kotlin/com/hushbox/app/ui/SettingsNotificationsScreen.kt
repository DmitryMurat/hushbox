package com.hushbox.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.hushbox.app.R

/** Экран «Настройки → Уведомления» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.SettingsNotifications]).
 * TODO: наполняется в следующем шаге разбиения SettingsScreen. */
@Composable
fun SettingsNotificationsScreen(
    onBackClick: () -> Unit,
) {
    ScreenScaffold(
        title = stringResource(R.string.settings_notifications_title),
        onMenuClick = onBackClick,
        showBackArrow = true,
    ) { }
}
