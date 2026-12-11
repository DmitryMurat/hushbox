package com.hushbox.app.security

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppLockViewModelTest {

    private lateinit var store: AppLockStore
    private lateinit var viewModel: AppLockViewModel

    @Before
    fun setUp() {
        BiometricAvailability.resetForTesting()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("hushbox_app_lock", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        store = AppLockStore(context)
        viewModel = AppLockViewModel(store, context)
    }

    @Test
    fun `isUnlocked starts false`() = runTest {
        assertFalse(viewModel.isUnlocked.first())
    }

    @Test
    fun `verifyPin with the correct PIN unlocks the session`() = runTest {
        store.setPin("1234")

        val result = viewModel.verifyPin("1234")

        assertTrue(result)
        assertTrue(viewModel.isUnlocked.first())
    }

    @Test
    fun `verifyPin with a wrong PIN keeps the session locked`() = runTest {
        store.setPin("1234")

        val result = viewModel.verifyPin("0000")

        assertFalse(result)
        assertFalse(viewModel.isUnlocked.first())
    }

    @Test
    fun `verifyPin stops unlocking with the correct PIN once the store's cooldown kicks in`() = runTest {
        store.setPin("1234")
        repeat(PIN_COOLDOWN_ATTEMPT_THRESHOLD + 1) { viewModel.verifyPin("0000") }

        assertFalse(viewModel.verifyPin("1234"))
        assertFalse(viewModel.isUnlocked.first())
        assertTrue(viewModel.cooldownRemainingMillis() > 0)
    }

    @Test
    fun `cooldownRemainingMillis reflects the underlying store`() = runTest {
        store.setPin("1234")

        assertEquals(store.cooldownRemainingMillis(), viewModel.cooldownRemainingMillis())
    }

    @Test
    fun `markUnlockedByBiometric unlocks the session`() = runTest {
        store.setPin("1234")

        viewModel.markUnlockedByBiometric()

        assertTrue(viewModel.isUnlocked.first())
    }

    @Test
    fun `shouldShowLockScreen is false when lock is not enabled`() {
        assertFalse(viewModel.shouldShowLockScreen())
    }

    @Test
    fun `shouldShowLockScreen is true when lock is enabled and session is not unlocked`() = runTest {
        store.setPin("1234")

        assertTrue(viewModel.shouldShowLockScreen())
    }

    @Test
    fun `shouldShowLockScreen is false once unlocked`() = runTest {
        store.setPin("1234")
        viewModel.verifyPin("1234")

        assertFalse(viewModel.shouldShowLockScreen())
    }

    @Test
    fun `onAppForegrounded with timeout 0 relocks after any time in background`() = runTest {
        store.setPin("1234")
        store.setLockTimeoutMinutes(0)
        viewModel.verifyPin("1234")

        viewModel.onAppBackgrounded(nowMillis = 1_000L)
        viewModel.onAppForegrounded(nowMillis = 1_500L)

        assertFalse(viewModel.isUnlocked.first())
    }

    @Test
    fun `onAppForegrounded before the configured timeout keeps the session unlocked`() = runTest {
        store.setPin("1234")
        store.setLockTimeoutMinutes(30)
        viewModel.verifyPin("1234")

        val backgroundedAt = 0L
        viewModel.onAppBackgrounded(nowMillis = backgroundedAt)
        viewModel.onAppForegrounded(nowMillis = backgroundedAt + 10 * 60_000)

        assertTrue(viewModel.isUnlocked.first())
    }

    @Test
    fun `onAppForegrounded past the configured timeout relocks the session`() = runTest {
        store.setPin("1234")
        store.setLockTimeoutMinutes(30)
        viewModel.verifyPin("1234")

        val backgroundedAt = 0L
        viewModel.onAppBackgrounded(nowMillis = backgroundedAt)
        viewModel.onAppForegrounded(nowMillis = backgroundedAt + 30 * 60_000)

        assertFalse(viewModel.isUnlocked.first())
    }

    @Test
    fun `onAppForegrounded without a prior onAppBackgrounded call is a no-op`() = runTest {
        store.setPin("1234")
        viewModel.verifyPin("1234")

        viewModel.onAppForegrounded(nowMillis = System.currentTimeMillis())

        assertTrue(viewModel.isUnlocked.first())
    }

    @Test
    fun `recreating the ViewModel within the timeout keeps the session unlocked`() = runTest {
        // Эмулирует смерть процесса между уходом в фон и возвратом: новый ViewModel создаётся
        // поверх того же (персистентного) store, а не переиспользует старый инстанс.
        store.setPin("1234")
        store.setLockTimeoutMinutes(30)
        viewModel.verifyPin("1234")
        viewModel.onAppBackgrounded(nowMillis = System.currentTimeMillis() - 10 * 60_000)

        val recreatedViewModel = AppLockViewModel(store, ApplicationProvider.getApplicationContext())

        assertTrue(recreatedViewModel.isUnlocked.first())
    }

    @Test
    fun `recreating the ViewModel past the timeout relocks the session`() = runTest {
        store.setPin("1234")
        store.setLockTimeoutMinutes(30)
        viewModel.verifyPin("1234")
        viewModel.onAppBackgrounded(nowMillis = System.currentTimeMillis() - 31 * 60_000)

        val recreatedViewModel = AppLockViewModel(store, ApplicationProvider.getApplicationContext())

        assertFalse(recreatedViewModel.isUnlocked.first())
    }

    @Test
    fun `recreating the ViewModel with timeout 0 always relocks the session`() = runTest {
        store.setPin("1234")
        store.setLockTimeoutMinutes(0)
        viewModel.verifyPin("1234")
        viewModel.onAppBackgrounded(nowMillis = System.currentTimeMillis())

        val recreatedViewModel = AppLockViewModel(store, ApplicationProvider.getApplicationContext())

        assertFalse(recreatedViewModel.isUnlocked.first())
    }

    @Test
    fun `setPin persists the PIN and unlocks the session`() = runTest {
        viewModel.setPin("1234")

        assertTrue(store.isPinSet())
        assertTrue(store.verifyPin("1234"))
        assertTrue(viewModel.isUnlocked.first())
    }

    @Test
    fun `isPinSet reflects the underlying store`() = runTest {
        assertFalse(viewModel.isPinSet())

        store.setPin("1234")

        assertTrue(viewModel.isPinSet())
    }

    @Test
    fun `lockEnabled and biometricEnabled expose the underlying store flows`() = runTest {
        assertEquals(store.lockEnabled.first(), viewModel.lockEnabled.first())
        assertEquals(store.biometricEnabled.first(), viewModel.biometricEnabled.first())
    }

    @Test
    fun `disableLock clears the PIN in the underlying store`() = runTest {
        store.setPin("1234")

        viewModel.disableLock()

        assertFalse(store.lockEnabled.first())
        assertFalse(store.verifyPin("1234"))
        assertFalse(viewModel.isPinSet())
    }

    @Test
    fun `setBiometricEnabled persists the value in the underlying store`() = runTest {
        store.setPin("1234")

        viewModel.setBiometricEnabled(true)

        assertTrue(store.biometricEnabled.first())
    }

    @Test
    fun `setBiometricEnabled true is ignored when no PIN is set`() = runTest {
        viewModel.setBiometricEnabled(true)

        assertFalse(store.biometricEnabled.first())
    }

    @Test
    fun `setLockTimeoutMinutes persists the value in the underlying store`() = runTest {
        viewModel.setLockTimeoutMinutes(30)

        assertEquals(30, store.lockTimeoutMinutes.first())
        assertEquals(30, viewModel.lockTimeoutMinutes.first())
    }
}
