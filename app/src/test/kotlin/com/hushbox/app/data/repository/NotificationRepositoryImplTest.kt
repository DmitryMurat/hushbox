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
import com.hushbox.app.notification.NotificationAttachmentStore
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class NotificationRepositoryImplTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var classifierDataRepository: ClassifierDataRepository
    private lateinit var classifierFeedback: ClassifierFeedbackUseCase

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
        classifierFeedback = ClassifierFeedbackUseCase(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
        )
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            classifierFeedback,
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
    fun `observeToday returns notifications posted today but not ones posted yesterday`() = runTest {
        val zoneId = java.time.ZoneId.systemDefault()
        val startOfToday = java.time.LocalDate.now(zoneId).atStartOfDay(zoneId).toInstant().toEpochMilli()
        repository.upsert(sampleNotification(key = "today").copy(postedAt = startOfToday + 1_000))
        repository.upsert(sampleNotification(key = "yesterday").copy(postedAt = startOfToday - 1_000))

        val today = repository.observeToday().first()

        assertEquals(listOf("today"), today.map { it.notificationKey })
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
    fun `clearAllData resets pair weights along with global weights and affinity`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(sampleFeatures(id, channelId = "channel-1"))
        classifierFeedback.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        assertNotEquals(null, classifierDataRepository.getPairWeights("com.example.app", "channel-1"))

        repository.clearAllData()

        assertEquals(null, classifierDataRepository.getPairWeights("com.example.app", "channel-1"))
        assertEquals(ClassifierWeightsEntity.DEFAULT, classifierDataRepository.getWeights())
    }

    @Test
    fun `delete removes the notification's attachment file from disk`() = runTest {
        val path = writeAttachmentFile("key-1.jpg")
        val id = repository.upsert(sampleNotification(key = "key-1").copy(attachmentPath = path))

        repository.delete(id)

        assertFalse("attachment file should be deleted along with the row", File(path).exists())
    }

    @Test
    fun `delete is a no-op on disk when the row has no attachment`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1"))

        // Не должно бросать исключение, даже если attachmentPath == null.
        repository.delete(id)

        assertEquals(0, repository.observeAll().first().size)
    }

    @Test
    fun `pruneOlderThan removes attachment files only for the rows it actually prunes`() = runTest {
        val oldPath = writeAttachmentFile("old.jpg")
        val recentPath = writeAttachmentFile("recent.jpg")
        repository.upsert(sampleNotification(key = "key-old").copy(postedAt = 1_000, attachmentPath = oldPath))
        repository.upsert(sampleNotification(key = "key-recent").copy(postedAt = 10_000, attachmentPath = recentPath))

        repository.pruneOlderThan(thresholdMillis = 5_000)

        assertFalse("attachment of the pruned (old) row should be deleted", File(oldPath).exists())
        assertTrue("attachment of the surviving (recent) row should be kept", File(recentPath).exists())
    }

    @Test
    fun `pruneOlderThan keeps the attachment file of a favorited row even though it's old`() = runTest {
        val path = writeAttachmentFile("favorite.jpg")
        val id = repository.upsert(sampleNotification(key = "key-1").copy(postedAt = 1_000, attachmentPath = path))
        repository.setFavorite(id, true)

        repository.pruneOlderThan(thresholdMillis = 5_000)

        assertTrue("favorited rows are excluded from pruning, so their attachment must survive", File(path).exists())
    }

    @Test
    fun `clearAllData removes every attachment file on disk`() = runTest {
        val pathA = writeAttachmentFile("a.jpg")
        val pathB = writeAttachmentFile("b.jpg")
        repository.upsert(sampleNotification(key = "key-a").copy(attachmentPath = pathA))
        repository.upsert(sampleNotification(key = "key-b").copy(attachmentPath = pathB))

        repository.clearAllData()

        assertFalse(File(pathA).exists())
        assertFalse(File(pathB).exists())
    }

    /** Записывает файл-заглушку в каталог вложений приложения (см. [NotificationAttachmentStore])
     *  и возвращает его абсолютный путь — для этих тестов важно только само существование файла на
     *  диске, не его реальное содержимое. */
    private fun writeAttachmentFile(name: String): String {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val file = File(NotificationAttachmentStore.dir(context), name)
        file.writeBytes(byteArrayOf(1, 2, 3))
        return file.absolutePath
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
