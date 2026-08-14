package com.hushbox.app.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NotificationRepositoryImplTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var classifierDataRepository: ClassifierDataRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            // Room's default invalidation-tracker executor is a real background thread that can
            // outlive the test's Robolectric sandbox; forcing it synchronous avoids that race.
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
            ClassifierFeedbackUseCase(database.appAffinityDao(), database.classifierWeightsDao(), database.classifierWeightsPairDao()),
        )
        classifierDataRepository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `recordEventForKey appends an event for a known notification`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1"))

        repository.recordEventForKey("key-1", NotificationEventType.REMOVED, timestamp = 4_000)

        val events = database.notificationEventDao().observeFor(id).first()
        assertEquals(1, events.size)
        assertEquals(NotificationEventType.REMOVED, events.single().eventType)
        assertEquals(4_000L, events.single().timestamp)
    }

    @Test
    fun `recordEventForKey is a no-op for an unknown notification`() = runTest {
        // Doesn't throw, and doesn't create a dangling event.
        repository.recordEventForKey("never-posted", NotificationEventType.REMOVED, timestamp = 4_000)

        val all = repository.observeAll().first()
        assertTrue(all.isEmpty())
    }

    @Test
    fun `recordEventForKey OPENED increments app_affinity opens for the notification's package`() = runTest {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

        repository.recordEventForKey("key-1", NotificationEventType.OPENED, timestamp = 4_000)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(1.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `recordEventForKey DISMISSED increments app_affinity dismissals for the notification's package`() = runTest {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

        repository.recordEventForKey("key-1", NotificationEventType.DISMISSED, timestamp = 4_000)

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

        repository.recordEventForKey("msg-1", NotificationEventType.OPENED, timestamp = 1_000)
        repository.recordEventForKey("promo-1", NotificationEventType.DISMISSED, timestamp = 2_000)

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

        repository.recordEventForKey("key-1", NotificationEventType.POSTED, timestamp = 4_000)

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

        repository.recordEventForKey("key-1", NotificationEventType.OPENED, timestamp = 4_000)

        val after = classifierDataRepository.getWeights()
        assertNotEquals(before.wBias, after.wBias, 0.0)
        assertEquals(4_000L, after.updatedAt)
    }

    @Test
    fun `recordEventForKey leaves weights untouched when no features were saved`() = runTest {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        val before = classifierDataRepository.getWeights()

        repository.recordEventForKey("key-1", NotificationEventType.OPENED, timestamp = 4_000)

        assertEquals(before, classifierDataRepository.getWeights())
    }

    @Test
    fun `getWeights returns DEFAULT before any personalization happened`() = runTest {
        assertEquals(ClassifierWeightsEntity.DEFAULT.copy(updatedAt = 0L), classifierDataRepository.getWeights().copy(updatedAt = 0L))
    }

    @Test
    fun `markRead flips isRead to true and leaves other notifications untouched`() = runTest {
        val readId = repository.upsert(sampleNotification(key = "key-1"))
        val otherId = repository.upsert(sampleNotification(key = "key-2"))

        repository.markRead(readId)

        val all = repository.observeAll().first()
        assertTrue(all.single { it.id == readId }.isRead)
        assertTrue(!all.single { it.id == otherId }.isRead)
    }

    @Test
    fun `upsert delegates to the dao and is visible via observeAll`() = runTest {
        repository.upsert(sampleNotification(key = "key-1"))

        val all = repository.observeAll().first()
        assertEquals(1, all.size)
        assertEquals("key-1", all.single().notificationKey)
    }

    @Test
    fun `a second message on the same conversation key is kept as a separate notification`() = runTest {
        repository.upsert(sampleNotification(key = "key-1").copy(text = "First message"))
        repository.upsert(sampleNotification(key = "key-1").copy(text = "Second message", postedAt = 2_000))

        val all = repository.observeAll().first()
        assertEquals(2, all.size)
        assertEquals(setOf("First message", "Second message"), all.map { it.text }.toSet())
    }

    @Test
    fun `recordEventForKey targets the most recent message when a key has several`() = runTest {
        repository.upsert(sampleNotification(key = "key-1").copy(text = "First message"))
        val latestId = repository.upsert(sampleNotification(key = "key-1").copy(text = "Second message", postedAt = 2_000))

        repository.recordEventForKey("key-1", NotificationEventType.OPENED, timestamp = 4_000)

        val events = database.notificationEventDao().observeFor(latestId).first()
        assertEquals(1, events.size)
        assertEquals(NotificationEventType.OPENED, events.single().eventType)
    }

    @Test
    fun `revertCorrection clears correctedPriority`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1"))
        repository.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        repository.revertCorrection(id, "com.example.app", Priority.LOW, timestamp = 2_000)

        val notification = repository.observeAll().first().single()
        assertEquals(null, notification.correctedPriority)
    }

    @Test
    fun `revertCorrection logs a CORRECTION_REVERTED event`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1"))
        repository.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        repository.revertCorrection(id, "com.example.app", Priority.LOW, timestamp = 2_000)

        val events = database.notificationEventDao().observeFor(id).first()
        assertTrue(events.any { it.eventType == NotificationEventType.CORRECTION_REVERTED && it.timestamp == 2_000L })
    }

    @Test
    fun `revertCorrection nudges classifier weights back with the opposite label`() = runTest {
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
        repository.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)
        val afterCorrection = classifierDataRepository.getWeights()

        repository.revertCorrection(id, "com.example.app", Priority.LOW, timestamp = 2_000)

        val afterRevert = classifierDataRepository.getWeights()
        assertNotEquals(afterCorrection.wBias, afterRevert.wBias, 0.0)
        assertEquals(2_000L, afterRevert.updatedAt)
    }

    @Test
    fun `correctPriority moves classifier weights more than an implicit OPENED event`() = runTest {
        val openedId = repository.upsert(sampleNotification(key = "opened-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = openedId, channelId = "messages"))
        repository.recordEventForKey("opened-1", NotificationEventType.OPENED, timestamp = 1_000)
        val afterOpened = classifierDataRepository.getWeights()
        val openedDelta = afterOpened.wBias - ClassifierWeightsEntity.DEFAULT.wBias

        classifierDataRepository.saveWeights(ClassifierWeightsEntity.DEFAULT)
        val correctedId = repository.upsert(sampleNotification(key = "corrected-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = correctedId, channelId = "messages"))
        repository.correctPriority(correctedId, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        val afterCorrected = classifierDataRepository.getWeights()
        val correctedDelta = afterCorrected.wBias - ClassifierWeightsEntity.DEFAULT.wBias

        assertTrue(Math.abs(correctedDelta) > Math.abs(openedDelta))
    }

    @Test
    fun `revertCorrection leaves weights untouched when no features were saved`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1"))
        repository.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)
        val before = classifierDataRepository.getWeights()

        repository.revertCorrection(id, "com.example.app", Priority.LOW, timestamp = 2_000)

        assertEquals(before, classifierDataRepository.getWeights())
    }

    @Test
    fun `correctPriority to IMPORTANT increments app_affinity opens for the notification's channel`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = id, channelId = "messages"))

        repository.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        val affinity = classifierDataRepository.getAffinity("com.example.app", "messages")
        assertEquals(1.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `correctPriority to a non-important priority increments app_affinity dismissals for the notification's channel`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = id, channelId = "messages"))

        repository.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        val affinity = classifierDataRepository.getAffinity("com.example.app", "messages")
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `correctPriority leaves app_affinity untouched when no features were saved`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

        repository.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        assertEquals(null, classifierDataRepository.getAffinity("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID))
    }

    @Test
    fun `revertCorrection after correcting to IMPORTANT decrements app_affinity opens back`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = id, channelId = "messages"))
        repository.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        repository.revertCorrection(id, "com.example.app", Priority.IMPORTANT, timestamp = 2_000)

        val affinity = classifierDataRepository.getAffinity("com.example.app", "messages")
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `revertCorrection after correcting to a non-important priority decrements app_affinity dismissals back`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = id, channelId = "messages"))
        repository.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        repository.revertCorrection(id, "com.example.app", Priority.LOW, timestamp = 2_000)

        val affinity = classifierDataRepository.getAffinity("com.example.app", "messages")
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `correctPriority and revertCorrection keep app_affinity scoped to the notification's own channel`() = runTest {
        val messageId = repository.upsert(sampleNotification(key = "msg-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = messageId, channelId = "messages"))
        val promoId = repository.upsert(sampleNotification(key = "promo-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = promoId, channelId = "promo"))

        repository.correctPriority(messageId, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        repository.correctPriority(promoId, "com.example.app", Priority.LOW, timestamp = 2_000)

        val messagesAffinity = classifierDataRepository.getAffinity("com.example.app", "messages")
        val promoAffinity = classifierDataRepository.getAffinity("com.example.app", "promo")
        assertEquals(1.0, messagesAffinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, messagesAffinity?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.0, promoAffinity?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, promoAffinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `markReadWithFeedback for LOW increments dismissals by the weak magnitude and leaves weights untouched`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = id, channelId = "messages"))
        val before = classifierDataRepository.getWeights()

        repository.markReadWithFeedback(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        val affinity = classifierDataRepository.getAffinity("com.example.app", "messages")
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.3, affinity?.dismissals ?: -1.0, 0.0001)
        assertEquals(before, classifierDataRepository.getWeights())
    }

    @Test
    fun `markReadWithFeedback for IMPORTANT increments opens by the weak magnitude and leaves weights untouched`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = id, channelId = "messages"))
        val before = classifierDataRepository.getWeights()

        repository.markReadWithFeedback(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        val affinity = classifierDataRepository.getAffinity("com.example.app", "messages")
        assertEquals(0.3, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
        assertEquals(before, classifierDataRepository.getWeights())
    }

    @Test
    fun `markReadWithFeedback marks the notification read regardless of priority`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

        repository.markReadWithFeedback(id, "com.example.app", Priority.CRITICAL, timestamp = 1_000)

        val notification = repository.observeAll().first().single()
        assertTrue(notification.isRead)
    }

    @Test
    fun `markReadWithFeedback for CRITICAL or SYSTEM does not touch app_affinity`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(notificationId = id, channelId = "messages"))

        repository.markReadWithFeedback(id, "com.example.app", Priority.CRITICAL, timestamp = 1_000)

        assertEquals(null, classifierDataRepository.getAffinity("com.example.app", "messages"))
    }

    @Test
    fun `markReadWithFeedback for LOW logs a READ_HIDDEN event`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

        repository.markReadWithFeedback(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        val events = database.notificationEventDao().observeFor(id).first()
        assertTrue(events.any { it.eventType == NotificationEventType.READ_HIDDEN && it.timestamp == 1_000L })
    }

    @Test
    fun `markReadWithFeedback for IMPORTANT logs a READ_IMPORTANT event`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

        repository.markReadWithFeedback(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        val events = database.notificationEventDao().observeFor(id).first()
        assertTrue(events.any { it.eventType == NotificationEventType.READ_IMPORTANT && it.timestamp == 1_000L })
    }

    @Test
    fun `markReadWithFeedback leaves app_affinity untouched when no features were saved`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

        repository.markReadWithFeedback(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        assertEquals(null, classifierDataRepository.getAffinity("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID))
    }

    @Test
    fun `clearAllData resets pair weights along with global weights and affinity`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(id, channelId = "channel-1"))
        repository.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        assertNotEquals(null, classifierDataRepository.getPairWeights("com.example.app", "channel-1"))

        repository.clearAllData()

        assertEquals(null, classifierDataRepository.getPairWeights("com.example.app", "channel-1"))
        assertEquals(ClassifierWeightsEntity.DEFAULT, classifierDataRepository.getWeights())
    }

    // title включает key — иначе NotificationDao.upsert() схлопывает разные тестовые уведомления
    // с одним packageName в одну строку по findRecentDuplicateByContent (совпадение
    // packageName+title+text в пределах DUPLICATE_CONTENT_WINDOW_MS), ломая тесты, ожидающие
    // несколько отдельных строк.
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
