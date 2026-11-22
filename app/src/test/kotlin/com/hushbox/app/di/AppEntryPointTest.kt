package com.hushbox.app.di

import com.hushbox.app.data.local.SqlCipherNative
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Регрессия: statusNotifier()/retentionRunner()/backupSnapshotRunner() при первом обращении
 * конструируют AppDatabase (Keystore-операции + миграция файла на диске) — если бы startBackgroundWork
 * вызывал их синхронно, а не внутри launch на applicationScope, это блокировало бы поток вызова
 * (в реальном приложении — главный поток Application.onCreate()).
 */
@RunWith(RobolectricTestRunner::class)
class AppEntryPointTest {

    @Before
    fun setUp() {
        SqlCipherNative.resetForTesting()
        SqlCipherNative.markAvailableForTesting()
    }

    @After
    fun tearDown() {
        SqlCipherNative.resetForTesting()
    }

    @Test
    fun `startBackgroundWork does nothing when SQLCipher is unavailable`() = runTest {
        SqlCipherNative.resetForTesting()
        SqlCipherNative.markUnavailableForTesting()
        val calls = mutableListOf<String>()

        startBackgroundWork(
            scope = this,
            initializeFirebase = { calls += "firebase" },
            resetOnboardingIfDbKeyLost = { calls += "resetOnboarding" },
            startStatusNotifier = { calls += "status" },
            startRetentionRunner = { calls += "retention" },
            startBackupSnapshotRunner = { calls += "backup" },
            startSnoozeAlarmScheduler = { calls += "snooze" },
            startQueuedImportantNotifier = { calls += "queuedImportant" },
            startQuietModeScheduleEndScheduler = { calls += "scheduleEnd" },
            startMidnightRolloverScheduler = { calls += "midnightRollover" },
            syncQuietModeSchedule = { calls += "quietSchedule" },
            syncAutostartComponentState = { calls += "autostart" },
        )

        advanceUntilIdle()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `start callbacks are not invoked before the scope's dispatcher runs them`() = runTest {
        val calls = mutableListOf<String>()

        startBackgroundWork(
            scope = this,
            initializeFirebase = { calls += "firebase" },
            resetOnboardingIfDbKeyLost = { calls += "resetOnboarding" },
            startStatusNotifier = { calls += "status" },
            startRetentionRunner = { calls += "retention" },
            startBackupSnapshotRunner = { calls += "backup" },
            startSnoozeAlarmScheduler = { calls += "snooze" },
            startQueuedImportantNotifier = { calls += "queuedImportant" },
            startQuietModeScheduleEndScheduler = { calls += "scheduleEnd" },
            startMidnightRolloverScheduler = { calls += "midnightRollover" },
            syncQuietModeSchedule = { calls += "quietSchedule" },
            syncAutostartComponentState = { calls += "autostart" },
        )

        // launch() лишь планирует корутину — на этом test-диспетчере она ещё не выполнена.
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `start callbacks run in order once the scope's dispatcher executes the coroutine`() = runTest {
        val calls = mutableListOf<String>()

        startBackgroundWork(
            scope = this,
            initializeFirebase = { calls += "firebase" },
            resetOnboardingIfDbKeyLost = { calls += "resetOnboarding" },
            startStatusNotifier = { calls += "status" },
            startRetentionRunner = { calls += "retention" },
            startBackupSnapshotRunner = { calls += "backup" },
            startSnoozeAlarmScheduler = { calls += "snooze" },
            startQueuedImportantNotifier = { calls += "queuedImportant" },
            startQuietModeScheduleEndScheduler = { calls += "scheduleEnd" },
            startMidnightRolloverScheduler = { calls += "midnightRollover" },
            syncQuietModeSchedule = { calls += "quietSchedule" },
            syncAutostartComponentState = { calls += "autostart" },
        )

        advanceUntilIdle()

        assertEquals(listOf("firebase", "resetOnboarding", "status", "retention", "backup", "snooze", "queuedImportant", "scheduleEnd", "midnightRollover", "quietSchedule", "autostart"), calls)
    }

    @Test
    fun `firebase is initialized before any other background work`() = runTest {
        val calls = mutableListOf<String>()

        startBackgroundWork(
            scope = this,
            initializeFirebase = { calls += "firebase" },
            resetOnboardingIfDbKeyLost = { calls += "resetOnboarding" },
            startStatusNotifier = { calls += "status" },
            startRetentionRunner = { calls += "retention" },
            startBackupSnapshotRunner = { calls += "backup" },
            startSnoozeAlarmScheduler = { calls += "snooze" },
            startQueuedImportantNotifier = { calls += "queuedImportant" },
            startQuietModeScheduleEndScheduler = { calls += "scheduleEnd" },
            startMidnightRolloverScheduler = { calls += "midnightRollover" },
            syncQuietModeSchedule = { calls += "quietSchedule" },
            syncAutostartComponentState = { calls += "autostart" },
        )

        advanceUntilIdle()

        assertEquals("firebase", calls.first())
    }

    @Test
    fun `applicationScope is resolved only inside the startup schedule, not on the caller`() {
        var resolved = false
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher())
        val entryPoint = entryPointResolvingScope {
            resolved = true
            scope
        }
        var scheduled = false

        entryPoint.startBackgroundWorkOffCallerThread(RuntimeEnvironment.getApplication()) { block ->
            assertFalse(resolved)
            scheduled = true
            block()
        }

        assertTrue(scheduled)
        assertTrue(resolved)
        scope.cancel()
    }

    @Test
    fun `default startup thread resolves work off the caller`() {
        val caller = Thread.currentThread()
        val resolvedOn = AtomicReference<Thread>()
        val done = CountDownLatch(1)
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher())
        val entryPoint = entryPointResolvingScope {
            resolvedOn.set(Thread.currentThread())
            done.countDown()
            scope
        }

        entryPoint.startBackgroundWorkOffCallerThread(RuntimeEnvironment.getApplication())

        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertNotEquals(caller, resolvedOn.get())
        assertEquals(STARTUP_THREAD_NAME, resolvedOn.get().name)
        scope.cancel()
    }

    @Test
    fun `resetOnboardingIfDbKeyLost clears onboarding only when the key-lost flag is set`() {
        val set = mutableListOf<Boolean>()
        resetOnboardingIfDbKeyLost(consumeKeyLostFlag = { true }, setOnboardingCompleted = { set += it })
        assertEquals(listOf(false), set)
    }

    @Test
    fun `resetOnboardingIfDbKeyLost leaves onboarding untouched when the flag is not set`() {
        val set = mutableListOf<Boolean>()
        resetOnboardingIfDbKeyLost(consumeKeyLostFlag = { false }, setOnboardingCompleted = { set += it })
        assertEquals(emptyList<Boolean>(), set)
    }
}

private fun entryPointResolvingScope(resolve: () -> CoroutineScope): AppEntryPoint =
    Proxy.newProxyInstance(
        AppEntryPoint::class.java.classLoader,
        arrayOf(AppEntryPoint::class.java),
    ) { _, method, _ ->
        if (method.name == "applicationScope") resolve() else error(method.name)
    } as AppEntryPoint
