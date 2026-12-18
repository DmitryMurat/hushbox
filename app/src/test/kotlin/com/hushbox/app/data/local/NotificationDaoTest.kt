package com.hushbox.app.data.local

import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NotificationDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var dao: NotificationDao

    @Before
    fun setUp() {
        database = createInMemoryTestDatabase()
        dao = database.notificationDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `upsert inserts a new row for an unknown key`() = runTest {
        val id = dao.upsert(sampleNotification(key = "key-1"))

        val stored = dao.observeAll().first().single()
        assertEquals(id, stored.id)
        assertEquals("key-1", stored.notificationKey)
    }

    @Test
    fun `upsert inserts a new row for the same key when the content differs`() = runTest {
        val firstId = dao.upsert(sampleNotification(key = "key-1", title = "Original title"))
        val secondId = dao.upsert(sampleNotification(key = "key-1", title = "Updated title", postedAt = 2_000))

        assertNotEquals(firstId, secondId)
        val all = dao.observeAll().first()
        assertEquals(2, all.size)
        assertEquals(setOf("Original title", "Updated title"), all.map { it.title }.toSet())
    }

    @Test
    fun `upsert updates the existing row in place when the content is unchanged`() = runTest {
        val firstId = dao.upsert(sampleNotification(key = "key-1", title = "Same title"))
        val secondId = dao.upsert(sampleNotification(key = "key-1", title = "Same title", postedAt = 2_000))

        assertEquals(firstId, secondId)
        val all = dao.observeAll().first()
        assertEquals(1, all.size)
        assertEquals(2_000L, all.single().postedAt)
    }

    @Test
    fun `absorbRestoredShade keeps the important row when shade text matches`() = runTest {
        val id = dao.insert(
            sampleNotification(key = "key-1", title = "Mail", text = "Hello").copy(
                classifiedPriority = Priority.LOW,
                ratingSnoozed = true,
            ),
        )
        dao.updateCorrectedPriority(id, Priority.IMPORTANT)

        val kept = dao.absorbRestoredShade(
            sampleNotification(key = "key-1", title = "Mail", text = "Hello", postedAt = 2_000).copy(
                classifiedPriority = Priority.IMPORTANT,
            ),
        )

        assertEquals(id, kept.keptId)
        val stored = dao.observeAll().first().single()
        assertEquals(2_000L, stored.postedAt)
        assertEquals(Priority.IMPORTANT, stored.correctedPriority)
        assertEquals(Priority.IMPORTANT, stored.classifiedPriority)
        assertEquals(false, stored.ratingSnoozed)
    }

    @Test
    fun `absorbRestoredShade rewrites the important row when shade text differs and drops the hidden duplicate`() = runTest {
        val importantId = dao.insert(
            sampleNotification(key = "key-1", title = "Mail", text = "From database").copy(
                classifiedPriority = Priority.LOW,
                ratingSnoozed = true,
            ),
        )
        dao.updateCorrectedPriority(importantId, Priority.IMPORTANT)
        val duplicateId = dao.insert(
            sampleNotification(key = "key-1", title = "Mail", text = "From shade", postedAt = 3_000).copy(
                classifiedPriority = Priority.LOW,
                score = 0.1,
                isFavorite = true,
            ),
        )

        val kept = dao.absorbRestoredShade(
            sampleNotification(key = "key-1", title = "Mail", text = "From shade", postedAt = 4_000).copy(
                classifiedPriority = Priority.IMPORTANT,
            ),
        )

        assertEquals(importantId, kept.keptId)
        assertEquals(listOf<String>(), kept.removedAttachmentPaths)
        val stored = dao.observeAll().first().single()
        assertEquals(importantId, stored.id)
        assertEquals("From shade", stored.text)
        assertEquals(4_000L, stored.postedAt)
        assertEquals(Priority.IMPORTANT, stored.correctedPriority)
        assertEquals(true, stored.isFavorite)
        assertEquals(null, dao.findById(duplicateId))
    }

    @Test
    fun `absorbRestoredShade leaves an earlier message with different text`() = runTest {
        val earlierId = dao.insert(
            sampleNotification(key = "key-1", title = "Mail", text = "Older message", postedAt = 500).copy(
                classifiedPriority = Priority.LOW,
            ),
        )
        val importantId = dao.insert(
            sampleNotification(key = "key-1", title = "Mail", text = "Hidden card", postedAt = 1_000).copy(
                classifiedPriority = Priority.LOW,
                ratingSnoozed = true,
            ),
        )
        dao.updateCorrectedPriority(importantId, Priority.IMPORTANT)

        dao.absorbRestoredShade(
            sampleNotification(key = "key-1", title = "Mail", text = "From shade", postedAt = 2_000).copy(
                classifiedPriority = Priority.IMPORTANT,
            ),
        )

        val all = dao.observeAll().first()
        assertEquals(2, all.size)
        assertEquals("Older message", all.first { it.id == earlierId }.text)
        val kept = all.first { it.id == importantId }
        assertEquals("From shade", kept.text)
        assertEquals(Priority.IMPORTANT, kept.correctedPriority)
    }

    @Test
    fun `findIdByKey returns the most recently inserted row for a key with multiple messages`() = runTest {
        dao.upsert(sampleNotification(key = "key-1", title = "First message"))
        val secondId = dao.upsert(sampleNotification(key = "key-1", title = "Second message", postedAt = 2_000))

        assertEquals(secondId, dao.findIdByKey("key-1"))
    }

    @Test
    fun `findIdAndPackageByKey returns id and package of the most recent row`() = runTest {
        dao.upsert(sampleNotification(key = "key-1", title = "First message"))
        val secondId = dao.upsert(sampleNotification(key = "key-1", title = "Second message", postedAt = 2_000))

        val row = dao.findIdAndPackageByKey("key-1")
        assertEquals(secondId, row?.id)
        assertEquals("com.example.app", row?.packageName)
        assertNull(dao.findIdAndPackageByKey("does-not-exist"))
    }

    @Test
    fun `upsert leaves the previous row's isRead untouched when a new message is inserted`() = runTest {
        val id = dao.insert(sampleNotification(key = "key-1").copy(isRead = true))

        val newId = dao.upsert(sampleNotification(key = "key-1", title = "Updated title", postedAt = 3_000))

        val all = dao.observeAll().first()
        assertEquals(true, all.single { it.id == id }.isRead)
        assertEquals(false, all.single { it.id == newId }.isRead)
    }

    @Test
    fun `upsert keeps isRead when the notification is re-posted unchanged`() = runTest {
        val id = dao.insert(sampleNotification(key = "key-1").copy(isRead = true))

        dao.upsert(sampleNotification(key = "key-1", postedAt = 3_000))

        val stored = dao.observeAll().first().single { it.id == id }
        assertEquals(true, stored.isRead)
    }

    @Test
    fun `upsert merges into a recent row with matching content under a different key`() = runTest {
        val firstId = dao.upsert(sampleNotification(key = "key-1", postedAt = 1_000))
        val secondId = dao.upsert(sampleNotification(key = "key-2", postedAt = 2_000))

        assertEquals(firstId, secondId)
        val all = dao.observeAll().first()
        assertEquals(1, all.size)
        assertEquals(2_000L, all.single().postedAt)
        // В шторке жива вторая копия — свайп придёт с её ключом.
        assertEquals("key-2", all.single().notificationKey)
    }

    @Test
    fun `upsert does not merge system-redacted notifications with matching content under different keys`() = runTest {
        val marker = "Sensitive notification content hidden"
        val firstId = dao.upsert(
            sampleNotification(key = "key-1", title = "", text = marker, postedAt = 1_000),
            systemRedactedSensitive = true,
        )
        val secondId = dao.upsert(
            sampleNotification(key = "key-2", title = "", text = marker, postedAt = 2_000),
            systemRedactedSensitive = true,
        )

        assertNotEquals(firstId, secondId)
        assertEquals(2, dao.observeAll().first().size)
    }

    @Test
    fun `upsert does not collapse system-redacted notifications with the same key and content`() = runTest {
        val marker = "Sensitive notification content hidden"
        val firstId = dao.upsert(
            sampleNotification(key = "key-1", title = "", text = marker, postedAt = 1_000),
            systemRedactedSensitive = true,
        )
        val secondId = dao.upsert(
            sampleNotification(key = "key-1", title = "", text = marker, postedAt = 2_000),
            systemRedactedSensitive = true,
        )

        assertNotEquals(firstId, secondId)
        assertEquals(2, dao.observeAll().first().size)
    }

    @Test
    fun `upsert does not merge across different packages even with matching content`() = runTest {
        val firstId = dao.upsert(sampleNotification(key = "key-1", postedAt = 1_000))
        val secondId = dao.upsert(
            sampleNotification(key = "key-2", postedAt = 2_000).copy(packageName = "com.example.other"),
        )

        assertNotEquals(firstId, secondId)
        assertEquals(2, dao.observeAll().first().size)
    }

    @Test
    fun `upsert does not merge into a matching row outside the duplicate window`() = runTest {
        val firstId = dao.upsert(sampleNotification(key = "key-1", postedAt = 1_000))
        val secondId = dao.upsert(sampleNotification(key = "key-2", postedAt = 1_000 + 15_001))

        assertNotEquals(firstId, secondId)
        assertEquals(2, dao.observeAll().first().size)
    }

    @Test
    fun `upsert collapses a percentage progress update into the existing row`() = runTest {
        val firstId = dao.upsert(sampleNotification(key = "key-1", title = "App Market", text = "45%", postedAt = 1_000))
        val secondId = dao.upsert(sampleNotification(key = "key-1", title = "App Market", text = "46%", postedAt = 1_500))

        assertEquals(firstId, secondId)
        val stored = dao.observeAll().first().single()
        assertEquals("46%", stored.text)
        assertEquals(1_500L, stored.postedAt)
    }

    @Test
    fun `upsert collapses a byte counter update into the existing row`() = runTest {
        val firstId = dao.upsert(
            sampleNotification(key = "key-1", title = "Wi-Fi Tethering", text = "870 KB", postedAt = 1_000),
        )
        val secondId = dao.upsert(
            sampleNotification(key = "key-1", title = "Wi-Fi Tethering", text = "874 KB", postedAt = 1_000 + 59_000),
        )

        assertEquals(firstId, secondId)
        val stored = dao.observeAll().first().single()
        assertEquals("874 KB", stored.text)
    }

    @Test
    fun `upsert does not collapse a numeric-only update outside the window`() = runTest {
        val firstId = dao.upsert(sampleNotification(key = "key-1", title = "App Market", text = "45%", postedAt = 1_000))
        val secondId = dao.upsert(
            sampleNotification(key = "key-1", title = "App Market", text = "46%", postedAt = 1_000 + 60_001),
        )

        assertNotEquals(firstId, secondId)
        assertEquals(2, dao.observeAll().first().size)
    }

    @Test
    fun `upsert does not collapse when the text is purely numeric`() = runTest {
        val firstId = dao.upsert(sampleNotification(key = "key-1", title = "New message", text = "123456", postedAt = 1_000))
        val secondId = dao.upsert(
            sampleNotification(key = "key-1", title = "New message", text = "789012", postedAt = 1_500),
        )

        assertNotEquals(firstId, secondId)
        assertEquals(2, dao.observeAll().first().size)
    }

    @Test
    fun `upsert does not collapse when more than digits change`() = runTest {
        val firstId = dao.upsert(
            sampleNotification(key = "key-1", title = "1 device is connected to your mobile data hotspot.", text = "Mobile data used: 607 kB", postedAt = 1_000),
        )
        val secondId = dao.upsert(
            sampleNotification(key = "key-1", title = "2 devices are connected to your mobile data hotspot.", text = "Mobile data used: 609 kB", postedAt = 1_500),
        )

        assertNotEquals(firstId, secondId)
        assertEquals(2, dao.observeAll().first().size)
    }

    @Test
    fun `upsert leaves isRead untouched when collapsing a numeric-only update`() = runTest {
        val id = dao.insert(sampleNotification(key = "key-1", title = "App Market", text = "45%").copy(isRead = true))

        dao.upsert(sampleNotification(key = "key-1", title = "App Market", text = "46%", postedAt = 1_500))

        val stored = dao.observeAll().first().single { it.id == id }
        assertEquals(true, stored.isRead)
    }

    @Test
    fun `observeAll orders by postedAt descending`() = runTest {
        dao.upsert(sampleNotification(key = "key-old", title = "Old title", postedAt = 1_000))
        dao.upsert(sampleNotification(key = "key-new", title = "New title", postedAt = 5_000))

        val all = dao.observeAll().first()
        assertEquals(listOf("key-new", "key-old"), all.map { it.notificationKey })
    }

    @Test
    fun `observeRecent excludes rows older than the window and orders by postedAt descending`() = runTest {
        val now = System.currentTimeMillis()
        dao.upsert(sampleNotification(key = "key-too-old", title = "Too old", postedAt = now - 10_000_000))
        dao.upsert(sampleNotification(key = "key-old", title = "Old", postedAt = now - 1_000))
        dao.upsert(sampleNotification(key = "key-new", title = "New", postedAt = now))

        val recent = dao.observeRecent(windowMs = 60_000).first()

        assertEquals(listOf("key-new", "key-old"), recent.map { it.notification.notificationKey })
    }

    @Test
    fun `observeRecent re-excludes a row once it ages past the window on the next table write`() = runTest {
        val now = System.currentTimeMillis()
        dao.upsert(sampleNotification(key = "key-aging", title = "Aging", postedAt = now - 59_000))

        assertEquals(listOf("key-aging"), dao.observeRecent(windowMs = 60_000).first().map { it.notification.notificationKey })

        // Имитирует «постарение» строки без нового now(): двигаем postedAt в прошлое напрямую и
        // проверяем, что окно, пересчитанное SQLite заново при повторном запросе, больше не берёт эту строку.
        dao.updatePostedAt(dao.findIdByKey("key-aging")!!, now - 61_000)

        assertEquals(emptyList<String>(), dao.observeRecent(windowMs = 60_000).first().map { it.notification.notificationKey })
    }

    @Test
    fun `findIdByKey returns null for an unknown key`() = runTest {
        assertNull(dao.findIdByKey("does-not-exist"))
    }

    @Test
    fun `findIdByKey returns the id once the notification exists`() = runTest {
        val id = dao.upsert(sampleNotification(key = "key-1"))
        assertNotNull(dao.findIdByKey("key-1"))
        assertEquals(id, dao.findIdByKey("key-1"))
    }

    @Test
    fun `deleteOlderThan removes only rows posted before the threshold`() = runTest {
        // postedAt разнесены больше DUPLICATE_CONTENT_WINDOW_MS, иначе upsert смёл бы их в одну строку.
        dao.upsert(sampleNotification(key = "key-old", postedAt = 1_000))
        dao.upsert(sampleNotification(key = "key-new", postedAt = 20_000))

        val deleted = dao.deleteOlderThan(threshold = 10_000)

        assertEquals(1, deleted)
        val remaining = dao.observeAll().first()
        assertEquals(listOf("key-new"), remaining.map { it.notificationKey })
    }

    @Test
    fun `deleteOlderThan cascades to notification_features and notification_events of the deleted rows`() = runTest {
        val id = dao.upsert(sampleNotification(key = "key-old", postedAt = 1_000))
        database.notificationFeatureDao().upsert(
            NotificationFeatureEntity(
                notificationId = id,
                appCategory = null,
                channelId = null,
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 0,
            ),
        )
        database.notificationEventDao().insert(
            NotificationEventEntity(notificationId = id, eventType = NotificationEventType.POSTED, timestamp = 1_000),
        )

        dao.deleteOlderThan(threshold = 5_000)

        assertNull(database.notificationFeatureDao().findFor(id))
        assertEquals(emptyList<NotificationEventEntity>(), database.notificationEventDao().observeFor(id).first())
    }

    @Test
    fun `deleteOlderThan does not remove favorite notifications even if older than the threshold`() = runTest {
        // postedAt разнесены больше DUPLICATE_CONTENT_WINDOW_MS, иначе upsert смёл бы их в одну строку.
        // Оба ниже порога threshold, чтобы проверить, что избранное не удаляется, несмотря на возраст.
        val favoriteId = dao.upsert(sampleNotification(key = "key-favorite", postedAt = 1_000))
        dao.upsert(sampleNotification(key = "key-old", postedAt = 17_000))
        dao.setFavorite(favoriteId, true)

        val deleted = dao.deleteOlderThan(threshold = 20_000)

        assertEquals(1, deleted)
        val remaining = dao.observeAll().first()
        assertEquals(listOf("key-favorite"), remaining.map { it.notificationKey })
    }

    @Test
    fun `setFavorite toggles the flag and pagingSourceFavorites returns only favorite rows`() = runTest {
        val favoriteId = dao.upsert(sampleNotification(key = "key-favorite", title = "Favorite"))
        dao.upsert(sampleNotification(key = "key-other", title = "Other"))

        dao.setFavorite(favoriteId, true)

        val favorites = dao.pagingSourceFavorites(packageName = null, query = null).load(
            androidx.paging.PagingSource.LoadParams.Refresh(key = null, loadSize = 10, placeholdersEnabled = false),
        ) as androidx.paging.PagingSource.LoadResult.Page
        assertEquals(listOf("key-favorite"), favorites.data.map { it.notification.notificationKey })

        dao.setFavorite(favoriteId, false)
        val afterUnset = dao.pagingSourceFavorites(packageName = null, query = null).load(
            androidx.paging.PagingSource.LoadParams.Refresh(key = null, loadSize = 10, placeholdersEnabled = false),
        ) as androidx.paging.PagingSource.LoadResult.Page
        assertEquals(emptyList<String>(), afterUnset.data.map { it.notification.notificationKey })
    }

    @Test
    fun `pagingSource hides whitelisted and blacklisted rows when showRuleNotifications is false, shows them when true`() = runTest {
        // Разное title — иначе upsert() схлопнул бы записи в одну по дедупликации содержимого
        // (см. NotificationDao.upsert/findRecentDuplicateByContent).
        dao.upsert(sampleNotification(key = "key-plain", title = "Plain"))
        dao.upsert(sampleNotification(key = "key-whitelisted", title = "Whitelisted").copy(isWhitelisted = true))
        dao.upsert(sampleNotification(key = "key-blacklisted", title = "Blacklisted").copy(isBlacklisted = true))

        val hidden = dao.pagingSource(packageName = null, query = null, showRuleNotifications = false).load(
            androidx.paging.PagingSource.LoadParams.Refresh(key = null, loadSize = 10, placeholdersEnabled = false),
        ) as androidx.paging.PagingSource.LoadResult.Page
        assertEquals(listOf("key-plain"), hidden.data.map { it.notification.notificationKey })

        val shown = dao.pagingSource(packageName = null, query = null, showRuleNotifications = true).load(
            androidx.paging.PagingSource.LoadParams.Refresh(key = null, loadSize = 10, placeholdersEnabled = false),
        ) as androidx.paging.PagingSource.LoadResult.Page
        assertEquals(
            setOf("key-plain", "key-whitelisted", "key-blacklisted"),
            shown.data.map { it.notification.notificationKey }.toSet(),
        )
    }

    @Test
    fun `pagingSource joins notification_features and returns null features when absent`() = runTest {
        val withFeaturesId = dao.upsert(sampleNotification(key = "key-with-features", title = "With features"))
        dao.upsert(sampleNotification(key = "key-without-features", title = "Without features"))
        database.notificationFeatureDao().upsert(
            NotificationFeatureEntity(
                notificationId = withFeaturesId,
                appCategory = null,
                channelId = "channel-1",
                channelImportance = 3,
                hasSensitiveKeyword = true,
                hourOfDay = 9,
            ),
        )

        val page = dao.pagingSource(packageName = null, query = null, showRuleNotifications = true).load(
            androidx.paging.PagingSource.LoadParams.Refresh(key = null, loadSize = 10, placeholdersEnabled = false),
        ) as androidx.paging.PagingSource.LoadResult.Page

        val withFeatures = page.data.single { it.notification.notificationKey == "key-with-features" }
        assertEquals("channel-1", withFeatures.features?.channelId)
        assertEquals(true, withFeatures.features?.hasSensitiveKeyword)

        val withoutFeatures = page.data.single { it.notification.notificationKey == "key-without-features" }
        assertNull(withoutFeatures.features)
    }

    @Test
    fun `setSnoozedUntil sets and clears the field`() = runTest {
        val id = dao.upsert(sampleNotification(key = "key-1"))

        dao.setSnoozedUntil(id, 5_000)
        assertEquals(5_000L, dao.observeAll().first().single().snoozedUntil)

        dao.setSnoozedUntil(id, null)
        assertNull(dao.observeAll().first().single().snoozedUntil)
    }

    @Test
    fun `getAllSnoozed returns only rows with a non-null snoozedUntil, regardless of how far in the future`() = runTest {
        // Разные title — иначе upsert() схлопнул бы записи в одну по дедупликации содержимого
        // (см. NotificationDao.upsert/findRecentDuplicateByContent).
        val dueId = dao.upsert(sampleNotification(key = "key-due", title = "Due", postedAt = 1_000))
        dao.setSnoozedUntil(dueId, 10_000)
        val futureId = dao.upsert(sampleNotification(key = "key-future", title = "Future", postedAt = 2_000))
        dao.setSnoozedUntil(futureId, 20_000)
        dao.upsert(sampleNotification(key = "key-not-snoozed", title = "Not snoozed", postedAt = 3_000))

        val snoozed = dao.getAllSnoozed()

        assertEquals(setOf("key-due", "key-future"), snoozed.map { it.notificationKey }.toSet())
    }

    @Test
    fun `setQueuedForQuietMode sets the flag and clearQueuedForQuietMode resets it`() = runTest {
        val id = dao.upsert(sampleNotification(key = "key-1"))

        dao.setQueuedForQuietMode(id)
        assertEquals(true, dao.observeAll().first().single().queuedForQuietMode)

        dao.clearQueuedForQuietMode(listOf(id))
        assertEquals(false, dao.observeAll().first().single().queuedForQuietMode)
    }

    @Test
    fun `getAllQueuedForQuietMode returns only flagged rows ordered by postedAt ascending`() = runTest {
        val laterId = dao.upsert(sampleNotification(key = "key-later", title = "Later", postedAt = 2_000))
        dao.setQueuedForQuietMode(laterId)
        val earlierId = dao.upsert(sampleNotification(key = "key-earlier", title = "Earlier", postedAt = 1_000))
        dao.setQueuedForQuietMode(earlierId)
        dao.upsert(sampleNotification(key = "key-not-queued", title = "Not queued", postedAt = 3_000))

        val queued = dao.getAllQueuedForQuietMode()

        assertEquals(listOf("key-earlier", "key-later"), queued.map { it.notificationKey })
    }

    @Test
    fun `findById returns the row for a known id and null for an unknown one`() = runTest {
        val id = dao.upsert(sampleNotification(key = "key-1"))

        assertEquals("key-1", dao.findById(id)?.notificationKey)
        assertNull(dao.findById(id + 1_000))
    }

    @Test
    fun `observeHiddenLowCountsByDay counts classifiedPriority LOW even when score is high`() = runTest {
        val now = System.currentTimeMillis()
        // insert, не upsert: одинаковые title/text в окне дублей слились бы в одну строку.
        dao.insert(
            sampleNotification(key = "low-high-score", postedAt = now).copy(
                score = 0.9,
                classifiedPriority = Priority.LOW,
            ),
        )
        dao.insert(
            sampleNotification(key = "important-low-score", postedAt = now).copy(
                score = 0.1,
                classifiedPriority = Priority.IMPORTANT,
            ),
        )

        val counts = dao.observeHiddenLowCountsByDay(WINDOW_MS).first()
        assertEquals(1, counts.sumOf { it.count })
    }

    @Test
    fun `observeHiddenLowCountsByDay does not count CRITICAL with a low model score`() = runTest {
        val now = System.currentTimeMillis()
        dao.insert(
            sampleNotification(key = "critical-low-score", postedAt = now).copy(
                score = 0.1,
                classifiedPriority = Priority.CRITICAL,
            ),
        )
        dao.insert(
            sampleNotification(key = "low", postedAt = now).copy(
                score = 0.1,
                classifiedPriority = Priority.LOW,
            ),
        )

        val counts = dao.observeHiddenLowCountsByDay(WINDOW_MS).first()
        assertEquals(1, counts.sumOf { it.count })
    }

    @Test
    fun `observeHiddenLowCountsByDay ignores raw score when classifiedPriority is missing`() = runTest {
        val now = System.currentTimeMillis()
        dao.insert(
            sampleNotification(key = "score-only", postedAt = now).copy(score = 0.1),
        )

        val counts = dao.observeHiddenLowCountsByDay(WINDOW_MS).first()
        assertEquals(0, counts.sumOf { it.count })
    }

    @Test
    fun `observeHiddenLowCountsByDay excludes system whitelist blacklist and empty text`() = runTest {
        val now = System.currentTimeMillis()
        dao.insert(
            sampleNotification(key = "system", postedAt = now).copy(
                classifiedPriority = Priority.LOW,
                isSystem = true,
            ),
        )
        dao.insert(
            sampleNotification(key = "whitelisted", postedAt = now).copy(
                classifiedPriority = Priority.LOW,
                isWhitelisted = true,
            ),
        )
        dao.insert(
            sampleNotification(key = "blacklisted", postedAt = now).copy(
                classifiedPriority = Priority.LOW,
                isBlacklisted = true,
            ),
        )
        dao.insert(
            sampleNotification(key = "empty", title = "  ", text = "", postedAt = now).copy(
                classifiedPriority = Priority.LOW,
            ),
        )
        dao.insert(
            sampleNotification(key = "counted", postedAt = now).copy(
                classifiedPriority = Priority.LOW,
            ),
        )

        val counts = dao.observeHiddenLowCountsByDay(WINDOW_MS).first()
        assertEquals(1, counts.sumOf { it.count })
    }

    private companion object {
        const val WINDOW_MS = 14L * 24 * 60 * 60 * 1000
    }

    private fun sampleNotification(
        key: String,
        title: String? = "Title",
        text: String? = "Text",
        postedAt: Long = 1_000,
    ) = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
        title = title,
        text = text,
        postedAt = postedAt,
    )
}
