package com.hushbox.app.di

import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Регрессия: statusNotifier()/retentionRunner()/backupSnapshotRunner() при первом обращении
 * конструируют AppDatabase (Keystore-операции + миграция файла на диске) — если бы startBackgroundWork
 * вызывал их синхронно, а не внутри launch на applicationScope, это блокировало бы поток вызова
 * (в реальном приложении — главный поток Application.onCreate()).
 */
class AppEntryPointTest {

    @Test
    fun `start callbacks are not invoked before the scope's dispatcher runs them`() = runTest {
        val calls = mutableListOf<String>()

        startBackgroundWork(
            scope = this,
            initializeFirebase = { calls += "firebase" },
            startStatusNotifier = { calls += "status" },
            startRetentionRunner = { calls += "retention" },
            startBackupSnapshotRunner = { calls += "backup" },
            startSnoozeAlarmScheduler = { calls += "snooze" },
            startQueuedImportantNotifier = { calls += "queuedImportant" },
            startQuietModeScheduleEndScheduler = { calls += "scheduleEnd" },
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
            startStatusNotifier = { calls += "status" },
            startRetentionRunner = { calls += "retention" },
            startBackupSnapshotRunner = { calls += "backup" },
            startSnoozeAlarmScheduler = { calls += "snooze" },
            startQueuedImportantNotifier = { calls += "queuedImportant" },
            startQuietModeScheduleEndScheduler = { calls += "scheduleEnd" },
            syncQuietModeSchedule = { calls += "quietSchedule" },
            syncAutostartComponentState = { calls += "autostart" },
        )

        advanceUntilIdle()

        assertEquals(listOf("firebase", "status", "retention", "backup", "snooze", "queuedImportant", "scheduleEnd", "quietSchedule", "autostart"), calls)
    }

    @Test
    fun `firebase is initialized before any other background work`() = runTest {
        val calls = mutableListOf<String>()

        startBackgroundWork(
            scope = this,
            initializeFirebase = { calls += "firebase" },
            startStatusNotifier = { calls += "status" },
            startRetentionRunner = { calls += "retention" },
            startBackupSnapshotRunner = { calls += "backup" },
            startSnoozeAlarmScheduler = { calls += "snooze" },
            startQueuedImportantNotifier = { calls += "queuedImportant" },
            startQuietModeScheduleEndScheduler = { calls += "scheduleEnd" },
            syncQuietModeSchedule = { calls += "quietSchedule" },
            syncAutostartComponentState = { calls += "autostart" },
        )

        advanceUntilIdle()

        assertEquals("firebase", calls.first())
    }
}
