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
class AppLockStoreTest {

    private lateinit var store: AppLockStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Робелектрик может переиспользовать файл SharedPreferences между тестовыми методами.
        context.getSharedPreferences("hushbox_app_lock", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        store = AppLockStore(context)
    }

    @Test
    fun `lockEnabled defaults to false before any PIN was ever set`() = runTest {
        assertEquals(false, store.lockEnabled.first())
        assertFalse(store.isPinSet())
    }

    @Test
    fun `setPin enables lock and marks PIN as set`() = runTest {
        store.setPin("1234")

        assertTrue(store.lockEnabled.first())
        assertTrue(store.isPinSet())
    }

    @Test
    fun `verifyPin returns true for the correct PIN`() {
        store.setPin("1234")

        assertTrue(store.verifyPin("1234"))
    }

    @Test
    fun `verifyPin returns false for a wrong PIN`() {
        store.setPin("1234")

        assertFalse(store.verifyPin("0000"))
    }

    @Test
    fun `verifyPin returns false when no PIN was ever set`() {
        assertFalse(store.verifyPin("1234"))
    }

    @Test
    fun `setPin twice invalidates the previous PIN`() {
        store.setPin("1234")
        store.setPin("5678")

        assertFalse(store.verifyPin("1234"))
        assertTrue(store.verifyPin("5678"))
    }

    @Test
    fun `disableLock clears PIN and biometric flag`() = runTest {
        store.setPin("1234")
        store.setBiometricEnabled(true)

        store.disableLock()

        assertEquals(false, store.lockEnabled.first())
        assertEquals(false, store.biometricEnabled.first())
        assertFalse(store.isPinSet())
        assertFalse(store.verifyPin("1234"))
    }

    @Test
    fun `setBiometricEnabled is ignored when no PIN is set`() = runTest {
        store.setBiometricEnabled(true)

        assertEquals(false, store.biometricEnabled.first())
    }

    @Test
    fun `setBiometricEnabled true takes effect once a PIN is set`() = runTest {
        store.setPin("1234")

        store.setBiometricEnabled(true)

        assertTrue(store.biometricEnabled.first())
    }

    @Test
    fun `lockTimeoutMinutes defaults to DEFAULT_LOCK_TIMEOUT_MINUTES`() = runTest {
        assertEquals(DEFAULT_LOCK_TIMEOUT_MINUTES, store.lockTimeoutMinutes.first())
    }

    @Test
    fun `setLockTimeoutMinutes updates lockTimeoutMinutes`() = runTest {
        store.setLockTimeoutMinutes(30)

        assertEquals(30, store.lockTimeoutMinutes.first())
    }
}
