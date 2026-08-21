package com.hushbox.app.ui

/** Верхнеуровневое состояние контента MainActivity — ключ для Crossfade между экранами. */
enum class TopLevelScreen { Loading, Lock, RestoreBackup, Onboarding, Main, Permission }

/**
 * Вычисляет [TopLevelScreen] по текущему состоянию приложения — вынесено из MainActivity.onCreate
 * в чистую функцию, чтобы порядок приоритетов между экранами (лок закрывает всё, бэкап-рестор
 * закрывает онбординг и т.д.) можно было протестировать отдельно от Compose/Activity-обвязки.
 */
object AppStartupCoordinator {
    fun resolveTopLevelScreen(
        isResolvingLaunchTarget: Boolean,
        isOnboardingCompleted: Boolean,
        lockEnabled: Boolean,
        isUnlocked: Boolean,
        isBackupRestoreCodeNeeded: Boolean,
        isAccessGranted: Boolean,
    ): TopLevelScreen = when {
        isResolvingLaunchTarget -> TopLevelScreen.Loading
        isOnboardingCompleted && lockEnabled && !isUnlocked -> TopLevelScreen.Lock
        isBackupRestoreCodeNeeded -> TopLevelScreen.RestoreBackup
        !isOnboardingCompleted -> TopLevelScreen.Onboarding
        isAccessGranted -> TopLevelScreen.Main
        else -> TopLevelScreen.Permission
    }
}
