package com.hushbox.app.di

import android.app.AlarmManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SnoozeAlarmSchedulerTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var schedulerScope: CoroutineScope
    private lateinit var scheduler: SnoozeAlarmScheduler

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        val classifierDataRepository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
        )
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierDataRepository,
            ClassifierFeedbackUseCase(database.notificationDao(), NotificationEventRepositoryImpl(database.notificationEventDao()), classifierDataRepository),
        )
        schedulerScope = CoroutineScope(SupervisorJob())
        scheduler = SnoozeAlarmScheduler(context, repository, schedulerScope)
    }

    @After
    fun tearDown() {
        schedulerScope.cancel()
        database.close()
    }

    @Test
    fun `schedule sets an exact-and-allow-while-idle alarm at the given time`() {
        scheduler.schedule(notificationId = 42L, until = 123_456L)

        val alarm = shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm!!
        assertEquals(123_456L, alarm.triggerAtTime)
        assertTrue(alarm.isAllowWhileIdle)
    }

    @Test
    fun `cancel removes the previously scheduled alarm for that notification id`() {
        scheduler.schedule(notificationId = 42L, until = 123_456L)

        scheduler.cancel(notificationId = 42L)

        assertNull(shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm)
    }

    @Test
    fun `cancel does not remove an alarm scheduled for a different notification id`() {
        scheduler.schedule(notificationId = 42L, until = 123_456L)

        scheduler.cancel(notificationId = 43L)

        assertEquals(123_456L, shadowOf(context.getSystemService(AlarmManager::class.java)).nextScheduledAlarm!!.triggerAtTime)
    }

    @Test
    fun `rescheduleAllPending schedules an alarm for every still-snoozed notification`() = runTest {
        val id1 = repository.upsert(sampleNotification(key = "key-1"))
        repository.setSnoozedUntil(id1, 10_000)
        val id2 = repository.upsert(sampleNotification(key = "key-2"))
        repository.setSnoozedUntil(id2, 20_000)
        repository.upsert(sampleNotification(key = "key-3"))

        scheduler.rescheduleAllPending()

        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        assertEquals(setOf(10_000L, 20_000L), alarms.map { it.triggerAtTime }.toSet())
    }

    private fun sampleNotification(key: String) = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
        title = "Title $key",
        text = "Text",
        postedAt = 1_000,
    )
}
