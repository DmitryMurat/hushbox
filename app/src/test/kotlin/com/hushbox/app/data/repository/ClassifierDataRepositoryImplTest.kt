package com.hushbox.app.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairDao
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.notification.ContentTemplatePolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class ClassifierDataRepositoryImplTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: ClassifierDataRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
        database.notificationEventDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            database.contentAffinityDao(), database.senderAffinityDao(),
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `saveFeatures and getFeatures round-trip by notificationId`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification())

        repository.saveFeatures(sampleFeatures(notificationId = id, channelId = "messages"))

        assertEquals("messages", repository.getFeatures(id)?.channelId)
    }

    @Test
    fun `batch getFeatures returns a map keyed by notificationId`() = runTest {
        val id1 = database.notificationDao().upsert(sampleNotification("key-1"))
        val id2 = database.notificationDao().upsert(sampleNotification("key-2"))
        repository.saveFeatures(sampleFeatures(notificationId = id1, channelId = "messages"))
        repository.saveFeatures(sampleFeatures(notificationId = id2, channelId = "promo"))

        val result = repository.getFeatures(listOf(id1, id2))

        assertEquals("messages", result[id1]?.channelId)
        assertEquals("promo", result[id2]?.channelId)
    }

    @Test
    fun `getAffinity returns null before any affinity was recorded`() = runTest {
        assertNull(repository.getAffinity("com.example.app", "messages"))
    }

    @Test
    fun `getAffinity and observeAffinities see rows written directly through the dao`() = runTest {
        database.appAffinityDao().incrementOpen("com.example.app", "messages", timestamp = 1_000, magnitude = 1.0)

        assertEquals(1.0, repository.getAffinity("com.example.app", "messages")?.opens ?: -1.0, 0.0001)
        assertEquals(1, repository.observeAffinities().first().size)
    }

    @Test
    fun `getWeights returns DEFAULT before any weights were saved`() = runTest {
        assertEquals(ClassifierWeightsEntity.DEFAULT.copy(updatedAt = 0L), repository.getWeights().copy(updatedAt = 0L))
    }

    @Test
    fun `saveWeights and getWeights round-trip`() = runTest {
        val custom = ClassifierWeightsEntity.DEFAULT.copy(wBias = -2.5, updatedAt = 5_000)

        repository.saveWeights(custom)

        assertEquals(custom, repository.getWeights())
    }

    @Test
    fun `getPairWeights returns null before the pair ever trained`() = runTest {
        assertNull(repository.getPairWeights("com.example.app", "messages"))
    }

    @Test
    fun `getPairWeights and observePairWeights see rows written directly through the dao`() = runTest {
        database.classifierWeightsPairDao().upsert(
            ClassifierWeightsPairEntity(
                packageName = "com.example.app",
                channelId = "messages",
                wBias = ClassifierWeightsEntity.DEFAULT.wBias,
                wChannelImportance = ClassifierWeightsEntity.DEFAULT.wChannelImportance,
                wCategoryPrior = ClassifierWeightsEntity.DEFAULT.wCategoryPrior,
                wAffinity = ClassifierWeightsEntity.DEFAULT.wAffinity,
                updateCount = 1,
                updatedAt = 1_000,
            ),
        )

        assertEquals(1, repository.getPairWeights("com.example.app", "messages")?.updateCount)
        assertEquals(1, repository.observePairWeights().first().size)
    }

    // Смысл всей сессии кэширования — убрать повторные suspend-запросы к Room с пути к
    // cancelNotification(). Тесты выше проверяют только корректность значений; эти три проверяют,
    // что кэш реально экономит DAO-вызовы — иначе можно было бы случайно откатить cache-aside на
    // прямые обращения к DAO, и ни один тест бы не покраснел.

    @Test
    fun `getWeights only queries the dao once, second call hits the cache`() = runTest {
        val countingDao = CountingClassifierWeightsDao(database.classifierWeightsDao())
        val repo = ClassifierDataRepositoryImpl(database.notificationFeatureDao(), database.notificationEventDao(), database.appAffinityDao(), countingDao, database.classifierWeightsPairDao(), database.contentAffinityDao(), database.senderAffinityDao())

        // Ни одной строки classifier_weights ещё нет — первый вызов промахивается мимо кэша,
        // читает DAO (получает null, откатывается на DEFAULT) и кэширует именно DEFAULT.
        repo.getWeights()
        repo.getWeights()

        assertEquals(1, countingDao.getCallCount.get())
    }

    @Test
    fun `getPairWeights only queries the dao once for the same pair, including a confirmed absence`() = runTest {
        val countingDao = CountingClassifierWeightsPairDao(database.classifierWeightsPairDao())
        val repo = ClassifierDataRepositoryImpl(database.notificationFeatureDao(), database.notificationEventDao(), database.appAffinityDao(), database.classifierWeightsDao(), countingDao, database.contentAffinityDao(), database.senderAffinityDao())

        // Пара без строки — самый частый случай (большинство пар редко используемые); подтверждённое
        // отсутствие тоже должно кэшироваться, а не читаться из БД заново на каждое уведомление.
        assertNull(repo.getPairWeights("com.example.app", "messages"))
        assertNull(repo.getPairWeights("com.example.app", "messages"))

        assertEquals(1, countingDao.getCallCount.get())
    }

    @Test
    fun `getAffinity only queries the dao once for the same pair, including a confirmed absence`() = runTest {
        val countingDao = CountingAppAffinityDao(database.appAffinityDao())
        val repo = ClassifierDataRepositoryImpl(database.notificationFeatureDao(), database.notificationEventDao(), countingDao, database.classifierWeightsDao(), database.classifierWeightsPairDao(), database.contentAffinityDao(), database.senderAffinityDao())

        assertNull(repo.getAffinity("com.example.app", "messages"))
        assertNull(repo.getAffinity("com.example.app", "messages"))

        assertEquals(1, countingDao.findCallCount.get())
    }

    // Регресс: affinityCache/pairWeightsCache раньше были immutable Map за @Volatile-полем,
    // обновляемым как `map = map + (key to value)` — при двух конкурентных записях (даже в РАЗНЫЕ
    // ключи) та, что присваивает поле последней, стирала изменение другой (classic lost update).
    // На ConcurrentHashMap с точечным map[key] = value этой гонки нет — тест бьёт по большому числу
    // разных пар реально параллельно (Dispatchers.Default, не виртуальное время runTest) и проверяет,
    // что ни одна запись не потерялась.
    @Test
    fun `concurrent saveAffinity calls for different pairs don't lose updates to the cache`() = runBlocking(Dispatchers.Default) {
        val pairCount = 64
        val repo = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
        database.notificationEventDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            database.contentAffinityDao(), database.senderAffinityDao(),
        )

        (0 until pairCount).map { i ->
            async {
                repo.saveAffinity(
                    AppAffinityEntity(
                        packageName = "com.example.app",
                        channelId = "channel-$i",
                        opens = i.toDouble(),
                        dismissals = 0.0,
                        score = 1.0,
                        updatedAt = 1_000,
                    ),
                )
            }
        }.awaitAll()

        (0 until pairCount).forEach { i ->
            val affinity = repo.getAffinity("com.example.app", "channel-$i")
            assertEquals("channel-$i lost its cached affinity to a concurrent write", i.toDouble(), affinity?.opens ?: -1.0, 0.0001)
        }
    }

    @Test
    fun `observeWeights emits DEFAULT before any weights were saved`() = runTest {
        assertEquals(ClassifierWeightsEntity.DEFAULT.copy(updatedAt = 0L), repository.observeWeights().first().copy(updatedAt = 0L))
    }

    @Test
    fun `observeWeights emits saved weights`() = runTest {
        val custom = ClassifierWeightsEntity.DEFAULT.copy(wBias = -2.5, updatedAt = 5_000)
        repository.saveWeights(custom)

        assertEquals(custom, repository.observeWeights().first())
    }

    @Test
    fun `prunePersonalizationOlderThan removes stale affinity and pair weights but keeps recent rows`() = runTest {
        val threshold = 10_000L
        database.appAffinityDao().upsert(
            AppAffinityEntity(
                packageName = "com.old",
                channelId = "ch",
                opens = 1.0,
                dismissals = 0.0,
                score = 1.0,
                updatedAt = threshold - 1,
            ),
        )
        database.appAffinityDao().upsert(
            AppAffinityEntity(
                packageName = "com.recent",
                channelId = "ch",
                opens = 1.0,
                dismissals = 0.0,
                score = 1.0,
                updatedAt = threshold + 1,
            ),
        )
        database.classifierWeightsPairDao().upsert(
            ClassifierWeightsPairEntity(
                packageName = "com.old",
                channelId = "ch",
                wBias = ClassifierWeightsEntity.DEFAULT.wBias,
                wChannelImportance = ClassifierWeightsEntity.DEFAULT.wChannelImportance,
                wCategoryPrior = ClassifierWeightsEntity.DEFAULT.wCategoryPrior,
                wAffinity = ClassifierWeightsEntity.DEFAULT.wAffinity,
                updateCount = 1,
                updatedAt = threshold - 1,
            ),
        )
        database.contentAffinityDao().upsert(
            com.hushbox.app.data.local.ContentAffinityEntity(
                packageName = "com.old",
                channelId = "ch",
                templateId = "tpl-old",
                preview = "старый шаблон",
                opens = 0.0,
                dismissals = 3.0,
                score = 0.0,
                updatedAt = threshold - 1,
            ),
        )

        repository.prunePersonalizationOlderThan(threshold)

        assertEquals(listOf("com.recent"), repository.observeAffinities().first().map { it.packageName })
        assertTrue(repository.observePairWeights().first().isEmpty())
        assertTrue(repository.observeContentAffinities().first().isEmpty())
    }

    @Test
    fun `clearPairWeights removes all pair weights from the database and cache`() = runTest {
        database.classifierWeightsPairDao().upsert(
            ClassifierWeightsPairEntity(
                packageName = "com.example.app",
                channelId = "messages",
                wBias = ClassifierWeightsEntity.DEFAULT.wBias,
                wChannelImportance = ClassifierWeightsEntity.DEFAULT.wChannelImportance,
                wCategoryPrior = ClassifierWeightsEntity.DEFAULT.wCategoryPrior,
                wAffinity = ClassifierWeightsEntity.DEFAULT.wAffinity,
                updateCount = 1,
                updatedAt = 1_000,
            ),
        )
        assertEquals(1, repository.getPairWeights("com.example.app", "messages")?.updateCount)

        repository.clearPairWeights()

        assertNull(repository.getPairWeights("com.example.app", "messages"))
        assertTrue(repository.observePairWeights().first().isEmpty())
    }

    @Test
    fun `getContentAffinity is null until a template row is written`() = runTest {
        assertNull(repository.getContentAffinity("ru.ozon.app.android", "push", "tpl-nps"))
    }

    @Test
    fun `incrementContentAffinityDismiss round-trips through the repository cache`() = runTest {
        repository.incrementContentAffinityDismiss(
            "ru.ozon.app.android",
            "push",
            "tpl-nps",
            "вам понравился заказ?",
            timestamp = 1_000,
        )

        assertEquals(1.0, repository.getContentAffinity("ru.ozon.app.android", "push", "tpl-nps")?.dismissals ?: -1.0, 0.0001)
        assertEquals(1, repository.observeContentAffinities().first().size)
    }

    @Test
    fun `countByTemplate and templateUniqueness see repeating fingerprints in the same channel`() = runTest {
        val nps = "tpl-nps"
        val paid = "tpl-paid"
        val id1 = database.notificationDao().upsert(sampleNotification("key-1"))
        val id2 = database.notificationDao().upsert(sampleNotification("key-2"))
        val id3 = database.notificationDao().upsert(sampleNotification("key-3"))
        repository.saveFeatures(sampleFeatures(id1, "push").copy(templateId = nps))
        repository.saveFeatures(sampleFeatures(id2, "push").copy(templateId = nps))
        repository.saveFeatures(sampleFeatures(id3, "push").copy(templateId = paid))

        assertEquals(2, repository.countByTemplate("com.example.app", "push", nps))
        assertEquals(1, repository.countByTemplate("com.example.app", "push", paid))
        val uniqueness = repository.templateUniqueness("com.example.app", "push")
        assertEquals(3, uniqueness.total)
        assertEquals(2, uniqueness.distinctTemplates)
        assertTrue(
            ContentTemplatePolicy.shouldTrackTemplate(
                alreadyPromoted = false,
                notificationsWithThisTemplate = 2,
                totalInChannel = uniqueness.total,
                distinctTemplates = uniqueness.distinctTemplates,
            ),
        )
    }

    private class CountingClassifierWeightsDao(private val delegate: ClassifierWeightsDao) : ClassifierWeightsDao by delegate {
        val getCallCount = AtomicInteger(0)
        override suspend fun get(): ClassifierWeightsEntity? {
            getCallCount.incrementAndGet()
            return delegate.get()
        }
    }

    private class CountingClassifierWeightsPairDao(private val delegate: ClassifierWeightsPairDao) : ClassifierWeightsPairDao by delegate {
        val getCallCount = AtomicInteger(0)
        override suspend fun get(packageName: String, channelId: String): ClassifierWeightsPairEntity? {
            getCallCount.incrementAndGet()
            return delegate.get(packageName, channelId)
        }
    }

    private class CountingAppAffinityDao(private val delegate: AppAffinityDao) : AppAffinityDao by delegate {
        val findCallCount = AtomicInteger(0)
        override suspend fun find(packageName: String, channelId: String): AppAffinityEntity? {
            findCallCount.incrementAndGet()
            return delegate.find(packageName, channelId)
        }
    }

    private fun sampleNotification(key: String = "key-1") = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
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
