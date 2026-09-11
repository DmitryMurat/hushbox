package com.hushbox.app.notification

import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.resetHushboxRetentionStorage
import com.hushbox.app.data.local.retentionStore
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.local.contentTemplatePromoter
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * apply() объединяет affinity-инкремент/декремент и шаг SGD; markReadWithFeedback/correctPriority/
 * revertCorrection/applyForEvent — сценарии верхнего уровня, перенесённые из
 * NotificationRepositoryImpl (раньше обучение классификатора на пользовательской реакции было
 * смешано там с доступом к данным уведомлений).
 */
@RunWith(RobolectricTestRunner::class)
class ClassifierFeedbackUseCaseTest {

    private lateinit var database: AppDatabase
    private lateinit var classifierDataRepository: ClassifierDataRepositoryImpl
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
        classifierDataRepository = ClassifierDataRepositoryImpl(database.notificationFeatureDao(), database.notificationEventDao(), database.appAffinityDao(), database.classifierWeightsDao(), database.classifierWeightsPairDao(), database.contentAffinityDao(), database.senderAffinityDao())
        val repository = NotificationRepositoryImpl(database.notificationDao(), database.notificationEventDao(), database.notificationFeatureDao(), classifierDataRepository)
        useCase = ClassifierFeedbackUseCase(repository, NotificationEventRepositoryImpl(database.notificationEventDao()), classifierDataRepository, database.contentTemplatePromoter(), CriticalPackageRepositoryImpl(database.criticalPackageDao()), ApplicationProvider.getApplicationContext<android.content.Context>().processingStateStore(), database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `affinityLabel 1 without revert increments opens`() = runTest {
        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app", features = null, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(1.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `affinityLabel 0 without revert increments dismissals`() = runTest {
        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app", features = null, affinityLabel = 0, sgdLabel = 0, timestamp = 1_000)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `weights are left untouched when features are null`() = runTest {
        val before = database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT

        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app", features = null, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)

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

        // affinityLabel=1 (инкремент opens), но sgdLabel=0 (шаг SGD в сторону "не важно").
        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app", features, affinityLabel = 1, sgdLabel = 0, timestamp = 2_000)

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

        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000, updateWeights = false)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(1.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(before, database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT)
    }

    @Test
    fun `magnitude is forwarded to the affinity increment`() = runTest {
        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app", features = null, affinityLabel = 0, sgdLabel = 0, timestamp = 1_000, magnitude = 0.3)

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

        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)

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
    fun `updateCount increments on every apply`() = runTest {
        val features = NotificationFeatureEntity(
            notificationId = 1,
            appCategory = null,
            channelId = "channel-1",
            channelImportance = null,
            hasSensitiveKeyword = false,
            hourOfDay = 10,
        )

        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)
        assertEquals(1, database.classifierWeightsPairDao().get("com.example.app", "channel-1")!!.updateCount)

        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 2_000)
        assertEquals(2, database.classifierWeightsPairDao().get("com.example.app", "channel-1")!!.updateCount)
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

        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)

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

        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000, updateWeights = false)

        assertEquals(null, database.classifierWeightsPairDao().get("com.example.app", "channel-1"))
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

        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app.tripled", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000, weightMultiplier = 3.0)
        val tripledWeights = database.classifierWeightsDao().get()!!

        // Через classifierDataRepository, а не напрямую через DAO — иначе use case (который читает
        // веса через тот же репозиторий с in-memory кэшем) не увидел бы этот сброс и продолжил бы
        // применять шаг SGD поверх уже сдвинутых tripledWeights, а не поверх DEFAULT.
        classifierDataRepository.saveWeights(ClassifierWeightsEntity.DEFAULT)
        useCase.apply(TEST_NOTIFICATION_ID, "com.example.app.default", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000, weightMultiplier = 1.0)
        val defaultWeights = database.classifierWeightsDao().get()!!

        val defaultDelta = defaultWeights.wBias - ClassifierWeightsEntity.DEFAULT.wBias
        val tripledDelta = tripledWeights.wBias - ClassifierWeightsEntity.DEFAULT.wBias
        assertEquals(defaultDelta * 3.0, tripledDelta, 0.0001)
    }

    @Test
    fun `applyForEvent OPENED increments app_affinity opens`() = runTest {
        useCase.applyForEvent(TEST_NOTIFICATION_ID, "com.example.app", features = null, NotificationEventType.OPENED, timestamp = 1_000)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(1.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `applyForEvent DISMISSED increments app_affinity dismissals`() = runTest {
        useCase.applyForEvent(TEST_NOTIFICATION_ID, "com.example.app", features = null, NotificationEventType.DISMISSED, timestamp = 1_000)

        val affinity = database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID)
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `applyForEvent is a no-op for event types other than OPENED or DISMISSED`() = runTest {
        useCase.applyForEvent(TEST_NOTIFICATION_ID, "com.example.app", features = null, NotificationEventType.POSTED, timestamp = 1_000)

        assertEquals(null, database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID))
    }

    @Test
    fun `correctPriority moves classifier weights more than applyForEvent OPENED`() = runTest {
        val openedFeatures = sampleFeatures(notificationId = 1, channelId = "messages")
        useCase.applyForEvent(TEST_NOTIFICATION_ID, "com.example.app", openedFeatures, NotificationEventType.OPENED, timestamp = 1_000)
        val afterOpened = database.classifierWeightsDao().get()!!
        val openedDelta = afterOpened.wBias - ClassifierWeightsEntity.DEFAULT.wBias

        // Через classifierDataRepository, а не напрямую через DAO — см. комментарий в
        // "weightMultiplier scales the SGD step proportionally" выше: applyForEvent уже прогрел кэш.
        classifierDataRepository.saveWeights(ClassifierWeightsEntity.DEFAULT)
        val correctedId = database.notificationDao().upsert(sampleNotification(key = "corrected-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = correctedId, channelId = "messages"))
        useCase.correctPriority(correctedId, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        val afterCorrected = database.classifierWeightsDao().get()!!
        val correctedDelta = afterCorrected.wBias - ClassifierWeightsEntity.DEFAULT.wBias

        assertTrue(Math.abs(correctedDelta) > Math.abs(openedDelta))
    }

    @Test
    fun `correctPriority to IMPORTANT increments app_affinity opens for the notification's channel`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))

        useCase.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        val affinity = database.appAffinityDao().find("com.example.app", "messages")
        assertEquals(1.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `correctPriority to a non-important priority increments app_affinity dismissals for the notification's channel`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))

        useCase.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        val affinity = database.appAffinityDao().find("com.example.app", "messages")
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `correctPriority leaves app_affinity untouched when no features were saved`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        assertEquals(null, database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID))
    }

    @Test
    fun `correctPriority logs a MARKED_IMPORTANT or MARKED_NORMAL event`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        val events = database.notificationEventDao().observeFor(id).first()
        assertTrue(events.any { it.eventType == NotificationEventType.MARKED_IMPORTANT && it.timestamp == 1_000L })
    }

    @Test
    fun `correctPriority sets correctedPriority on the notification`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        val notification = database.notificationDao().observeAll().first().single()
        assertEquals(Priority.LOW, notification.correctedPriority)
        assertEquals(Priority.LOW, notification.classifiedPriority)
    }

    @Test
    fun `revertCorrection clears correctedPriority`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        useCase.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)

        val notification = database.notificationDao().observeAll().first().single()
        assertEquals(null, notification.correctedPriority)
    }

    @Test
    fun `revertCorrection restores a previous correctedPriority instead of always clearing it`() = runTest {
        // Пользователь скорректировал в LOW, затем в IMPORTANT, и отменяет вторую коррекцию —
        // должно вернуться LOW (предыдущее состояние), а не null.
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        useCase.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)
        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 2_000)

        useCase.revertCorrection(id, priorCorrectedPriority = Priority.LOW, priorScoreAfter = null, snapshot = snapshot, timestamp = 3_000)

        val notification = database.notificationDao().observeAll().first().single()
        assertEquals(Priority.LOW, notification.correctedPriority)
        assertEquals(Priority.LOW, notification.classifiedPriority)
    }

    @Test
    fun `revertCorrection restores classifiedPriority from score when clearing a correction`() = runTest {
        val id = database.notificationDao().upsert(
            sampleNotification(key = "key-1").copy(score = 0.2, classifiedPriority = Priority.LOW),
        )

        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        useCase.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)

        val notification = database.notificationDao().observeAll().first().single()
        assertEquals(null, notification.correctedPriority)
        assertEquals(Priority.LOW, notification.classifiedPriority)
    }

    @Test
    fun `revertCorrection restores classifiedPriority CRITICAL for a keyword override after undoing a LOW correction`() = runTest {
        val id = database.notificationDao().upsert(
            sampleNotification(key = "key-1").copy(score = 0.1, classifiedPriority = Priority.CRITICAL),
        )
        classifierDataRepository.saveFeatures(sampleFeatures(id, channelId = "otp").copy(hasSensitiveKeyword = true))

        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)
        useCase.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)

        val notification = database.notificationDao().observeAll().first().single()
        assertEquals(null, notification.correctedPriority)
        assertEquals(Priority.CRITICAL, notification.classifiedPriority)
    }

    @Test
    fun `revertCorrection logs a CORRECTION_REVERTED event`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        useCase.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)

        val events = database.notificationEventDao().observeFor(id).first()
        assertTrue(events.any { it.eventType == NotificationEventType.CORRECTION_REVERTED && it.timestamp == 2_000L })
    }

    @Test
    fun `revertCorrection restores classifier weights to their exact pre-correction snapshot, not a compensating step`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))
        val seededGlobal = ClassifierWeightsEntity.DEFAULT.copy(wBias = -2.0, updatedAt = 500)
        database.classifierWeightsDao().upsert(seededGlobal)

        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)
        val afterCorrection = database.classifierWeightsDao().get()!!
        assertNotEquals(seededGlobal.wBias, afterCorrection.wBias, 0.0)

        useCase.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)

        // Пара до коррекции не существовала — откат должен её удалить, а не оставить обученную/засеянную строку.
        assertEquals(seededGlobal, database.classifierWeightsDao().get())
        assertEquals(null, database.classifierWeightsPairDao().get("com.example.app", "messages"))
    }

    @Test
    fun `revertCorrection leaves weights untouched when no features were saved`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)
        val before = database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT

        useCase.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)

        assertEquals(before, database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT)
    }

    @Test
    fun `revertCorrection after correcting to IMPORTANT removes the app_affinity row correctPriority created`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))
        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        assertEquals(1.0, database.appAffinityDao().find("com.example.app", "messages")?.opens ?: -1.0, 0.0001)

        useCase.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)

        assertEquals(null, database.appAffinityDao().find("com.example.app", "messages"))
    }

    @Test
    fun `revertCorrection after correcting to a non-important priority removes the app_affinity row correctPriority created`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))
        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)
        assertEquals(1.0, database.appAffinityDao().find("com.example.app", "messages")?.dismissals ?: -1.0, 0.0001)

        useCase.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)

        assertEquals(null, database.appAffinityDao().find("com.example.app", "messages"))
    }

    @Test
    fun `revertCorrection restores a pre-existing app_affinity row to its exact prior values, not a decremented one`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))
        database.appAffinityDao().upsert(
            AppAffinityEntity(
                packageName = "com.example.app",
                channelId = "messages",
                opens = 4.0,
                dismissals = 1.0,
                score = 0.8,
                updatedAt = 500,
            ),
        )

        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        useCase.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)

        val affinity = database.appAffinityDao().find("com.example.app", "messages")
        assertEquals(4.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `revertCorrection restores a pre-existing pair weights row to its exact prior values, not the just-trained one`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))
        val seededPair = ClassifierWeightsPairEntity(
            packageName = "com.example.app",
            channelId = "messages",
            wBias = -3.0,
            wChannelImportance = 1.5,
            wCategoryPrior = 0.5,
            wAffinity = 0.2,
            updateCount = 7,
            updatedAt = 500,
        )
        database.classifierWeightsPairDao().upsert(seededPair)

        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        val afterCorrection = database.classifierWeightsPairDao().get("com.example.app", "messages")!!
        assertNotEquals(seededPair.wBias, afterCorrection.wBias, 0.0)
        // Убеждаемся, что updateCount после отката вернётся именно к 7, а не просто "не уйдёт в минус" —
        // старая логика откатывала updateCount отдельным decrement, не привязанным к реальному снимку.
        assertEquals(8, afterCorrection.updateCount)

        useCase.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)

        assertEquals(seededPair, database.classifierWeightsPairDao().get("com.example.app", "messages"))
    }

    @Test
    fun `the first dismiss of a unique template does not create content_affinity`() = runTest {
        val features = sampleFeatures(notificationId = 1, channelId = "push", templateId = "tpl-nps")
        val id = database.notificationDao().upsert(sampleNotification("key-1"))
        database.notificationFeatureDao().upsert(features.copy(notificationId = id))

        useCase.apply(id, "com.example.app", features.copy(notificationId = id), affinityLabel = 0, sgdLabel = 0, timestamp = 1_000)

        assertEquals(null, database.contentAffinityDao().find("com.example.app", "push", "tpl-nps"))
    }

    @Test
    fun `the second dismiss of the same template promotes it into content_affinity`() = runTest {
        val templateId = "tpl-nps"
        val id1 = database.notificationDao().upsert(sampleNotification("key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(id1, "push", templateId))

        useCase.apply(id1, "com.example.app", sampleFeatures(id1, "push", templateId), affinityLabel = 0, sgdLabel = 0, timestamp = 1_000)
        assertEquals(null, database.contentAffinityDao().find("com.example.app", "push", templateId))
        assertEquals(1.0, database.appAffinityDao().find("com.example.app", "push")?.dismissals ?: -1.0, 0.0001)

        val id2 = database.notificationDao().upsert(sampleNotification("key-2"))
        val features2 = sampleFeatures(id2, "push", templateId)
        database.notificationFeatureDao().upsert(features2)
        useCase.apply(id2, "com.example.app", features2, affinityLabel = 0, sgdLabel = 0, timestamp = 2_000)

        val stored = database.contentAffinityDao().find("com.example.app", "push", templateId)
        assertEquals(1.0, stored?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.0, stored?.opens ?: -1.0, 0.0001)
        // Промоутнутый шаблон больше не двигает канал — остаётся только dismiss до промоута.
        assertEquals(1.0, database.appAffinityDao().find("com.example.app", "push")?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `feedback on an already promoted template skips app_affinity and pair SGD`() = runTest {
        val templateId = "tpl-nps"
        val id1 = database.notificationDao().upsert(sampleNotification("key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(id1, "push", templateId))
        useCase.apply(id1, "com.example.app", sampleFeatures(id1, "push", templateId), affinityLabel = 0, sgdLabel = 0, timestamp = 1_000)

        val id2 = database.notificationDao().upsert(sampleNotification("key-2"))
        database.notificationFeatureDao().upsert(sampleFeatures(id2, "push", templateId))
        useCase.apply(id2, "com.example.app", sampleFeatures(id2, "push", templateId), affinityLabel = 0, sgdLabel = 0, timestamp = 2_000)

        val channelBefore = database.appAffinityDao().find("com.example.app", "push")!!
        val pairBefore = database.classifierWeightsPairDao().get("com.example.app", "push")!!
        val globalBefore = database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT
        assertEquals(1.0, channelBefore.dismissals, 0.0001)
        assertEquals(1, pairBefore.updateCount)

        val id3 = database.notificationDao().upsert(sampleNotification("key-3"))
        database.notificationFeatureDao().upsert(sampleFeatures(id3, "push", templateId))
        useCase.apply(id3, "com.example.app", sampleFeatures(id3, "push", templateId), affinityLabel = 0, sgdLabel = 0, timestamp = 3_000)

        assertEquals(2.0, database.contentAffinityDao().find("com.example.app", "push", templateId)?.dismissals ?: -1.0, 0.0001)
        assertEquals(channelBefore, database.appAffinityDao().find("com.example.app", "push"))
        assertEquals(pairBefore, database.classifierWeightsPairDao().get("com.example.app", "push"))
        assertEquals(globalBefore, database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT)
    }

    @Test
    fun `correctPriority to IMPORTANT on a repeated template increments content_affinity opens and scoreAfter blends it`() = runTest {
        val templateId = "tpl-paid"
        val id1 = database.notificationDao().upsert(sampleNotification("key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(id1, "push", templateId))

        useCase.correctPriority(id1, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        assertEquals(null, database.contentAffinityDao().find("com.example.app", "push", templateId))

        val id2 = database.notificationDao().upsert(sampleNotification("key-2"))
        val features2 = sampleFeatures(id2, "push", templateId)
        database.notificationFeatureDao().upsert(features2)
        useCase.correctPriority(id2, "com.example.app", Priority.IMPORTANT, timestamp = 2_000)

        val storedTemplate = database.contentAffinityDao().find("com.example.app", "push", templateId)
        // id1 уже был помечен IMPORTANT раньше — backfill учитывает его MARKED_IMPORTANT + текущий id2.
        assertEquals(2.0, storedTemplate?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, storedTemplate?.dismissals ?: -1.0, 0.0001)
        // Канал получил только первую коррекцию (до промоута); id2 ушёл только в шаблон.
        val affinity = database.appAffinityDao().find("com.example.app", "push")!!
        assertEquals(1.0, affinity.opens, 0.0001)
        assertEquals(0.0, affinity.dismissals, 0.0001)
        val pairWeights = database.classifierWeightsPairDao().get("com.example.app", "push")
        assertEquals(1, pairWeights?.updateCount)
        val globalWeights = database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT
        val scoreAfter = database.notificationDao().observeAll().first().first { it.id == id2 }.scoreAfter!!
        val expected = NotificationClassifier.score(
            features2,
            globalWeights,
            affinity.opens,
            affinity.dismissals,
            pairWeights,
            templateOpens = storedTemplate!!.opens,
            templateDismissals = storedTemplate.dismissals,
        )
        val withoutTemplate = NotificationClassifier.score(
            features2,
            globalWeights,
            affinity.opens,
            affinity.dismissals,
            pairWeights,
        )
        assertEquals(expected, scoreAfter, 1e-9)
        assertNotEquals(withoutTemplate, scoreAfter, 1e-6)
    }

    @Test
    fun `unique chat-like templates in one channel never get content_affinity rows`() = runTest {
        repeat(20) { i ->
            val id = database.notificationDao().upsert(sampleNotification("key-$i"))
            val features = sampleFeatures(id, "messages", templateId = "tpl-unique-$i")
            database.notificationFeatureDao().upsert(features)
            useCase.apply(id, "com.example.app", features, affinityLabel = 0, sgdLabel = 0, timestamp = 1_000L + i)
        }

        assertTrue(database.contentAffinityDao().observeAll().first().isEmpty())
    }

    @Test
    fun `revertCorrection removes a content_affinity row that the correction itself promoted`() = runTest {
        val templateId = "tpl-nps"
        val id1 = database.notificationDao().upsert(sampleNotification("key-1"))
        val id2 = database.notificationDao().upsert(sampleNotification("key-2"))
        database.notificationFeatureDao().upsert(sampleFeatures(id1, "push", templateId))
        database.notificationFeatureDao().upsert(sampleFeatures(id2, "push", templateId))

        val snapshot = useCase.correctPriority(id2, "com.example.app", Priority.LOW, timestamp = 1_000)
        assertEquals(1.0, database.contentAffinityDao().find("com.example.app", "push", templateId)?.dismissals ?: -1.0, 0.0001)

        useCase.revertCorrection(id2, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)

        assertEquals(null, database.contentAffinityDao().find("com.example.app", "push", templateId))
    }

    @Test
    fun `revertCorrection overwrites an intervening event on the same pair with the pre-correction snapshot`() = runTest {
        // Известный компромисс подхода "снимок-до / восстановление": если между correctPriority и
        // revertCorrection происходит другое событие по той же паре пакет+канал, откат восстанавливает
        // ровно снимок ДО коррекции — и вместе с ней стирает и это промежуточное событие тоже. Это
        // осознанный компромисс, а не баг — фиксируем его тестом, чтобы не считать регрессией в будущем.
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))
        val otherId = database.notificationDao().upsert(sampleNotification(key = "key-2"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = otherId, channelId = "messages"))

        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        // Промежуточное событие по той же связке пакет+канал — открытие другого уведомления.
        useCase.applyForEvent(otherId, "com.example.app", sampleFeatures(otherId, "messages"), NotificationEventType.OPENED, timestamp = 1_500)
        val beforeRevert = database.appAffinityDao().find("com.example.app", "messages")
        assertEquals(2.0, beforeRevert?.opens ?: -1.0, 0.0001) // коррекция (1.0) + промежуточный open (1.0)

        useCase.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)

        // Промежуточный open стёрт вместе с откатом коррекции.
        assertEquals(null, database.appAffinityDao().find("com.example.app", "messages"))
    }

    @Test
    fun `correctPriority and revertCorrection keep app_affinity scoped to the notification's own channel`() = runTest {
        val messageId = database.notificationDao().upsert(sampleNotification(key = "msg-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = messageId, channelId = "messages"))
        val promoId = database.notificationDao().upsert(sampleNotification(key = "promo-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = promoId, channelId = "promo"))

        useCase.correctPriority(messageId, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        useCase.correctPriority(promoId, "com.example.app", Priority.LOW, timestamp = 2_000)

        val messagesAffinity = database.appAffinityDao().find("com.example.app", "messages")
        val promoAffinity = database.appAffinityDao().find("com.example.app", "promo")
        assertEquals(1.0, messagesAffinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, messagesAffinity?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.0, promoAffinity?.opens ?: -1.0, 0.0001)
        assertEquals(1.0, promoAffinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `markReadWithFeedback for LOW on a promoted template updates content_affinity only`() = runTest {
        val templateId = "tpl-nps"
        val id1 = database.notificationDao().upsert(sampleNotification("key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(id1, "push", templateId))
        useCase.apply(id1, "com.example.app", sampleFeatures(id1, "push", templateId), affinityLabel = 0, sgdLabel = 0, timestamp = 1_000)

        val id2 = database.notificationDao().upsert(sampleNotification("key-2"))
        database.notificationFeatureDao().upsert(sampleFeatures(id2, "push", templateId))
        useCase.apply(id2, "com.example.app", sampleFeatures(id2, "push", templateId), affinityLabel = 0, sgdLabel = 0, timestamp = 2_000)

        val channelBefore = database.appAffinityDao().find("com.example.app", "push")!!
        val contentBefore = database.contentAffinityDao().find("com.example.app", "push", templateId)!!
        assertEquals(1.0, channelBefore.dismissals, 0.0001)
        assertEquals(1.0, contentBefore.dismissals, 0.0001)

        val id3 = database.notificationDao().upsert(sampleNotification("key-3"))
        database.notificationFeatureDao().upsert(sampleFeatures(id3, "push", templateId))
        useCase.markReadWithFeedback(id3, "com.example.app", Priority.LOW, timestamp = 3_000)

        assertEquals(channelBefore, database.appAffinityDao().find("com.example.app", "push"))
        assertEquals(1.3, database.contentAffinityDao().find("com.example.app", "push", templateId)?.dismissals ?: -1.0, 0.0001)
        assertTrue(database.notificationDao().observeAll().first().first { it.id == id3 }.isRead)
    }

    @Test
    fun `markReadWithFeedback for LOW increments dismissals by the weak magnitude and leaves weights untouched`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))
        val before = database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT

        useCase.markReadWithFeedback(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        val affinity = database.appAffinityDao().find("com.example.app", "messages")
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.3, affinity?.dismissals ?: -1.0, 0.0001)
        assertEquals(before, database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT)
    }

    @Test
    fun `markReadWithFeedback for IMPORTANT increments opens by the weak magnitude and leaves weights untouched`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))
        val before = database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT

        useCase.markReadWithFeedback(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        val affinity = database.appAffinityDao().find("com.example.app", "messages")
        assertEquals(0.3, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
        assertEquals(before, database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT)
    }

    @Test
    fun `markReadWithFeedback marks the notification read regardless of priority`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.markReadWithFeedback(id, "com.example.app", Priority.CRITICAL, timestamp = 1_000)

        val notification = database.notificationDao().observeAll().first().single()
        assertTrue(notification.isRead)
    }

    @Test
    fun `markReadWithFeedback for CRITICAL or SYSTEM does not touch app_affinity`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))

        useCase.markReadWithFeedback(id, "com.example.app", Priority.CRITICAL, timestamp = 1_000)

        assertEquals(null, database.appAffinityDao().find("com.example.app", "messages"))
    }

    @Test
    fun `markReadWithFeedback for LOW logs a READ_HIDDEN event`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.markReadWithFeedback(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        val events = database.notificationEventDao().observeFor(id).first()
        assertTrue(events.any { it.eventType == NotificationEventType.READ_HIDDEN && it.timestamp == 1_000L })
    }

    @Test
    fun `markReadWithFeedback for IMPORTANT logs a READ_IMPORTANT event`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.markReadWithFeedback(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        val events = database.notificationEventDao().observeFor(id).first()
        assertTrue(events.any { it.eventType == NotificationEventType.READ_IMPORTANT && it.timestamp == 1_000L })
    }

    @Test
    fun `markReadWithFeedback leaves app_affinity untouched when no features were saved`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.markReadWithFeedback(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        assertEquals(null, database.appAffinityDao().find("com.example.app", AppAffinityEntity.UNKNOWN_CHANNEL_ID))
    }

    @Test
    fun `apply persists scoreAfter for the given notification id`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        val features = sampleFeatures(notificationId = id, channelId = "messages")

        useCase.apply(id, "com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)

        val notification = database.notificationDao().observeAll().first().single()
        assertNotEquals(null, notification.scoreAfter)
    }

    @Test
    fun `apply does not touch scoreAfter when features are null`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))

        useCase.apply(id, "com.example.app", features = null, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)

        val notification = database.notificationDao().observeAll().first().single()
        assertEquals(null, notification.scoreAfter)
    }

    @Test
    fun `apply with updateWeights false still recomputes scoreAfter from the updated affinity`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        val features = sampleFeatures(notificationId = id, channelId = "messages")

        useCase.apply(id, "com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000, updateWeights = false)

        val notification = database.notificationDao().observeAll().first().single()
        assertNotEquals(null, notification.scoreAfter)
    }

    @Test
    fun `two notifications on the same package and channel get their own scoreAfter reflecting the order of reactions`() = runTest {
        val firstId = database.notificationDao().upsert(sampleNotification(key = "first"))
        val secondId = database.notificationDao().upsert(sampleNotification(key = "second"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = firstId, channelId = "messages"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = secondId, channelId = "messages"))

        useCase.applyForEvent(firstId, "com.example.app", sampleFeatures(firstId, "messages"), NotificationEventType.OPENED, timestamp = 1_000)
        val firstScoreAfter = database.notificationDao().observeAll().first().first { it.id == firstId }.scoreAfter

        useCase.applyForEvent(secondId, "com.example.app", sampleFeatures(secondId, "messages"), NotificationEventType.DISMISSED, timestamp = 2_000)
        val secondScoreAfter = database.notificationDao().observeAll().first().first { it.id == secondId }.scoreAfter

        assertNotEquals(null, firstScoreAfter)
        assertNotEquals(null, secondScoreAfter)
        // Разные реакции (open vs dismiss) на общую affinity пары должны дать разный вес "после" —
        // именно это и должна показывать последовательная цепочка на экране отладки.
        assertNotEquals(firstScoreAfter, secondScoreAfter)
    }

    @Test
    fun `correctPriority persists scoreAfter for the corrected notification`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))

        useCase.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        val notification = database.notificationDao().observeAll().first().single()
        assertNotEquals(null, notification.scoreAfter)
    }

    @Test
    fun `revertCorrection restores scoreAfter to its value before the correction`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))
        useCase.applyForEvent(id, "com.example.app", sampleFeatures(id, "messages"), NotificationEventType.OPENED, timestamp = 500)
        val beforeCorrection = database.notificationDao().observeAll().first().single().scoreAfter

        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
        val afterCorrection = database.notificationDao().observeAll().first().single().scoreAfter
        assertNotEquals(beforeCorrection, afterCorrection)

        useCase.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = beforeCorrection, snapshot = snapshot, timestamp = 2_000)

        val afterRevert = database.notificationDao().observeAll().first().single().scoreAfter
        assertEquals(beforeCorrection, afterRevert)
    }

    @Test
    fun `markReadWithFeedback also persists scoreAfter despite not moving classifier weights`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))

        useCase.markReadWithFeedback(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)

        val notification = database.notificationDao().observeAll().first().single()
        assertNotEquals(null, notification.scoreAfter)
    }

    @Test
    fun `apply rolls back affinity when a later weight write fails`() = runTest {
        val throwing = object : ClassifierDataRepository by classifierDataRepository {
            override suspend fun saveWeights(entity: ClassifierWeightsEntity) {
                throw IllegalStateException("boom")
            }
        }
        val repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            throwing,
        )
        val failing = ClassifierFeedbackUseCase(
            repository,
            NotificationEventRepositoryImpl(database.notificationEventDao()),
            throwing,
            database.contentTemplatePromoter(),
            CriticalPackageRepositoryImpl(database.criticalPackageDao()),
            ApplicationProvider.getApplicationContext<Context>().processingStateStore(),
            database,
        )
        val features = sampleFeatures(notificationId = TEST_NOTIFICATION_ID, channelId = "messages")

        try {
            failing.apply(TEST_NOTIFICATION_ID, "com.example.app", features, affinityLabel = 1, sgdLabel = 1, timestamp = 1_000)
            fail("expected saveWeights to abort apply")
        } catch (e: IllegalStateException) {
            assertEquals("boom", e.message)
        }

        assertEquals(null, database.appAffinityDao().find("com.example.app", "messages"))
        assertEquals(ClassifierWeightsEntity.DEFAULT, database.classifierWeightsDao().get() ?: ClassifierWeightsEntity.DEFAULT)
        assertEquals(null, throwing.getAffinity("com.example.app", "messages"))
    }

    @Test
    fun `correctPriority rolls back the corrected priority and event when the SGD step fails`() = runTest {
        val throwing = object : ClassifierDataRepository by classifierDataRepository {
            override suspend fun saveWeights(entity: ClassifierWeightsEntity) {
                throw IllegalStateException("boom")
            }
        }
        val repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            throwing,
        )
        val failing = ClassifierFeedbackUseCase(
            repository,
            NotificationEventRepositoryImpl(database.notificationEventDao()),
            throwing,
            database.contentTemplatePromoter(),
            CriticalPackageRepositoryImpl(database.criticalPackageDao()),
            ApplicationProvider.getApplicationContext<Context>().processingStateStore(),
            database,
        )
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))

        try {
            failing.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 1_000)
            fail("expected saveWeights to abort correctPriority")
        } catch (e: IllegalStateException) {
            assertEquals("boom", e.message)
        }

        val notification = database.notificationDao().observeAll().first().single()
        assertEquals(null, notification.correctedPriority)
        assertTrue(database.notificationEventDao().observeFor(id).first().none { it.eventType == NotificationEventType.MARKED_IMPORTANT })
        assertEquals(null, database.appAffinityDao().find("com.example.app", "messages"))
    }

    @Test
    fun `revertCorrection rolls back the restored priority and event when a snapshot write fails`() = runTest {
        val id = database.notificationDao().upsert(sampleNotification(key = "key-1"))
        database.notificationFeatureDao().upsert(sampleFeatures(notificationId = id, channelId = "messages"))
        val snapshot = useCase.correctPriority(id, "com.example.app", Priority.LOW, timestamp = 1_000)

        // Пара пакет+канал до коррекции не обучалась -> revert пойдёт по ветке deletePairWeightsFor.
        val throwing = object : ClassifierDataRepository by classifierDataRepository {
            override suspend fun deletePairWeightsFor(packageName: String, channelId: String) {
                throw IllegalStateException("boom")
            }
        }
        val failing = ClassifierFeedbackUseCase(
            NotificationRepositoryImpl(
                database.notificationDao(),
                database.notificationEventDao(),
                database.notificationFeatureDao(),
                throwing,
            ),
            NotificationEventRepositoryImpl(database.notificationEventDao()),
            throwing,
            database.contentTemplatePromoter(),
            CriticalPackageRepositoryImpl(database.criticalPackageDao()),
            ApplicationProvider.getApplicationContext<Context>().processingStateStore(),
            database,
        )

        try {
            failing.revertCorrection(id, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 2_000)
            fail("expected deletePairWeightsFor to abort revertCorrection")
        } catch (e: IllegalStateException) {
            assertEquals("boom", e.message)
        }

        val notification = database.notificationDao().observeAll().first().single()
        assertEquals(Priority.LOW, notification.correctedPriority)
        assertTrue(database.notificationEventDao().observeFor(id).first().none { it.eventType == NotificationEventType.CORRECTION_REVERTED })
    }

    @Test
    fun `correctPriority to IMPORTANT on third auto-hidden NPS seeds dismissals from earlier siblings`() = runTest {
        val templateId = "tpl-nps"
        val id1 = database.notificationDao().upsert(
            hiddenNotification(key = "key-1", postedAt = 0),
        )
        val id2 = database.notificationDao().upsert(
            hiddenNotification(key = "key-2", postedAt = 20_000),
        )
        val id3 = database.notificationDao().upsert(
            hiddenNotification(key = "key-3", postedAt = 40_000),
        )
        database.notificationFeatureDao().upsert(sampleFeatures(id1, "push", templateId))
        database.notificationFeatureDao().upsert(sampleFeatures(id2, "push", templateId))
        database.notificationFeatureDao().upsert(sampleFeatures(id3, "push", templateId))

        useCase.correctPriority(id3, "com.example.app", Priority.IMPORTANT, timestamp = 50_000)

        val stored = database.contentAffinityDao().find("com.example.app", "push", templateId)
        assertEquals(2.0, stored?.dismissals ?: -1.0, 0.0001)
        assertEquals(1.0, stored?.opens ?: -1.0, 0.0001)
    }

    @Test
    fun `correctPriority to IMPORTANT does not promote a unique template with only one card in the window`() = runTest {
        val templateId = "tpl-unique"
        val id = database.notificationDao().upsert(hiddenNotification(key = "key-1", postedAt = 1_000))
        database.notificationFeatureDao().upsert(sampleFeatures(id, "push", templateId))

        useCase.correctPriority(id, "com.example.app", Priority.IMPORTANT, timestamp = 2_000)

        assertEquals(null, database.contentAffinityDao().find("com.example.app", "push", templateId))
    }

    @Test
    fun `revertCorrection removes content_affinity promoted via IMPORTANT backfill`() = runTest {
        val templateId = "tpl-nps"
        val id1 = database.notificationDao().upsert(hiddenNotification("key-1", postedAt = 0))
        val id2 = database.notificationDao().upsert(hiddenNotification("key-2", postedAt = 20_000))
        val id3 = database.notificationDao().upsert(hiddenNotification("key-3", postedAt = 40_000))
        database.notificationFeatureDao().upsert(sampleFeatures(id1, "push", templateId))
        database.notificationFeatureDao().upsert(sampleFeatures(id2, "push", templateId))
        database.notificationFeatureDao().upsert(sampleFeatures(id3, "push", templateId))

        val snapshot = useCase.correctPriority(id3, "com.example.app", Priority.IMPORTANT, timestamp = 50_000)
        assertEquals(2.0, database.contentAffinityDao().find("com.example.app", "push", templateId)?.dismissals ?: -1.0, 0.0001)

        useCase.revertCorrection(id3, priorCorrectedPriority = null, priorScoreAfter = null, snapshot = snapshot, timestamp = 60_000)

        assertEquals(null, database.contentAffinityDao().find("com.example.app", "push", templateId))
    }

    @Test
    fun `the second dismiss seeds implicit dismissals from earlier auto-hidden siblings`() = runTest {
        val templateId = "tpl-nps"
        val id1 = database.notificationDao().upsert(hiddenNotification("key-1", postedAt = 0))
        val id2 = database.notificationDao().upsert(hiddenNotification("key-2", postedAt = 20_000))
        database.notificationFeatureDao().upsert(sampleFeatures(id1, "push", templateId))
        val features2 = sampleFeatures(id2, "push", templateId)
        database.notificationFeatureDao().upsert(features2)

        useCase.apply(id2, "com.example.app", features2, affinityLabel = 0, sgdLabel = 0, timestamp = 30_000)

        val stored = database.contentAffinityDao().find("com.example.app", "push", templateId)
        assertEquals(2.0, stored?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.0, stored?.opens ?: -1.0, 0.0001)
        // Промоут на этом же событии — канал не трогаем.
        assertEquals(null, database.appAffinityDao().find("com.example.app", "push"))
    }

    @Test
    fun `template promotion ignores notifications older than the retention window`() = runTest {
        val retentionUseCase = useCaseWithRetentionDays(7)
        val templateId = "tpl-nps"
        val anchor = 10 * DAY_MS
        val idOld = database.notificationDao().upsert(
            hiddenNotification("key-old", postedAt = 2 * DAY_MS),
        )
        val idFresh = database.notificationDao().upsert(
            hiddenNotification("key-fresh", postedAt = 9 * DAY_MS),
        )
        database.notificationFeatureDao().upsert(sampleFeatures(idOld, "push", templateId))
        database.notificationFeatureDao().upsert(sampleFeatures(idFresh, "push", templateId))

        retentionUseCase.correctPriority(idFresh, "com.example.app", Priority.IMPORTANT, timestamp = anchor)

        assertEquals(null, database.contentAffinityDao().find("com.example.app", "push", templateId))
    }

    private fun useCaseWithRetentionDays(days: Int): ClassifierFeedbackUseCase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.resetHushboxRetentionStorage()
        val retentionStore = context.retentionStore()
        retentionStore.setRetentionDays(days)
        val repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierDataRepository,
        )
        return ClassifierFeedbackUseCase(
            repository,
            NotificationEventRepositoryImpl(database.notificationEventDao()),
            classifierDataRepository,
            ContentTemplatePromoter(classifierDataRepository, retentionStore),
            CriticalPackageRepositoryImpl(database.criticalPackageDao()),
            ApplicationProvider.getApplicationContext<Context>().processingStateStore(),
            database,
        )
    }

    private fun hiddenNotification(key: String, postedAt: Long) = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
        title = "Вам понравился заказ?",
        text = null,
        postedAt = postedAt,
        classifiedPriority = Priority.LOW,
    )

    private fun sampleNotification(key: String) = NotificationEntity(
        notificationKey = key,
        packageName = "com.example.app",
        title = "Title $key",
        text = "Text",
        postedAt = 1_000,
    )

    private fun sampleFeatures(notificationId: Long, channelId: String?, templateId: String? = null) = NotificationFeatureEntity(
        notificationId = notificationId,
        appCategory = null,
        channelId = channelId,
        channelImportance = null,
        hasSensitiveKeyword = false,
        hourOfDay = 10,
        templateId = templateId,
        templatePreview = templateId,
    )

    private companion object {
        const val TEST_NOTIFICATION_ID = 999L
        const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}
