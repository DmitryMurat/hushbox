package com.hushbox.app.notification

import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.contentTemplatePromoter

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Обучение классификатора на системном событии (open/dismiss из шторки) — раньше это проверялось
 * как побочный эффект [NotificationRepositoryImpl.recordEventForKey] в `NotificationRepositoryImplTest`,
 * пока эта логика жила внутри репозитория. Теперь `recordEventForKey` — чистый CRUD (см. тесты в
 * `NotificationRepositoryImplTest`), а обучение оркестрирует [NotificationEventRecorder] — эти тесты
 * перенесены сюда вслед за логикой.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationEventRecorderTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var classifierDataRepository: ClassifierDataRepository
    private lateinit var recorder: NotificationEventRecorder

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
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
        val classifierFeedback = ClassifierFeedbackUseCase(
            repository,
            NotificationEventRepositoryImpl(database.notificationEventDao()),
            classifierDataRepository,
            database.contentTemplatePromoter(),
            CriticalPackageRepositoryImpl(database.criticalPackageDao()),
            ApplicationProvider.getApplicationContext<android.content.Context>().processingStateStore(),
            database,
        )
        recorder = NotificationEventRecorder(repository, classifierDataRepository, classifierFeedback)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `recordEventForKey OPENED increments app_affinity opens for the notification's package`() = runTest {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

        recorder.recordEventForKey("key-1", NotificationEventType.OPENED, timestamp = 4_000)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(1.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `recordEventForKey DISMISSED increments app_affinity dismissals for the notification's package`() = runTest {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

        recorder.recordEventForKey("key-1", NotificationEventType.DISMISSED, timestamp = 4_000)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `recordEventForKey keeps affinity independent per channel within the same package`() = runTest {
        val messageId = repository.upsert(sampleNotification(key = "msg-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = messageId, channelId = "messages"))
        val promoId = repository.upsert(sampleNotification(key = "promo-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = promoId, channelId = "promo"))

        recorder.recordEventForKey("msg-1", NotificationEventType.OPENED, timestamp = 1_000)
        recorder.recordEventForKey("promo-1", NotificationEventType.DISMISSED, timestamp = 2_000)

        val messagesAffinity = classifierDataRepository.getAffinity("com.example.app", "messages")
        val promoAffinity = classifierDataRepository.getAffinity("com.example.app", "promo")
        assertEquals(1.0, messagesAffinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, messagesAffinity?.dismissals ?: -1.0, 0.0001)
        assertEquals(1.0, messagesAffinity?.score ?: -1.0, 0.0001)
        assertEquals(0.0, promoAffinity?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, promoAffinity?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.0, promoAffinity?.score ?: -1.0, 0.0001)
    }

    @Test
    fun `recordEventForKey POSTED does not touch app_affinity`() = runTest {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

        recorder.recordEventForKey("key-1", NotificationEventType.POSTED, timestamp = 4_000)

        assertEquals(null, database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID))
    }

    @Test
    fun `recordEventForKey updates classifier weights when features exist`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(
            NotificationFeatureEntity(
                notificationId = id,
                appCategory = null,
                channelId = null,
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        val before = classifierDataRepository.getWeights()

        recorder.recordEventForKey("key-1", NotificationEventType.OPENED, timestamp = 4_000)

        val after = classifierDataRepository.getWeights()
        assertNotEquals(before.wBias, after.wBias, 0.0)
        assertEquals(4_000L, after.updatedAt)
    }

    @Test
    fun `recordEventForKey leaves weights untouched when no features were saved`() = runTest {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        val before = classifierDataRepository.getWeights()

        recorder.recordEventForKey("key-1", NotificationEventType.OPENED, timestamp = 4_000)

        assertEquals(before, classifierDataRepository.getWeights())
    }

    @Test
    fun `recordEventForKey does not read features for a non-training event`() = runTest {
        var featureReads = 0
        val counting = object : ClassifierDataRepository by classifierDataRepository {
            override suspend fun getFeatures(notificationId: Long): NotificationFeatureEntity? {
                featureReads++
                return classifierDataRepository.getFeatures(notificationId)
            }
        }
        val recorderWithCounter = NotificationEventRecorder(
            repository,
            counting,
            ClassifierFeedbackUseCase(
                repository,
                NotificationEventRepositoryImpl(database.notificationEventDao()),
                counting,
                database.contentTemplatePromoter(),
                CriticalPackageRepositoryImpl(database.criticalPackageDao()),
                ApplicationProvider.getApplicationContext<android.content.Context>().processingStateStore(),
                database,
            ),
        )
        repository.upsert(sampleNotification(key = "key-1"))

        recorderWithCounter.recordEventForKey("key-1", NotificationEventType.POSTED, timestamp = 1_000)
        recorderWithCounter.recordEventForKey("key-1", NotificationEventType.REMOVED, timestamp = 1_500)
        assertEquals(0, featureReads)

        recorderWithCounter.recordEventForKey("key-1", NotificationEventType.OPENED, timestamp = 2_000)
        assertEquals(1, featureReads)
    }

    @Test
    fun `recordEventForKey is a no-op for an unknown notification`() = runTest {
        // Не бросает исключение и не трогает affinity — notificationId == null внутри repository.recordEventForKey.
        recorder.recordEventForKey("never-posted", NotificationEventType.OPENED, timestamp = 4_000)

        assertEquals(null, database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID))
    }

    private fun sampleNotification(key: String, packageName: String = "com.example.app") = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title $key",
        text = "Text",
        postedAt = 1_000,
    )

    private fun sampleFeatures(notificationId: Long, channelId: String?) = NotificationFeatureEntity(
        notificationId = notificationId,
        appCategory = null,
        channelId = channelId,
        channelImportance = null,
        hasSensitiveKeyword = false,
        hourOfDay = 10,
    )
}
