package com.hushbox.app.di

import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.quietModeStateStore
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.QuietModeStateStore
import com.hushbox.app.testutil.shadowAlarmManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * [ExactAlarmRescheduler] после выдачи exact-alarm должен заново поставить будильники quiet mode,
 * midnight и snooze — иначе останутся неточные fallback'и, поставленные без разрешения.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ExactAlarmReschedulerTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var quietModeStateStore: QuietModeStateStore
    private lateinit var applicationScope: CoroutineScope
    private lateinit var rescheduler: ExactAlarmRescheduler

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
        quietModeStateStore = context.quietModeStateStore()
        applicationScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val snooze = SnoozeAlarmScheduler(context, repository, processingStateStore, applicationScope)
        val quiet = QuietModeScheduleEndScheduler(
            context,
            quietModeStateStore,
            processingStateStore,
            applicationScope,
        )
        val midnight = MidnightRolloverScheduler(context, processingStateStore, applicationScope)
        rescheduler = ExactAlarmRescheduler(snooze, quiet, midnight, applicationScope)
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(true)
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        applicationScope.cancel()
        database.close()
    }

    @Test
    fun `rescheduleAll refreshes quiet mode midnight and pending snooze alarms`() = runTest(testDispatcher) {
        quietModeStateStore.setScheduleEnabled(true)
        quietModeStateStore.setScheduleWindow(startMinute = 23 * 60, endMinute = 7 * 60)
        val snoozedId = repository.upsert(
            NotificationEntity(
                notificationKey = "snoozed",
                packageName = "com.example.app",
                title = "Title",
                text = "Text",
                postedAt = 1_000,
            ),
        )
        repository.setSnoozedUntil(snoozedId, System.currentTimeMillis() + 60_000L)

        rescheduler.rescheduleAll()
        advanceUntilIdle()

        // 2 границы quiet mode + полночь + один snooze.
        assertEquals(4, context.shadowAlarmManager().scheduledAlarms.size)
        assertTrue(context.shadowAlarmManager().scheduledAlarms.all { it.isAllowWhileIdle })
    }
}
