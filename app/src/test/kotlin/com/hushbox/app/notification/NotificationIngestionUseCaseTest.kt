package com.hushbox.app.notification

import android.app.NotificationManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepository
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Пайплайн сохранения+классификации входящего уведомления, вынесенный из
 * [HushboxNotificationListenerService] в [NotificationIngestionUseCase] — раньше проверялся только
 * косвенно, через отдельные чистые функции (гейтинг, [NotificationClassifier]); здесь — сквозной
 * прогон с реальной (in-memory) БД, без системных `StatusBarNotification`/`RankingMap`.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationIngestionUseCaseTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var eventRepository: NotificationEventRepository
    private lateinit var classifierDataRepository: ClassifierDataRepository
    private lateinit var useCase: NotificationIngestionUseCase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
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
            ClassifierFeedbackUseCase(database.notificationDao(), database.notificationEventDao(), database.notificationFeatureDao(), database.appAffinityDao(), database.classifierWeightsDao(), database.classifierWeightsPairDao()),
        )
        eventRepository = NotificationEventRepositoryImpl(database.notificationEventDao())
        classifierDataRepository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
        )
        useCase = NotificationIngestionUseCase(repository, eventRepository, classifierDataRepository, ApplicationProvider.getApplicationContext())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `saves the notification and a POSTED event`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertEquals("key-1", stored.notificationKey)
        assertEquals("com.example.app", stored.packageName)
        val events = database.notificationEventDao().observeFor(stored.id).first()
        assertEquals(listOf(NotificationEventType.POSTED), events.map { it.eventType })
    }

    @Test
    fun `a system notification is saved but skips feature extraction and classification`() = runTest {
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = true,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        assertFalse(shouldHide)
        val stored = repository.observeAll().first().single()
        assertTrue(stored.isSystem)
        assertEquals(null, classifierDataRepository.getFeatures(stored.id))
    }

    @Test
    fun `a blacklisted system notification is still hidden from the shade`() = runTest {
        // Дискардируемое системное уведомление (например "Нет интернета"), под которое явно
        // заведено правило чёрного списка — должно скрываться, несмотря на то, что системные
        // не проходят через ML-классификатор (см. NotificationIngestionUseCase.ingest).
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "android",
            channelId = "network_status",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = true,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
            isBlacklisted = true,
        )

        assertTrue(shouldHide)
    }

    @Test
    fun `a low-importance channel is classified LOW and reported as shouldHide`() = runTest {
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        assertTrue(shouldHide)
        val stored = repository.observeAll().first().single()
        assertEquals(false, classifierDataRepository.getFeatures(stored.id) == null)
    }

    @Test
    fun `a trusted pair weights row for packageName+channelId overrides the global model's verdict`() = runTest {
        // Регресс на прокидывание весов пары в ingest() (см. NotificationIngestionUseCase.ingest ->
        // repository.getPairWeights -> NotificationClassifier.decidePostedNotification): без этого
        // ingest() всегда классифицировал бы по чистой глобальной модели, даже если для этой связки
        // уже накоплена персонализация.
        database.classifierWeightsPairDao().upsert(
            ClassifierWeightsPairEntity(
                packageName = "com.example.app",
                channelId = "messages",
                wBias = -8.0,
                wChannelImportance = -8.0,
                wCategoryPrior = ClassifierWeightsEntity.DEFAULT.wCategoryPrior,
                wAffinity = ClassifierWeightsEntity.DEFAULT.wAffinity,
                updateCount = 100,
                updatedAt = 0L,
            ),
        )

        // channelImportance = HIGH классифицировался бы IMPORTANT (shouldHide = false) по чистой
        // глобальной модели — см. `saves the notification and a POSTED event` с тем же importance.
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "messages",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_HIGH,
            rawRulePriority = null,
            isCriticalPackage = false,
        )

        assertTrue(shouldHide)
    }

    @Test
    fun `an emergency package is classified CRITICAL and never hidden, even on a low-importance channel`() = runTest {
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.android.cellbroadcastreceiver",
            channelId = "alerts",
            postedAt = 1_000,
            title = "Штормовое предупреждение",
            text = "Эвакуируйте прибрежную зону",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
            isEmergencyPackage = true,
        )

        assertFalse(shouldHide)
        val stored = repository.observeAll().first().single()
        val priority = NotificationClassifier.classifyFromScore(
            classifierDataRepository.getFeatures(stored.id)!!,
            stored.score,
            isEmergencyPackage = true,
        )
        assertEquals(Priority.CRITICAL, priority)
    }

    @Test
    fun `an IMPORTANT rule keeps a notification that would otherwise be hidden`() = runTest {
        val shouldHide = useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = Priority.IMPORTANT,
            isCriticalPackage = false,
        )

        assertFalse(shouldHide)
    }

    @Test
    fun `an IMPORTANT rule marks the stored notification as whitelisted`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = Priority.IMPORTANT,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertTrue(stored.isWhitelisted)
    }

    @Test
    fun `a LOW rule does not mark the stored notification as whitelisted`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = Priority.LOW,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertFalse(stored.isWhitelisted)
    }

    @Test
    fun `an IMPORTANT rule marks the stored notification as already read`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = Priority.IMPORTANT,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertTrue(stored.isRead)
    }

    @Test
    fun `a LOW rule leaves the stored notification unread`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = Priority.LOW,
            isCriticalPackage = false,
        )

        val stored = repository.observeAll().first().single()
        assertFalse(stored.isRead)
    }

    @Test
    fun `a blacklist match marks the stored notification as blacklisted and already read`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
            isBlacklisted = true,
        )

        val stored = repository.observeAll().first().single()
        assertTrue(stored.isBlacklisted)
        assertTrue(stored.isRead)
    }

    @Test
    fun `no blacklist match leaves the stored notification unmarked and unread`() = runTest {
        useCase.ingest(
            notificationKey = "key-1",
            packageName = "com.example.app",
            channelId = "promo",
            postedAt = 1_000,
            title = "Title",
            text = "Text",
            isSystemNotification = false,
            channelImportance = NotificationManager.IMPORTANCE_LOW,
            rawRulePriority = null,
            isCriticalPackage = false,
            isBlacklisted = false,
        )

        val stored = repository.observeAll().first().single()
        assertFalse(stored.isBlacklisted)
        assertFalse(stored.isRead)
    }
}
