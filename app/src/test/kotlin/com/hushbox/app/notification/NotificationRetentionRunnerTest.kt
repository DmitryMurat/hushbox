package com.hushbox.app.notification

import com.hushbox.app.data.local.resetHushboxRetentionStorage
import com.hushbox.app.data.local.retentionStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val DAY_MS = 24 * 60 * 60 * 1000L

@RunWith(RobolectricTestRunner::class)
class NotificationRetentionRunnerTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var retentionStore: RetentionStore
    private lateinit var runner: NotificationRetentionRunner

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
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
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.resetHushboxRetentionStorage()
        retentionStore = context.retentionStore()
        runner = NotificationRetentionRunner(repository, classifierDataRepository, retentionStore, CoroutineScope(SupervisorJob()))
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `pruneIfDue deletes notifications older than retentionDays and records lastPruneAt`() = runTest {
        val now = 100 * DAY_MS
        database.notificationDao().upsert(sampleNotification(key = "old", postedAt = now - 31 * DAY_MS))
        database.notificationDao().upsert(sampleNotification(key = "recent", postedAt = now - 1 * DAY_MS))
        retentionStore.setRetentionDays(30)

        runner.pruneIfDue(now)

        val remaining = repository.observeAll().first()
        assertEquals(listOf("recent"), remaining.map { it.notificationKey })
        assertEquals(now, retentionStore.lastPruneAt)
    }

    @Test
    fun `pruneIfDue is a no-op when it already ran within the last day`() = runTest {
        val now = 100 * DAY_MS
        database.notificationDao().upsert(sampleNotification(key = "old", postedAt = now - 31 * DAY_MS))
        retentionStore.setRetentionDays(30)
        retentionStore.lastPruneAt = now - (DAY_MS / 2)

        runner.pruneIfDue(now)

        assertEquals(1, repository.observeAll().first().size)
    }

    @Test
    fun `pruneIfDue runs when it never ran before`() = runTest {
        val now = 100 * DAY_MS
        database.notificationDao().upsert(sampleNotification(key = "old", postedAt = now - 31 * DAY_MS))
        retentionStore.setRetentionDays(30)

        runner.pruneIfDue(now)

        assertTrue(repository.observeAll().first().isEmpty())
    }

    @Test
    fun `pruneIfDue deletes affinity and pair weights older than retentionDays`() = runTest {
        val now = 100 * DAY_MS
        database.appAffinityDao().upsert(
            com.hushbox.app.data.local.AppAffinityEntity(
                packageName = "com.old",
                channelId = "ch",
                opens = 1.0,
                dismissals = 0.0,
                score = 1.0,
                updatedAt = now - 31 * DAY_MS,
            ),
        )
        database.appAffinityDao().upsert(
            com.hushbox.app.data.local.AppAffinityEntity(
                packageName = "com.recent",
                channelId = "ch",
                opens = 1.0,
                dismissals = 0.0,
                score = 1.0,
                updatedAt = now - 1 * DAY_MS,
            ),
        )
        database.classifierWeightsPairDao().upsert(
            com.hushbox.app.data.local.ClassifierWeightsPairEntity(
                packageName = "com.old",
                channelId = "ch",
                wBias = 0.1,
                wChannelImportance = 0.1,
                wCategoryPrior = 0.1,
                wAffinity = 0.1,
                updateCount = 1,
                updatedAt = now - 31 * DAY_MS,
            ),
        )
        database.contentAffinityDao().upsert(
            com.hushbox.app.data.local.ContentAffinityEntity(
                packageName = "com.old",
                channelId = "ch",
                templateId = "tpl-old",
                preview = "старый",
                opens = 0.0,
                dismissals = 3.0,
                score = 0.0,
                updatedAt = now - 31 * DAY_MS,
            ),
        )
        retentionStore.setRetentionDays(30)
        retentionStore.lastPruneAt = 0L

        runner.pruneIfDue(now)

        assertTrue(database.classifierWeightsPairDao().observeAll().first().isEmpty())
        assertTrue(database.contentAffinityDao().observeAll().first().isEmpty())
    }

    @Test
    fun `pruneIfDue keeps favorite notifications even when older than retentionDays`() = runTest {
        val now = 100 * DAY_MS
        val oldFavoriteId = database.notificationDao().upsert(
            sampleNotification(key = "old-favorite", postedAt = now - 31 * DAY_MS),
        )
        database.notificationDao().setFavorite(oldFavoriteId, true)
        // Другой текст: одинаковые title/text в окне 15 с склеиваются в одну строку
        // (см. NotificationDao.upsert) и тест перестаёт различать избранное и обычное.
        database.notificationDao().upsert(
            sampleNotification(key = "old", postedAt = now - 31 * DAY_MS).copy(text = "Other"),
        )
        retentionStore.setRetentionDays(30)

        runner.pruneIfDue(now)

        assertEquals(listOf("old-favorite"), repository.observeAll().first().map { it.notificationKey })
    }

    private fun sampleNotification(key: String, postedAt: Long) = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
        title = "Title",
        text = "Text",
        postedAt = postedAt,
    )
}
