package com.hushbox.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Порядок приоритетов между верхнеуровневыми экранами MainActivity — вынесен из
 * MainActivity.onCreate (см. [AppStartupCoordinator]) именно ради того, чтобы этот порядок можно
 * было проверить без Compose/Activity.
 */
class AppStartupCoordinatorTest {

    private fun resolve(
        isResolvingLaunchTarget: Boolean = false,
        isOnboardingCompleted: Boolean = true,
        lockEnabled: Boolean = false,
        isUnlocked: Boolean = true,
        isBackupRestoreCodeNeeded: Boolean = false,
        isAccessGranted: Boolean = true,
    ) = AppStartupCoordinator.resolveTopLevelScreen(
        isResolvingLaunchTarget = isResolvingLaunchTarget,
        isOnboardingCompleted = isOnboardingCompleted,
        lockEnabled = lockEnabled,
        isUnlocked = isUnlocked,
        isBackupRestoreCodeNeeded = isBackupRestoreCodeNeeded,
        isAccessGranted = isAccessGranted,
    )

    @Test
    fun `resolving the launch target always wins, regardless of everything else`() {
        assertEquals(
            TopLevelScreen.Loading,
            resolve(isResolvingLaunchTarget = true, lockEnabled = true, isUnlocked = false, isBackupRestoreCodeNeeded = true, isOnboardingCompleted = false, isAccessGranted = false),
        )
    }

    @Test
    fun `an enabled, not-yet-unlocked PIN lock wins over backup restore and permission once onboarding is done`() {
        assertEquals(
            TopLevelScreen.Lock,
            resolve(lockEnabled = true, isUnlocked = false, isBackupRestoreCodeNeeded = true, isAccessGranted = false),
        )
    }

    @Test
    fun `the PIN lock does not apply before onboarding is completed`() {
        assertEquals(
            TopLevelScreen.Onboarding,
            resolve(lockEnabled = true, isUnlocked = false, isOnboardingCompleted = false),
        )
    }

    @Test
    fun `a needed backup restore code wins over onboarding and permission`() {
        assertEquals(
            TopLevelScreen.RestoreBackup,
            resolve(isBackupRestoreCodeNeeded = true, isOnboardingCompleted = false, isAccessGranted = false),
        )
    }

    @Test
    fun `onboarding shows before notification access is checked`() {
        assertEquals(TopLevelScreen.Onboarding, resolve(isOnboardingCompleted = false, isAccessGranted = false))
        assertEquals(TopLevelScreen.Onboarding, resolve(isOnboardingCompleted = false, isAccessGranted = true))
    }

    @Test
    fun `main shows once onboarding is done and access is granted`() {
        assertEquals(TopLevelScreen.Main, resolve(isAccessGranted = true))
    }

    @Test
    fun `permission screen shows once onboarding is done but access is not granted`() {
        assertEquals(TopLevelScreen.Permission, resolve(isAccessGranted = false))
    }
}
