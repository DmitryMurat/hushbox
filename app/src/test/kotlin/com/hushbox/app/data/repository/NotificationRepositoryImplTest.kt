package com.hushbox.app.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureEntity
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
            database.appSettingsDao(),
            database.criticalPackageDao(),
            database.appRuleDao(),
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
        assertEquals(1, affinity?.opens)
        assertEquals(0, affinity?.dismissals)
    }

    @Test
    fun `recordEventForKey DISMISSED increments app_affinity dismissals for the notification's package`() = runTest {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

        repository.recordEventForKey("key-1", NotificationEventType.DISMISSED, timestamp = 4_000)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(0, affinity?.opens)
        assertEquals(1, affinity?.dismissals)
    }

    @Test
    fun `recordEventForKey keeps affinity independent per channel within the same package`() = runTest {
        val messageId = repository.upsert(sampleNotification(key = "msg-1", packageName = "com.example.app"))
        repository.saveFeatures(sampleFeatures(notificationId = messageId, channelId = "messages"))
        val promoId = repository.upsert(sampleNotification(key = "promo-1", packageName = "com.example.app"))
        repository.saveFeatures(sampleFeatures(notificationId = promoId, channelId = "promo"))

        repository.recordEventForKey("msg-1", NotificationEventType.OPENED, timestamp = 1_000)
        repository.recordEventForKey("promo-1", NotificationEventType.DISMISSED, timestamp = 2_000)

        val messagesAffinity = repository.getAffinity("com.example.app", "messages")
        val promoAffinity = repository.getAffinity("com.example.app", "promo")
        assertEquals(1, messagesAffinity?.opens)
        assertEquals(0, messagesAffinity?.dismissals)
        assertEquals(1.0, messagesAffinity?.score ?: -1.0, 0.0001)
        assertEquals(0, promoAffinity?.opens)
        assertEquals(1, promoAffinity?.dismissals)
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
        repository.saveFeatures(
            NotificationFeatureEntity(
                notificationId = id,
                appCategory = null,
                channelId = null,
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        val before = repository.getWeights()

        repository.recordEventForKey("key-1", NotificationEventType.OPENED, timestamp = 4_000)

        val after = repository.getWeights()
        assertNotEquals(before.wBias, after.wBias, 0.0)
        assertEquals(4_000L, after.updatedAt)
    }

    @Test
    fun `recordEventForKey leaves weights untouched when no features were saved`() = runTest {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        val before = repository.getWeights()

        repository.recordEventForKey("key-1", NotificationEventType.OPENED, timestamp = 4_000)

        assertEquals(before, repository.getWeights())
    }

    @Test
    fun `getWeights returns DEFAULT before any personalization happened`() = runTest {
        assertEquals(ClassifierWeightsEntity.DEFAULT.copy(updatedAt = 0L), repository.getWeights().copy(updatedAt = 0L))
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
    fun `getPinnedPriority returns null before any override was set`() = runTest {
        assertEquals(null, repository.getPinnedPriority("com.example.app"))
    }

    @Test
    fun `setPinnedPriority makes getPinnedPriority return the pinned value`() = runTest {
        repository.setPinnedPriority("com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        assertEquals(Priority.IMPORTANT, repository.getPinnedPriority("com.example.app"))
    }

    @Test
    fun `setPinnedPriority overwrites a previously pinned value for the same package`() = runTest {
        repository.setPinnedPriority("com.example.app", Priority.LOW, timestamp = 1_000)
        repository.setPinnedPriority("com.example.app", Priority.CRITICAL, timestamp = 2_000)

        assertEquals(Priority.CRITICAL, repository.getPinnedPriority("com.example.app"))
    }

    @Test
    fun `clearPinnedPriority resets getPinnedPriority back to null`() = runTest {
        repository.setPinnedPriority("com.example.app", Priority.LOW, timestamp = 1_000)

        repository.clearPinnedPriority("com.example.app")

        assertEquals(null, repository.getPinnedPriority("com.example.app"))
    }

    @Test
    fun `pinned priority is scoped per package`() = runTest {
        repository.setPinnedPriority("com.example.app", Priority.LOW, timestamp = 1_000)

        assertEquals(null, repository.getPinnedPriority("com.example.other"))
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
        repository.saveFeatures(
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
        val afterCorrection = repository.getWeights()

        repository.revertCorrection(id, "com.example.app", Priority.LOW, timestamp = 2_000)

        val afterRevert = repository.getWeights()
        assertNotEquals(afterCorrection.wBias, afterRevert.wBias, 0.0)
        assertEquals(2_000L, afterRevert.updatedAt)
    }

    @Test
    fun `revertCorrection leaves weights untouched when no features were saved`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1"))
        repository.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)
        val before = repository.getWeights()

        repository.revertCorrection(id, "com.example.app", Priority.LOW, timestamp = 2_000)

        assertEquals(before, repository.getWeights())
    }

    @Test
    fun `correctPriority to IMPORTANT increments app_affinity opens for the notification's channel`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        repository.saveFeatures(sampleFeatures(notificationId = id, channelId = "messages"))

        repository.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        val affinity = repository.getAffinity("com.example.app", "messages")
        assertEquals(1, affinity?.opens)
        assertEquals(0, affinity?.dismissals)
    }

    @Test
    fun `correctPriority to a non-important priority increments app_affinity dismissals for the notification's channel`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        repository.saveFeatures(sampleFeatures(notificationId = id, channelId = "messages"))

        repository.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        val affinity = repository.getAffinity("com.example.app", "messages")
        assertEquals(0, affinity?.opens)
        assertEquals(1, affinity?.dismissals)
    }

    @Test
    fun `correctPriority leaves app_affinity untouched when no features were saved`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

        repository.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        assertEquals(null, repository.getAffinity("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID))
    }

    @Test
    fun `revertCorrection after correcting to IMPORTANT decrements app_affinity opens back`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        repository.saveFeatures(sampleFeatures(notificationId = id, channelId = "messages"))
        repository.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        repository.revertCorrection(id, "com.example.app", Priority.IMPORTANT, timestamp = 2_000)

        val affinity = repository.getAffinity("com.example.app", "messages")
        assertEquals(0, affinity?.opens)
        assertEquals(0, affinity?.dismissals)
    }

    @Test
    fun `revertCorrection after correcting to a non-important priority decrements app_affinity dismissals back`() = runTest {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        repository.saveFeatures(sampleFeatures(notificationId = id, channelId = "messages"))
        repository.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        repository.revertCorrection(id, "com.example.app", Priority.LOW, timestamp = 2_000)

        val affinity = repository.getAffinity("com.example.app", "messages")
        assertEquals(0, affinity?.opens)
        assertEquals(0, affinity?.dismissals)
    }

    @Test
    fun `correctPriority and revertCorrection keep app_affinity scoped to the notification's own channel`() = runTest {
        val messageId = repository.upsert(sampleNotification(key = "msg-1", packageName = "com.example.app"))
        repository.saveFeatures(sampleFeatures(notificationId = messageId, channelId = "messages"))
        val promoId = repository.upsert(sampleNotification(key = "promo-1", packageName = "com.example.app"))
        repository.saveFeatures(sampleFeatures(notificationId = promoId, channelId = "promo"))

        repository.correctPriority(messageId, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        repository.correctPriority(promoId, "com.example.app", Priority.LOW, timestamp = 2_000)

        val messagesAffinity = repository.getAffinity("com.example.app", "messages")
        val promoAffinity = repository.getAffinity("com.example.app", "promo")
        assertEquals(1, messagesAffinity?.opens)
        assertEquals(0, messagesAffinity?.dismissals)
        assertEquals(0, promoAffinity?.opens)
        assertEquals(1, promoAffinity?.dismissals)
    }

    @Test
    fun `matchesEnabledRule is false when no rule was created`() = runTest {
        assertTrue(!repository.matchesEnabledRule("com.example.app", "messages"))
    }

    @Test
    fun `matchesEnabledRule is true for an exact enabled channel rule`() = runTest {
        repository.upsertRule(AppRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1_000))

        assertTrue(repository.matchesEnabledRule("com.example.app", "messages"))
        assertTrue(!repository.matchesEnabledRule("com.example.app", "promo"))
    }

    @Test
    fun `matchesEnabledRule falls back to a null channelId as ALL_CHANNELS_ID`() = runTest {
        repository.upsertRule(AppRuleEntity("com.example.app", AppRuleEntity.ALL_CHANNELS_ID, enabled = true, createdAt = 1_000))

        assertTrue(repository.matchesEnabledRule("com.example.app", null))
    }

    @Test
    fun `deleteRule removes it from observeRules`() = runTest {
        repository.upsertRule(AppRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1_000))

        repository.deleteRule("com.example.app", "messages")

        assertTrue(repository.observeRules().first().isEmpty())
    }

    @Test
    fun `setRuleEnabled flips enabled without deleting the rule`() = runTest {
        repository.upsertRule(AppRuleEntity("com.example.app", "messages", enabled = true, createdAt = 1_000))

        repository.setRuleEnabled("com.example.app", "messages", false)

        assertTrue(!repository.matchesEnabledRule("com.example.app", "messages"))
        assertEquals(1, repository.observeRules().first().size)
    }

    @Test
    fun `getChannelsSeenFor returns distinct channels seen for that package only`() = runTest {
        val messageId = repository.upsert(sampleNotification(key = "msg-1", packageName = "com.example.app"))
        repository.saveFeatures(sampleFeatures(notificationId = messageId, channelId = "messages"))
        val otherAppId = repository.upsert(sampleNotification(key = "other-1", packageName = "com.example.other"))
        repository.saveFeatures(sampleFeatures(notificationId = otherAppId, channelId = "promo"))

        val channels = repository.getChannelsSeenFor("com.example.app")

        assertEquals(listOf("messages"), channels)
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
