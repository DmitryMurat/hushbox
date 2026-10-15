package com.hushbox.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.hushbox.app.R

/** Экран «Настройки» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.Settings]) — список
 * категорий, переход в каждую — push на соответствующий подэкран (см. MainScreen):
 * [SettingsGeneralScreen], [SettingsNotificationsScreen], [SettingsWidgetsScreen], [SettingsSecurityScreen]. */
@Composable
fun SettingsScreen(
    onOpenGeneral: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenQuietMode: () -> Unit,
    onOpenWidgets: () -> Unit,
    onOpenSecurity: () -> Unit,
    onMenuClick: () -> Unit,
) {
    ScreenScaffold(
        title = stringResource(R.string.screen_settings),
        onMenuClick = onMenuClick,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize(),
        ) {
            SettingsClickableRow(
                title = stringResource(R.string.settings_general_title),
                onClick = onOpenGeneral,
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_notifications_title),
                onClick = onOpenNotifications,
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_quiet_mode_title),
                onClick = onOpenQuietMode,
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_widgets_title),
                onClick = onOpenWidgets,
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_security_title),
                onClick = onOpenSecurity,
            )
        }
    }
}
