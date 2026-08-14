package com.hushbox.app.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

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
