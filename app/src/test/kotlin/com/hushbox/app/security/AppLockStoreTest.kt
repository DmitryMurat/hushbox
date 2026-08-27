package com.hushbox.app.security

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
    fun `verifyPin returns true for the correct PIN`() = runTest {
        store.setPin("1234")

        assertTrue(store.verifyPin("1234"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `setPin and verifyPin complete without pumping Dispatchers Main`() = kotlinx.coroutines.runBlocking {
        // Если PBKDF2 шёл бы на Main, этот тест повис бы: pausedMain никогда не крутится.
        val pausedMain = StandardTestDispatcher()
        Dispatchers.setMain(pausedMain)
        try {
            store.setPin("1234")
            assertTrue(store.isPinSet())
            assertTrue(store.verifyPin("1234"))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `verifyPin returns false for a wrong PIN`() = runTest {
        store.setPin("1234")

        assertFalse(store.verifyPin("0000"))
    }

    @Test
    fun `verifyPin returns false when no PIN was ever set`() = runTest {
        assertFalse(store.verifyPin("1234"))
    }

    @Test
    fun `cooldownRemainingMillis is 0 before any failed attempt`() = runTest {
        store.setPin("1234")

        assertEquals(0L, store.cooldownRemainingMillis())
    }

    @Test
    fun `the first PIN_COOLDOWN_ATTEMPT_THRESHOLD failed attempts do not trigger a cooldown`() = runTest {
        store.setPin("1234")

        repeat(PIN_COOLDOWN_ATTEMPT_THRESHOLD) {
            assertFalse(store.verifyPin("0000", now = 1_000L))
        }

        assertEquals(0L, store.cooldownRemainingMillis(now = 1_000L))
    }

    @Test
    fun `the failed attempt right after the threshold still goes through immediately but starts a cooldown for the next one`() = runTest {
        store.setPin("1234")
        repeat(PIN_COOLDOWN_ATTEMPT_THRESHOLD) { store.verifyPin("0000", now = 1_000L) }

        // Ещё одна (6-я) неудачная попытка — не заблокирована сама, паузы для неё ещё не было.
        assertFalse(store.verifyPin("0000", now = 1_000L))
        assertEquals(PIN_COOLDOWN_MILLIS, store.cooldownRemainingMillis(now = 1_000L))
    }

    @Test
    fun `an attempt made while the cooldown is active is rejected even with the correct PIN, without a real check`() = runTest {
        store.setPin("1234")
        repeat(PIN_COOLDOWN_ATTEMPT_THRESHOLD + 1) { store.verifyPin("0000", now = 1_000L) }

        assertFalse(store.verifyPin("1234", now = 1_000L))
    }

    @Test
    fun `verifyPin succeeds again once the cooldown has elapsed`() = runTest {
        store.setPin("1234")
        repeat(PIN_COOLDOWN_ATTEMPT_THRESHOLD + 1) { store.verifyPin("0000", now = 1_000L) }

        assertTrue(store.verifyPin("1234", now = 1_000L + PIN_COOLDOWN_MILLIS))
    }

    @Test
    fun `a successful verifyPin resets the failed-attempt counter and any pending cooldown`() = runTest {
        store.setPin("1234")
        repeat(PIN_COOLDOWN_ATTEMPT_THRESHOLD + 1) { store.verifyPin("0000", now = 1_000L) }

        assertTrue(store.verifyPin("1234", now = 1_000L + PIN_COOLDOWN_MILLIS))
        assertEquals(0L, store.cooldownRemainingMillis(now = 1_000L + PIN_COOLDOWN_MILLIS))

        // После сброса снова доступны PIN_COOLDOWN_ATTEMPT_THRESHOLD попыток без паузы.
        repeat(PIN_COOLDOWN_ATTEMPT_THRESHOLD) {
            assertFalse(store.verifyPin("0000", now = 2_000L))
        }
        assertEquals(0L, store.cooldownRemainingMillis(now = 2_000L))
    }

    @Test
    fun `each subsequent failed attempt past the threshold reapplies the same fixed pause, not an exponential one`() = runTest {
        store.setPin("1234")
        repeat(PIN_COOLDOWN_ATTEMPT_THRESHOLD + 1) { store.verifyPin("0000", now = 1_000L) }
        // Пауза истекла — следующая (тоже неудачная) попытка снова доходит до реальной проверки
        // и заново включает ту же самую паузу в PIN_COOLDOWN_MILLIS, а не бОльшую.
        store.verifyPin("0000", now = 1_000L + PIN_COOLDOWN_MILLIS)

        assertEquals(PIN_COOLDOWN_MILLIS, store.cooldownRemainingMillis(now = 1_000L + PIN_COOLDOWN_MILLIS))
    }

    @Test
    fun `disableLock clears any pending cooldown`() = runTest {
        store.setPin("1234")
        repeat(PIN_COOLDOWN_ATTEMPT_THRESHOLD + 1) { store.verifyPin("0000", now = 1_000L) }

        store.disableLock()

        assertEquals(0L, store.cooldownRemainingMillis(now = 1_000L))
    }

    @Test
    fun `setPin twice invalidates the previous PIN`() = runTest {
        store.setPin("1234")
        store.setPin("5678")

        assertFalse(store.verifyPin("1234"))
        assertTrue(store.verifyPin("5678"))
    }

    @Test
    fun `setPin clears any pending cooldown from the previous PIN`() = runTest {
        store.setPin("1234")
        repeat(PIN_COOLDOWN_ATTEMPT_THRESHOLD + 1) { store.verifyPin("0000", now = 1_000L) }

        store.setPin("5678")

        assertEquals(0L, store.cooldownRemainingMillis(now = 1_000L))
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
