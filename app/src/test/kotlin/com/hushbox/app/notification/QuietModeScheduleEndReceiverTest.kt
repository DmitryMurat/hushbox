package com.hushbox.app.notification

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.quietModeStateStore
import android.app.Notification
import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.widget.NoOpWidgetUpdater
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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNotificationManager

/**
 * Покрывает [handleScheduleEnd] — тело [QuietModeScheduleEndReceiver.onReceive], вынесенное в
 * отдельную функцию ради юнит-теста (сам receiver резолвит зависимости через Hilt-EntryPoint,
 * недоступный под Robolectric — см. прецедент [showSnoozeReminder] в SnoozeAlarmReceiver.kt).
 */
@Config(qualifiers = "ru")
@RunWith(RobolectricTestRunner::class)
class QuietModeScheduleEndReceiverTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var quietModeStateStore: QuietModeStateStore
    private lateinit var notifierScope: CoroutineScope
    private lateinit var notifier: QueuedImportantNotifier
    private lateinit var statusNotifier: HushboxStatusNotifier
    private lateinit var shadowNotificationManager: ShadowNotificationManager

    @Before
    fun setUp() {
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
        context.resetHushboxSettingsStorage()
        quietModeStateStore = context.quietModeStateStore()
        notifierScope = CoroutineScope(SupervisorJob())
        notifier = QueuedImportantNotifier(context, repository, quietModeStateStore, notifierScope)
        val processingStateStore = context.processingStateStore()
        statusNotifier = HushboxStatusNotifier(
            context,
            repository,
            NotificationEnricher(
                classifierDataRepository,
                CriticalPackageRepositoryImpl(database.criticalPackageDao()),
                AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao()),
                processingStateStore,
                context,
                CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            ),
            processingStateStore,
            quietModeStateStore,
            NoOpWidgetUpdater,
            notifierScope,
        )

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

        handleScheduleEnd(quietModeStateStore, notifier, statusNotifier)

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

        handleScheduleEnd(quietModeStateStore, notifier, statusNotifier)

        assertEquals(1, repository.getAllQueuedForQuietMode().size)
    }

    @Test
    fun `handleScheduleStart refreshes the status title when quiet mode is active now`() = runTest {
        statusNotifier.updateNotification(emptyList(), quietModeManualEnabled = false)
        assertEquals("Глушилка", statusNotificationTitle())

        quietModeStateStore.enableManual()

        handleScheduleStart(quietModeStateStore, statusNotifier)

        assertEquals("Глушилка в тихом режиме", statusNotificationTitle())
    }

    @Test
    fun `title reverts to normal once schedule-driven quiet mode actually ends`() = runTest {
        // Тихий режим был активен (например, включён расписанием), заголовок шторки это отражал.
        quietModeStateStore.enableManual()
        statusNotifier.updateNotification(emptyList(), quietModeManualEnabled = true)
        assertEquals("Глушилка в тихом режиме", statusNotificationTitle())

        // К моменту срабатывания будильника расписание уже неактивно, ручного оверрайда нет —
        // тихий режим фактически закончился.
        quietModeStateStore.disableManual()

        handleScheduleEnd(quietModeStateStore, notifier, statusNotifier)

        assertEquals("Глушилка", statusNotificationTitle())
    }

    private fun statusNotificationTitle(): String {
        val notification = activeStatusNotification() ?: error("no status notification posted")
        return notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    }

    private fun activeStatusNotification(): Notification? = shadowNotificationManager.getNotification(STATUS_NOTIFICATION_ID)

    private fun sampleNotification() = NotificationEntity(
        notificationKey = "key-1",
        packageName = "com.example.app",
        title = "Title",
        text = "Text",
        postedAt = 1_000,
    )
}
