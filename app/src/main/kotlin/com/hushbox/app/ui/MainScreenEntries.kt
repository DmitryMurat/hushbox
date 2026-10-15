package com.hushbox.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import com.hushbox.app.security.AppLockViewModel
import com.hushbox.app.ui.nav.HushboxDestination

/**
 * Регистрация всех экранов [MainScreen] в [EntryProviderScope] (вызывается внутри
 * `entryProvider { }`) — вынесена из [MainScreen] отдельной функцией, чтобы сам `MainScreen` не
 * разрастался списком экранов при добавлении новых пунктов меню/подэкранов.
 */
internal fun EntryProviderScope<NavKey>.mainScreenNavEntries(
    backStack: NavBackStack<NavKey>,
    launchTarget: State<LaunchTarget?>,
    feedViewModel: NotificationFeedViewModel,
    settingsViewModel: SettingsViewModel,
    settingsQuietModeViewModel: SettingsQuietModeViewModel,
    backupViewModel: BackupViewModel,
    lockViewModel: AppLockViewModel,
    mainViewModel: MainViewModel,
    onRequestBiometricConfirmation: (onSuccess: () -> Unit) -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenFeedback: () -> Unit,
) {
    entry<HushboxDestination.Main> {
        // Читаем snapshot-state внутри контента NavEntry: rememberDecoratedNavEntries кэширует
        // сам NavEntry по back stack, и захваченный launchTarget с первой композиции (обычно null)
        // больше не обновляется при тапе по шторке.
        val target = launchTarget.value
        TodayScreen(
            viewModel = feedViewModel,
            initialPriority = target?.priority
                ?: mainViewModel.shadeOpenPriority
                ?: mainViewModel.lastTabPriority,
            // launchTarget.id уникален для каждого события открытия из шторки — в
            // отличие от initialPriority, который при двух подряд идущих открытиях на
            // одну и ту же вкладку («Скрытые») не меняется и не заставит эффекты в
            // TodayScreen (переключение страницы, скролл к началу) перезапуститься.
            openToken = target?.id ?: mainViewModel.shadeOpenToken,
            onOpenConsumed = { token ->
                (token as? Int)?.let { mainViewModel.consumeShadeOpen(it) }
            },
            onTabSelected = { priority -> mainViewModel.recordTab(priority) },
            onMenuClick = onOpenDrawer,
        )
    }
    entry<HushboxDestination.Statistics> {
        ScreenScaffold(title = screenLabel(HushboxDestination.Statistics), onMenuClick = onOpenDrawer) { paddingValues ->
            StatisticsScreen(modifier = Modifier.padding(paddingValues))
        }
    }
    entry<HushboxDestination.Rules> {
        val snackbarHostState = remember { SnackbarHostState() }
        ScreenScaffold(
            title = screenLabel(HushboxDestination.Rules),
            onMenuClick = onOpenDrawer,
            snackbarHost = { HushboxSnackbarHost(snackbarHostState) },
        ) { paddingValues ->
            RulesScreen(modifier = Modifier.padding(paddingValues), snackbarHostState = snackbarHostState)
        }
    }
    entry<HushboxDestination.History> {
        val snackbarHostState = remember { SnackbarHostState() }
        ScreenScaffold(
            title = screenLabel(HushboxDestination.History),
            onMenuClick = onOpenDrawer,
            snackbarHost = { HushboxSnackbarHost(snackbarHostState) },
        ) { paddingValues ->
            HistoryScreen(modifier = Modifier.padding(paddingValues), snackbarHostState = snackbarHostState)
        }
    }
    entry<HushboxDestination.Favorites> {
        val snackbarHostState = remember { SnackbarHostState() }
        ScreenScaffold(
            title = screenLabel(HushboxDestination.Favorites),
            onMenuClick = onOpenDrawer,
            snackbarHost = { HushboxSnackbarHost(snackbarHostState) },
        ) { paddingValues ->
            FavoritesScreen(modifier = Modifier.padding(paddingValues), snackbarHostState = snackbarHostState)
        }
    }
    entry<HushboxDestination.Settings> {
        SettingsScreen(
            onOpenGeneral = { backStack.add(HushboxDestination.SettingsGeneral) },
            onOpenNotifications = { backStack.add(HushboxDestination.SettingsNotifications) },
            onOpenQuietMode = { backStack.add(HushboxDestination.SettingsQuietMode) },
            onOpenWidgets = { backStack.add(HushboxDestination.SettingsWidgets) },
            onOpenSecurity = { backStack.add(HushboxDestination.SettingsSecurity) },
            onMenuClick = onOpenDrawer,
        )
    }
    entry<HushboxDestination.SettingsGeneral> {
        SettingsGeneralScreen(
            viewModel = settingsViewModel,
            backupViewModel = backupViewModel,
            onBackClick = { backStack.popUnlessLast() },
        )
    }
    entry<HushboxDestination.SettingsNotifications> {
        SettingsNotificationsScreen(viewModel = settingsViewModel, onBackClick = { backStack.popUnlessLast() })
    }
    entry<HushboxDestination.SettingsQuietMode> {
        SettingsQuietModeScreen(viewModel = settingsQuietModeViewModel, onBackClick = { backStack.popUnlessLast() })
    }
    entry<HushboxDestination.SettingsWidgets> {
        SettingsWidgetsScreen(
            viewModel = hiltViewModel(),
            onBackClick = { backStack.popUnlessLast() },
        )
    }
    entry<HushboxDestination.SettingsSecurity> {
        SettingsSecurityScreen(
            lockViewModel = lockViewModel,
            onRequestBiometricConfirmation = onRequestBiometricConfirmation,
            onBackClick = { backStack.popUnlessLast() },
        )
    }
    entry<HushboxDestination.Debug> {
        val snackbarHostState = remember { SnackbarHostState() }
        DebugScreen(onMenuClick = onOpenDrawer, snackbarHostState = snackbarHostState)
    }
    entry<HushboxDestination.About> {
        ScreenScaffold(title = screenLabel(HushboxDestination.About), onMenuClick = onOpenDrawer) { paddingValues ->
            AboutScreen(paddingValues = paddingValues, onFeedbackClick = onOpenFeedback)
        }
    }
    entry<HushboxDestination.Feedback> {
        FeedbackScreen(
            onBackClick = { backStack.popUnlessLast() },
            onFeedbackSent = { backStack.popUnlessLast() },
        )
    }
}
