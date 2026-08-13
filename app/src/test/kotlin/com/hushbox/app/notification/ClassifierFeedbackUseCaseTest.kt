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
        useCase = ClassifierFeedbackUseCase(database.appAffinityDao(), database.classifierWeightsDao(), database.classifierWeightsPairDao())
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
    fun `first apply for a new pair seeds it from the current global weights, not DEFAULT`() = runTest {
        // Общая модель уже отклонилась от DEFAULT (например, из-за коррекций других приложений) —
        // новая пара должна унаследовать это состояние, а не начинать с нуля.
        val driftedGlobal = ClassifierWeightsEntity.DEFAULT.copy(wBias = -4.0, updatedAt = 500)
        database.classifierWeightsDao().upsert(driftedGlobal)
        val features = NotificationFeatureEntity(
            notificationId = 1,
            appCategory = null,
            channelId = "channel-1",
            channelImportance = null,
            hasSensitiveKeyword = false,
            hourOfDay = 10,
        )

        useCase.apply("com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)

        val pair = database.classifierWeightsPairDao().get("com.example.app", "channel-1")!!
        // wBias после одного SGD-шага сдвигается от wBias сидированной строки (driftedGlobal.wBias),
        // а не от ClassifierWeightsEntity.DEFAULT.wBias — проверяем это косвенно: итоговый wBias
        // заметно ближе к driftedGlobal.wBias + шаг, чем к DEFAULT.wBias + тот же шаг.
        // apply() инкрементирует affinity ДО чтения вектора, поэтому к моменту SGD-шага opens уже 1.0.
        val vector = NotificationFeatureVector.from(features, opens = 1.0, dismissals = 0.0)
        val seededFromDefault = OnlineLogisticRegression.update(
            vector,
            ClassifierWeightsEntity.DEFAULT,
            label = 1,
            timestamp = 1_000,
        )
        val seededFromDrifted = OnlineLogisticRegression.update(
            vector,
            driftedGlobal,
            label = 1,
            timestamp = 1_000,
        )
        assertEquals(seededFromDrifted.wBias, pair.wBias, 0.0001)
        assertNotEquals(seededFromDefault.wBias, pair.wBias, 0.0001)
    }

    @Test
    fun `updateCount increments on apply and does not go below zero on revert`() = runTest {
        val features = NotificationFeatureEntity(
            notificationId = 1,
            appCategory = null,
            channelId = "channel-1",
            channelImportance = null,
            hasSensitiveKeyword = false,
            hourOfDay = 10,
        )

        useCase.apply("com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)
        assertEquals(1, database.classifierWeightsPairDao().get("com.example.app", "channel-1")!!.updateCount)

        useCase.apply("com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 2_000)
        assertEquals(2, database.classifierWeightsPairDao().get("com.example.app", "channel-1")!!.updateCount)

        useCase.apply("com.example.app", features, affinityLabel = 1, sgdLabel = 0, timestamp = 3_000, revert = true)
        assertEquals(1, database.classifierWeightsPairDao().get("com.example.app", "channel-1")!!.updateCount)

        useCase.apply("com.example.app", features, affinityLabel = 1, sgdLabel = 0, timestamp = 4_000, revert = true)
        useCase.apply("com.example.app", features, affinityLabel = 1, sgdLabel = 0, timestamp = 5_000, revert = true)
        assertEquals(0, database.classifierWeightsPairDao().get("com.example.app", "channel-1")!!.updateCount)
    }

    @Test
    fun `apply moves both the global and the pair weights, pair with the full multiplier and global with a fraction`() = runTest {
        val features = NotificationFeatureEntity(
            notificationId = 1,
            appCategory = null,
            channelId = "channel-1",
            channelImportance = null,
            hasSensitiveKeyword = false,
            hourOfDay = 10,
        )
        val globalBefore = database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT

        useCase.apply("com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)

        val globalAfter = database.classifierWeightsDao().get()!!
        val pairAfter = database.classifierWeightsPairDao().get("com.example.app", "channel-1")!!
        val globalDelta = globalAfter.wBias - globalBefore.wBias
        val pairDelta = pairAfter.wBias - globalBefore.wBias

        // Пара обучается с полным шагом, общая модель — заметно медленнее (GLOBAL_UPDATE_FRACTION < 1).
        assertNotEquals(0.0, pairDelta, 0.0001)
        assertNotEquals(0.0, globalDelta, 0.0001)
        org.junit.Assert.assertTrue(kotlin.math.abs(globalDelta) < kotlin.math.abs(pairDelta))
    }

    @Test
    fun `updateWeights false does not touch the pair weights either`() = runTest {
        val features = NotificationFeatureEntity(
            notificationId = 1,
            appCategory = null,
            channelId = "channel-1",
            channelImportance = null,
            hasSensitiveKeyword = false,
            hourOfDay = 10,
        )

        useCase.apply("com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000, updateWeights = false)

        assertEquals(null, database.classifierWeightsPairDao().get("com.example.app", "channel-1"))
    }

    @Test
    fun `revert on a pair that was never trained seeds it from global and clamps updateCount at zero`() = runTest {
        // В обычном пайплайне revert всегда следует за предшествующей коррекцией той же пары
        // (см. NotificationRepositoryImpl.revertCorrection), но метод сам по себе не должен падать
        // или уходить в отрицательный updateCount, если его вызвать в изоляции на "чистой" паре.
        val features = NotificationFeatureEntity(
            notificationId = 1,
            appCategory = null,
            channelId = "channel-1",
            channelImportance = null,
            hasSensitiveKeyword = false,
            hourOfDay = 10,
        )

        useCase.apply("com.example.app", features, affinityLabel = 1, sgdLabel = 0, timestamp = 1_000, revert = true)

        val pair = database.classifierWeightsPairDao().get("com.example.app", "channel-1")
        assertEquals(0, pair?.updateCount)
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
