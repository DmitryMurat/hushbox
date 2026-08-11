package com.hushbox.app.notification

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * apply() объединяет affinity-инкремент/декремент и шаг SGD, ранее продублированные в
 * NotificationRepositoryImpl (recordEventForKey/correctPriority/revertCorrection) — эти тесты
 * фиксируют контракт напрямую, независимо от репозитория.
 */
@RunWith(RobolectricTestRunner::class)
class ClassifierFeedbackUseCaseTest {

    private lateinit var database: AppDatabase
    private lateinit var useCase: ClassifierFeedbackUseCase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        useCase = ClassifierFeedbackUseCase(database.appAffinityDao(), database.classifierWeightsDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `affinityLabel 1 without revert increments opens`() = runTest {
        useCase.apply("com.example.app", features = null, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(1.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `affinityLabel 0 without revert increments dismissals`() = runTest {
        useCase.apply("com.example.app", features = null, affinityLabel = 0, sgdLabel = 0, timestamp = 1_000)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `revert with affinityLabel 1 decrements opens back down`() = runTest {
        useCase.apply("com.example.app", features = null, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)

        useCase.apply("com.example.app", features = null, affinityLabel = 1, sgdLabel = 0, timestamp = 2_000, revert = true)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `revert with affinityLabel 0 decrements dismissals back down`() = runTest {
        useCase.apply("com.example.app", features = null, affinityLabel = 0, sgdLabel = 0, timestamp = 1_000)

        useCase.apply("com.example.app", features = null, affinityLabel = 0, sgdLabel = 1, timestamp = 2_000, revert = true)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `weights are left untouched when features are null`() = runTest {
        val before = database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT

        useCase.apply("com.example.app", features = null, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)

        assertEquals(before, database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT)
    }

    @Test
    fun `weights move with sgdLabel, not affinityLabel, when they differ`() = runTest {
        val features = NotificationFeatureEntity(
            notificationId = 1,
            appCategory = null,
            channelId = null,
            channelImportance = null,
            hasSensitiveKeyword = false,
            hourOfDay = 10,
        )
        val before = database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT

        // revert из IMPORTANT: affinityLabel=1 (декремент opens), но sgdLabel=0 (шаг SGD в сторону "не важно").
        useCase.apply("com.example.app", features, affinityLabel = 1, sgdLabel = 0, timestamp = 2_000, revert = true)

        val after = database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT
        assertNotEquals(before.wBias, after.wBias, 0.0)
        assertEquals(2_000L, after.updatedAt)
    }

    @Test
    fun `updateWeights false updates affinity but leaves classifier weights untouched`() = runTest {
        val features = NotificationFeatureEntity(
            notificationId = 1,
            appCategory = null,
            channelId = null,
            channelImportance = null,
            hasSensitiveKeyword = false,
            hourOfDay = 10,
        )
        val before = database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT

        useCase.apply("com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000, updateWeights = false)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(1.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(before, database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT)
    }

    @Test
    fun `magnitude is forwarded to the affinity increment`() = runTest {
        useCase.apply("com.example.app", features = null, affinityLabel = 0, sgdLabel = 0, timestamp = 1_000, magnitude = 0.3)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(0.3, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `weightMultiplier scales the SGD step proportionally`() = runTest {
        val features = NotificationFeatureEntity(
            notificationId = 1,
            appCategory = null,
            channelId = null,
            channelImportance = null,
            hasSensitiveKeyword = false,
            hourOfDay = 10,
        )

        useCase.apply("com.example.app.tripled", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000, weightMultiplier = 3.0)
        val tripledWeights = database.classifierWeightsDao().get()!!

        database.classifierWeightsDao().upsert(ClassifierWeightsEntity.DEFAULT)
        useCase.apply("com.example.app.default", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000, weightMultiplier = 1.0)
        val defaultWeights = database.classifierWeightsDao().get()!!

        val defaultDelta = defaultWeights.wBias - ClassifierWeightsEntity.DEFAULT.wBias
        val tripledDelta = tripledWeights.wBias - ClassifierWeightsEntity.DEFAULT.wBias
        assertEquals(defaultDelta * 3.0, tripledDelta, 0.0001)
    }
}
