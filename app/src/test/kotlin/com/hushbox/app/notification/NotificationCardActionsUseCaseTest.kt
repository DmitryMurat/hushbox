package com.hushbox.app.notification
import com.hushbox.app.data.local.contentTemplatePromoter

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.di.SnoozeAlarmScheduler
import com.hushbox.app.testutil.peekNext
import com.hushbox.app.testutil.shadowAlarmManager
import com.hushbox.app.ui.NotificationListItem
import com.hushbox.app.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.Assert.assertNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Действия над карточкой уведомления — общие для главного экрана, истории и избранного
 * ([com.hushbox.app.ui.NotificationFeedViewModel]/[com.hushbox.app.ui.HistoryViewModel]/
 * [com.hushbox.app.ui.FavoritesViewModel]), раньше были продублированы в одном ViewModel на все три экрана.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationCardActionsUseCaseTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var classifierDataRepository: ClassifierDataRepository
    private lateinit var cancellationBus: NotificationCancellationBus
    private lateinit var schedulerScope: CoroutineScope
    private lateinit var useCase: NotificationCardActionsUseCase
    private lateinit var widgetUpdater: CountingWidgetUpdater
    private lateinit var classifierFeedback: ClassifierFeedbackUseCase
    private lateinit var snoozeAlarmScheduler: SnoozeAlarmScheduler

    @Before
    fun setUp() {
        context.resetHushboxSettingsStorage()
        database = Room.inMemoryDatabaseBuilder(
            context,
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        classifierDataRepository = ClassifierDataRepositoryImpl(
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
        classifierFeedback = ClassifierFeedbackUseCase(repository, NotificationEventRepositoryImpl(database.notificationEventDao()), classifierDataRepository, database.contentTemplatePromoter(), CriticalPackageRepositoryImpl(database.criticalPackageDao()), ApplicationProvider.getApplicationContext<android.content.Context>().processingStateStore(), database)
        cancellationBus = NotificationCancellationBus()
        schedulerScope = CoroutineScope(SupervisorJob())
        snoozeAlarmScheduler = SnoozeAlarmScheduler(context, repository, context.processingStateStore(), schedulerScope)
        widgetUpdater = CountingWidgetUpdater()
        useCase = NotificationCardActionsUseCase(repository, classifierDataRepository, classifierFeedback, cancellationBus, snoozeAlarmScheduler, widgetUpdater, NoOpStatusNotifierRefresher)
    }

    @After
    fun tearDown() {
        schedulerScope.cancel()
        database.close()
    }

    @Test
    fun `markRead on an already-read item just marks it read without applying feedback`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.markRead(sampleItem(id, isRead = true, priority = Priority.IMPORTANT))

        val notification = database.notificationDao().observeAll().first().single()
        assertTrue(notification.isRead)
        assertEquals(null, database.appAffinityDao().find("com.example.app", "messages"))
    }

    @Test
    fun `markRead on a first-read IMPORTANT item applies weak positive feedback`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(id))

        useCase.markRead(sampleItem(id, isRead = false, priority = Priority.IMPORTANT))

        val affinity = database.appAffinityDao().find("com.example.app", "messages")
        assertEquals(0.3, affinity?.opens ?: -1.0, 0.0001)
    }

    @Test
    fun `markRead triggers a widget redraw`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.markRead(sampleItem(id, isRead = false, priority = Priority.IMPORTANT))

        assertEquals(1, widgetUpdater.updateCount)
    }

    @Test
    fun `markRead on LOW item refreshes status shade instead of redrawing widgets directly`() = runTest {
        val statusNotifierRefresher = CountingStatusNotifierRefresher()
        useCase = NotificationCardActionsUseCase(
            repository,
            classifierDataRepository,
            classifierFeedback,
            cancellationBus,
            snoozeAlarmScheduler,
            widgetUpdater,
            statusNotifierRefresher,
        )
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.markRead(sampleItem(id, isRead = false, priority = Priority.LOW))

        assertEquals(1, statusNotifierRefresher.refreshCount)
        assertEquals(0, widgetUpdater.updateCount)
    }

    @Test
    fun `markAllRead triggers a widget redraw`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.markAllRead(listOf(sampleItem(id, isRead = false, priority = Priority.IMPORTANT)), Priority.IMPORTANT)

        assertEquals(1, widgetUpdater.updateCount)
    }

    @Test
    fun `markAllRead on LOW tab refreshes status shade instead of redrawing widgets directly`() = runTest {
        val statusNotifierRefresher = CountingStatusNotifierRefresher()
        useCase = NotificationCardActionsUseCase(
            repository,
            classifierDataRepository,
            classifierFeedback,
            cancellationBus,
            snoozeAlarmScheduler,
            widgetUpdater,
            statusNotifierRefresher,
        )
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.markAllRead(listOf(sampleItem(id, isRead = false, priority = Priority.LOW)), Priority.LOW)

        assertEquals(1, statusNotifierRefresher.refreshCount)
        assertEquals(0, widgetUpdater.updateCount)
    }

    @Test
    fun `markAllRead applies feedback to every item with the given timestamp`() = runTest {
        val id1 = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(id1))
        val id2 = database.notificationDao().upsert(sampleNotification(key = "key-2", packageName = "com.example.app2"))
        database.notificationFeatureDao().upsert(sampleFeatures(id2, packageName = "com.example.app2"))

        useCase.markAllRead(
            listOf(
                sampleItem(id1, isRead = false, priority = Priority.IMPORTANT),
                sampleItem(id2, isRead = false, priority = Priority.IMPORTANT, packageName = "com.example.app2"),
            ),
            Priority.IMPORTANT,
        )

        assertEquals(0.3, database.appAffinityDao().find("com.example.app", "messages")?.opens ?: -1.0, 0.0001)
        assertEquals(0.3, database.appAffinityDao().find("com.example.app2", "messages")?.opens ?: -1.0, 0.0001)
    }

    @Test
    fun `delete removes the notification`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.delete(sampleItem(id, isRead = false, priority = Priority.IMPORTANT))

        assertTrue(database.notificationDao().observeAll().first().isEmpty())
    }

    @Test
    fun `correctPriority to LOW requests cancellation of the already-posted notification`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        val received = async { cancellationBus.cancellations.first() }
        yield()

        useCase.correctPriority(sampleItem(id, isRead = false, priority = Priority.IMPORTANT), Priority.LOW)

        assertEquals("key-1", received.await())
    }

    @Test
    fun `correctPriority to IMPORTANT does not request cancellation`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        var received: String? = null
        val collector = launch { cancellationBus.cancellations.collect { received = it } }
        val unsnoozed = async { cancellationBus.unsnoozes.first() }
        yield()

        useCase.correctPriority(sampleItem(id, isRead = false, priority = Priority.LOW), Priority.IMPORTANT)

        assertEquals(null, received)
        assertEquals("key-$id", unsnoozed.await())
        collector.cancel()
    }

    @Test
    fun `correctPriority sets correctedPriority on the notification`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.correctPriority(sampleItem(id, isRead = false, priority = Priority.IMPORTANT), Priority.LOW)

        val notification = database.notificationDao().observeAll().first().single()
        assertEquals(Priority.LOW, notification.correctedPriority)
    }

    @Test
    fun `revertCorrection clears correctedPriority`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        val snapshot = useCase.correctPriority(sampleItem(id, isRead = false, priority = Priority.IMPORTANT), Priority.LOW)

        useCase.revertCorrection(snapshot)

        val notification = database.notificationDao().observeAll().first().single()
        assertEquals(null, notification.correctedPriority)
    }

    @Test
    fun `revert to a hidden card asks to hide it from the shade again`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        val item = sampleItem(id, isRead = false, priority = Priority.LOW).let { listItem ->
            listItem.copy(notification = listItem.notification.copy(classifiedPriority = Priority.LOW))
        }
        val snapshot = useCase.correctPriority(item, Priority.IMPORTANT)

        val hiddenAgain = async { cancellationBus.cancellations.first() }
        yield()
        useCase.revertCorrection(snapshot)

        assertEquals("key-$id", hiddenAgain.await())
    }

    @Test
    fun `restore re-inserts a deleted notification with the same id`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        val item = sampleItem(id, isRead = false, priority = Priority.IMPORTANT)

        val snapshot = useCase.delete(item)
        assertTrue(database.notificationDao().observeAll().first().isEmpty())

        useCase.restore(snapshot)

        val restored = database.notificationDao().observeAll().first().single()
        assertEquals(id, restored.id)
        assertEquals("Title", restored.title)
    }

    @Test
    fun `restore also brings back the classifier features cascade-deleted with the notification`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(id))
        val item = sampleItem(id, isRead = false, priority = Priority.IMPORTANT)

        val snapshot = useCase.delete(item)
        assertEquals(null, database.notificationFeatureDao().findFor(id))

        useCase.restore(snapshot)

        val restoredFeatures = database.notificationFeatureDao().findFor(id)
        assertEquals("messages", restoredFeatures?.channelId)
    }

    @Test
    fun `addToFavorites and removeFromFavorites toggle isFavorite`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.addToFavorites(sampleItem(id, isRead = false, priority = Priority.IMPORTANT))
        assertTrue(database.notificationDao().observeAll().first().single().isFavorite)

        useCase.removeFromFavorites(sampleItem(id, isRead = false, priority = Priority.IMPORTANT))
        assertFalse(database.notificationDao().observeAll().first().single().isFavorite)
    }

    @Test
    fun `snooze sets snoozedUntil on the notification`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.snooze(sampleItem(id, isRead = false, priority = Priority.IMPORTANT), until = 5_000L)

        val notification = database.notificationDao().observeAll().first().single()
        assertEquals(5_000L, notification.snoozedUntil)
    }

    @Test
    fun `snooze requests cancellation of the already-posted notification`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        val received = async { cancellationBus.cancellations.first() }
        yield()

        useCase.snooze(sampleItem(id, isRead = false, priority = Priority.IMPORTANT), until = 5_000L)

        assertEquals("key-$id", received.await())
    }

    @Test
    fun `snooze schedules an exact AlarmManager alarm at the given time`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.snooze(sampleItem(id, isRead = false, priority = Priority.IMPORTANT), until = 5_000L)

        val alarmManager = ApplicationProvider.getApplicationContext<android.content.Context>().shadowAlarmManager()
        assertEquals(5_000L, alarmManager.peekNext()?.triggerAtMs)
    }

    @Test
    fun `cancelSnooze cancels the scheduled AlarmManager alarm`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        useCase.snooze(sampleItem(id, isRead = false, priority = Priority.IMPORTANT), until = 5_000L)

        useCase.cancelSnooze(sampleItem(id, isRead = false, priority = Priority.IMPORTANT))

        val alarmManager = ApplicationProvider.getApplicationContext<android.content.Context>().shadowAlarmManager()
        assertNull(alarmManager.peekNext())
    }

    @Test
    fun `cancelSnooze clears snoozedUntil`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        useCase.snooze(sampleItem(id, isRead = false, priority = Priority.IMPORTANT), until = 5_000L)

        useCase.cancelSnooze(sampleItem(id, isRead = false, priority = Priority.IMPORTANT))

        val notification = database.notificationDao().observeAll().first().single()
        assertEquals(null, notification.snoozedUntil)
    }

    private fun sampleNotification(key: String, packageName: String = "com.example.app") = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title $key",
        text = "Text",
        postedAt = 1_000,
    )

    private fun sampleFeatures(notificationId: Long, packageName: String = "com.example.app") = NotificationFeatureEntity(
        notificationId = notificationId,
        appCategory = null,
        channelId = "messages",
        channelImportance = null,
        hasSensitiveKeyword = false,
        hourOfDay = 10,
    )

    private fun sampleItem(
        id: Long,
        isRead: Boolean,
        priority: Priority,
        packageName: String = "com.example.app",
        correctedPriority: Priority? = null,
    ) = NotificationListItem(
        notification = NotificationEntity(
            id = id,
            notificationKey = "key-$id",
            packageName = packageName,
            title = "Title",
            text = "Text",
            postedAt = 1_000,
            isRead = isRead,
            correctedPriority = correctedPriority,
        ),
        priority = priority,
        affinityScore = null,
        reasons = emptyList(),
        isPinned = false,
        appCategory = null,
        channelImportance = null,
        removalReasonLabel = null,
        channelId = "messages",
    )
}

/** Тестовый двойник [WidgetUpdater], считающий число вызовов — фиксирует сам факт, что
 *  [NotificationCardActionsUseCase.markRead]/[NotificationCardActionsUseCase.markAllRead]
 *  перерисовывают виджеты явно, а не полагаются только на реактивную Room-подписку. */
private class CountingWidgetUpdater : WidgetUpdater {
    var updateCount = 0
        private set

    override suspend fun updateAll() {
        updateCount++
    }
}

private class CountingStatusNotifierRefresher : StatusNotifierRefresher {
    var refreshCount = 0
        private set

    override suspend fun refresh() {
        refreshCount++
    }
}
