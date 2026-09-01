package com.hushbox.app.di

import com.hushbox.app.data.local.SqlCipherNative
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Регрессия: statusNotifier()/retentionRunner()/backupSnapshotRunner() при первом обращении
 * конструируют AppDatabase (Keystore-операции + миграция файла на диске) — если бы startBackgroundWork
 * вызывал их синхронно, а не внутри launch на applicationScope, это блокировало бы поток вызова
 * (в реальном приложении — главный поток Application.onCreate()).
 */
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
