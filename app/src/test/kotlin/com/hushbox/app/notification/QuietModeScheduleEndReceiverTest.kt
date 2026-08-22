package com.hushbox.app.notification

import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNotificationManager

/**
 * Покрывает [handleScheduleEnd] — тело [QuietModeScheduleEndReceiver.onReceive], вынесенное в
 * отдельную функцию ради юнит-теста (сам receiver резолвит зависимости через Hilt-EntryPoint,
 * недоступный под Robolectric — см. прецедент [showSnoozeReminder] в SnoozeAlarmReceiver.kt).
 */
@RunWith(RobolectricTestRunner::class)
class QuietModeScheduleEndReceiverTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var quietModeStateStore: QuietModeStateStore
    private lateinit var notifierScope: CoroutineScope
    private lateinit var notifier: QueuedImportantNotifier
    private lateinit var shadowNotificationManager: ShadowNotificationManager

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            ClassifierFeedbackUseCase(
                database.notificationDao(),
                database.notificationEventDao(),
                database.notificationFeatureDao(),
                database.appAffinityDao(),
                database.classifierWeightsDao(),
                database.classifierWeightsPairDao(),
            ),
        )
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        quietModeStateStore = QuietModeStateStore(context)
        notifierScope = CoroutineScope(SupervisorJob())
        notifier = QueuedImportantNotifier(context, repository, quietModeStateStore, notifierScope)

        ensureQuietModeQueuedChannel(context)
        shadowNotificationManager = shadowOf(context.getSystemService(NotificationManager::class.java))
        shadowNotificationManager.setNotificationsEnabled(true)
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @After
    fun tearDown() {
        notifierScope.cancel()
        database.close()
    }

    @Test
    fun `quiet mode truly ended by schedule shows queued important notifications`() = runTest {
        quietModeStateStore.setQueueImportantEnabled(true)
        val id = repository.upsert(sampleNotification())
        repository.setQueuedForQuietMode(id)
        // Расписание уже не активно (по умолчанию выключено), ручного оверрайда нет.

        handleScheduleEnd(quietModeStateStore, notifier)

        assertTrue(repository.getAllQueuedForQuietMode().isEmpty())
    }

    @Test
    fun `manual quiet mode still active over the schedule boundary keeps the queue untouched`() = runTest {
        quietModeStateStore.setQueueImportantEnabled(true)
        val id = repository.upsert(sampleNotification())
        repository.setQueuedForQuietMode(id)
        // Пользователь продлил тихий режим вручную поверх окончания расписания — тихий режим
        // фактически ещё не закончился.
        quietModeStateStore.enableManual()

        handleScheduleEnd(quietModeStateStore, notifier)

        assertEquals(1, repository.getAllQueuedForQuietMode().size)
    }

    private fun sampleNotification() = NotificationEntity(
        notificationKey = "key-1",
        packageName = "com.example.app",
        title = "Title",
        text = "Text",
        postedAt = 1_000,
    )
}
