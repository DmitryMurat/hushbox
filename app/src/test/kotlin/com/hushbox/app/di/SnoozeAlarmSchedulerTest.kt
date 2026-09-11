package com.hushbox.app.di

import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.testutil.peekNext
import com.hushbox.app.testutil.scheduledTriggerAtMs
import com.hushbox.app.testutil.shadowAlarmManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
class SnoozeAlarmSchedulerTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var schedulerScope: CoroutineScope
    private lateinit var scheduler: SnoozeAlarmScheduler

    @Before
    fun setUp() {
        context.resetHushboxSettingsStorage()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        val classifierDataRepository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
        database.notificationEventDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            database.contentAffinityDao(), database.senderAffinityDao(),
        )
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierDataRepository,
        )
        processingStateStore = context.processingStateStore()
        schedulerScope = CoroutineScope(SupervisorJob())
        scheduler = SnoozeAlarmScheduler(context, repository, processingStateStore, schedulerScope)
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(true)
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        schedulerScope.cancel()
        database.close()
    }

    @Test
    fun `schedule sets an exact-and-allow-while-idle alarm at the given time`() {
        scheduler.schedule(notificationId = 42L, until = 123_456L)

        val alarm = context.shadowAlarmManager().peekNext()!!
        assertEquals(123_456L, alarm.triggerAtMs)
        assertTrue(alarm.isAllowWhileIdle)
    }

    @Config(sdk = [android.os.Build.VERSION_CODES.S])
    @Test
    fun `schedule falls back to an inexact alarm when exact alarms are denied`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        scheduler.schedule(notificationId = 42L, until = 123_456L)

        val alarm = context.shadowAlarmManager().peekNext()!!
        assertEquals(123_456L, alarm.triggerAtMs)
        assertTrue(alarm.isAllowWhileIdle)
        assertTrue(processingStateStore.exactAlarmPermissionNeeded.value)
    }

    @Test
    fun `cancel removes the previously scheduled alarm for that notification id`() {
        scheduler.schedule(notificationId = 42L, until = 123_456L)

        scheduler.cancel(notificationId = 42L)

        assertNull(context.shadowAlarmManager().peekNext())
    }

    @Test
    fun `cancel does not remove an alarm scheduled for a different notification id`() {
        scheduler.schedule(notificationId = 42L, until = 123_456L)

        scheduler.cancel(notificationId = 43L)

        assertEquals(123_456L, context.shadowAlarmManager().peekNext()!!.triggerAtMs)
    }

    @Test
    fun `rescheduleAllPending schedules an alarm for every still-future snoozed notification`() = runTest {
        val id1 = repository.upsert(sampleNotification(key = "key-1"))
        repository.setSnoozedUntil(id1, 10_000)
        val id2 = repository.upsert(sampleNotification(key = "key-2"))
        repository.setSnoozedUntil(id2, 20_000)
        repository.upsert(sampleNotification(key = "key-3"))

        scheduler.rescheduleAllPending(now = 5_000L)

        assertEquals(setOf(10_000L, 20_000L), context.shadowAlarmManager().scheduledTriggerAtMs().toSet())
    }

    @Test
    fun `rescheduleAllPending shows the reminder and clears the snooze for an already-expired notification`() = runTest {
        val expiredId = repository.upsert(sampleNotification(key = "expired"))
        repository.setSnoozedUntil(expiredId, 1_000)
        val futureId = repository.upsert(sampleNotification(key = "future"))
        repository.setSnoozedUntil(futureId, 100_000)

        scheduler.rescheduleAllPending(now = 50_000L)

        // Просроченное: напоминание показано сразу, отложенность снята, alarm «в прошлое» не ставится.
        val shadowNm = shadowOf(context.getSystemService(NotificationManager::class.java))
        assertNotNull(shadowNm.getNotification(SNOOZE_REMINDER_NOTIFICATION_ID_OFFSET + expiredId.toInt()))
        assertNull(repository.findById(expiredId)?.snoozedUntil)
        assertEquals(setOf(100_000L), context.shadowAlarmManager().scheduledTriggerAtMs().toSet())
        assertNotNull(repository.findById(futureId)?.snoozedUntil)
    }

    private fun sampleNotification(key: String) = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
        title = "Title $key",
        text = "Text",
        postedAt = 1_000,
    )

    private companion object {
        // Дублирует private-константу из SnoozeAlarmReceiver.kt (тот же приём, что в SnoozeAlarmReceiverTest).
        const val SNOOZE_REMINDER_NOTIFICATION_ID_OFFSET = 100_000
    }
}
