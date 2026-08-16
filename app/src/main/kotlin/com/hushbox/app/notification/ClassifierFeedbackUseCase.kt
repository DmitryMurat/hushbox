package com.hushbox.app.notification

import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairDao
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.NotificationFeatureEntity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Все сценарии обратной связи классификатора: implicit-сигналы (open/dismiss в шторке, прочтение
 * внутри приложения) и explicit-коррекция приоритета пользователем — вместе с низкоуровневым
 * [apply], объединяющим affinity-инкремент/декремент и шаг SGD ([OnlineLogisticRegression]) сразу
 * на двух моделях — общей singleton-модели ([ClassifierWeightsDao]) и персонализированной под
 * конкретную пару пакет+канал ([ClassifierWeightsPairDao]). Раньше сценарии верхнего уровня
 * ([markReadWithFeedback], [correctPriority], [revertCorrection]) жили в
 * [com.hushbox.app.data.repository.NotificationRepositoryImpl] — обучение классификатора на
 * пользовательской реакции смешивало доступ к данным уведомлений с ML-логикой персонализации.
 *
 * `affinityLabel` определяет, какое действие фиксируется в affinity (1 — "открыто", 0 —
 * "скрыто/дизмисс"), `sgdLabel` — целевую метку для шага SGD. Для реальных open/dismiss и для
 * ручной коррекции они совпадают; для отмены коррекции ([revert] = true) — противоположны, так
 * как отмена компенсирует именно то действие, что применила коррекция, обратным шагом SGD.
 *
 * `magnitude` — величина инкремента affinity (по умолчанию `1.0`, полноценное событие); меньшие
 * значения — для слабых implicit-сигналов (например, прочтение уже отфильтрованного уведомления
 * внутри приложения, см. [markReadWithFeedback]). `updateWeights = false` пропускает шаг SGD на
 * обеих моделях — так слабый и неоднозначный сигнал двигает только affinity именно этой пары
 * приложение+канал, не влияя на классификацию через модели.
 *
 * `weightMultiplier` (по умолчанию `1.0`) — отдельно от `magnitude` усиливает сам шаг SGD
 * ([OnlineLogisticRegression.update]), не трогая инкремент affinity: явная ручная коррекция
 * категории — более уверенный сигнал, чем implicit open/dismiss, и должна двигать веса заметнее,
 * но частота open/dismiss в `app_affinity` должна отражать реальное поведение, а не то, каким
 * способом получен конкретный сигнал.
 *
 * Общая модель учится на `weightMultiplier * GLOBAL_UPDATE_FRACTION` — заметно медленнее пары,
 * т.к. она агрегирует сигнал со всех приложений и не должна резко дёргаться от одной коррекции
 * одного приложения. Парная модель при первом обращении сидируется копией текущей общей модели
 * ([ClassifierWeightsPairEntity.seedFrom]) — новая связка пакет+канал не стартует "с нуля",
 * а наследует уже накопленное общее знание; `updateCount` растёт с каждым обучением пары и
 * используется как мера доверия к ней при блендинге в [NotificationClassifier].
 */
@Singleton
class ClassifierFeedbackUseCase @Inject constructor(
    private val notificationDao: NotificationDao,
    private val notificationEventDao: NotificationEventDao,
    private val notificationFeatureDao: NotificationFeatureDao,
    private val appAffinityDao: AppAffinityDao,
    private val classifierWeightsDao: ClassifierWeightsDao,
    private val classifierWeightsPairDao: ClassifierWeightsPairDao,
) {
    /**
     * После инкремента affinity и (если [updateWeights]) шага SGD всегда пересчитывает и сохраняет
     * [com.hushbox.app.data.local.NotificationEntity.scoreAfter] для [notificationId] — вес модели
     * непосредственно после этой реакции пользователя, по уже обновлённым affinity/весам. Так на
     * экране отладки видна последовательная цепочка вес-до → вес-после между уведомлениями одной
     * связки пакет+канал, а не один общий "текущий" вес для всех сразу.
     */
    suspend fun apply(
        notificationId: Long,
        packageName: String,
        features: NotificationFeatureEntity?,
        affinityLabel: Int,
        sgdLabel: Int,
        timestamp: Long,
        revert: Boolean = false,
        magnitude: Double = 1.0,
        updateWeights: Boolean = true,
        weightMultiplier: Double = 1.0,
    ) {
        val channelId = features?.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        when {
            !revert && affinityLabel == 1 -> appAffinityDao.incrementOpen(packageName, channelId, timestamp, magnitude)
            !revert -> appAffinityDao.incrementDismiss(packageName, channelId, timestamp, magnitude)
            affinityLabel == 1 -> appAffinityDao.decrementOpen(packageName, channelId, timestamp, magnitude)
            else -> appAffinityDao.decrementDismiss(packageName, channelId, timestamp, magnitude)
        }

        if (features == null) return
        val affinity = appAffinityDao.find(packageName, channelId)
        val opens = affinity?.opens ?: 0.0
        val dismissals = affinity?.dismissals ?: 0.0

        val globalWeights = classifierWeightsDao.get() ?: ClassifierWeightsEntity.DEFAULT
        val pairWeights = classifierWeightsPairDao.get(packageName, channelId)
            ?: ClassifierWeightsPairEntity.seedFrom(globalWeights, packageName, channelId)

        val finalGlobalWeights: ClassifierWeightsEntity
        val finalPairWeights: ClassifierWeightsPairEntity
        if (updateWeights) {
            val vector = NotificationFeatureVector.from(features, opens, dismissals)
            val updatedGlobal = OnlineLogisticRegression.update(
                vector,
                globalWeights,
                sgdLabel,
                timestamp,
                learningRateMultiplier = weightMultiplier * GLOBAL_UPDATE_FRACTION,
            )
            classifierWeightsDao.upsert(updatedGlobal)

            val updatedPairModel = OnlineLogisticRegression.update(
                vector,
                pairWeights.toWeights(),
                sgdLabel,
                timestamp,
                learningRateMultiplier = weightMultiplier,
            )
            val updatedCount = if (revert) (pairWeights.updateCount - 1).coerceAtLeast(0) else pairWeights.updateCount + 1
            val updatedPairEntity = pairWeights.withUpdatedWeights(updatedPairModel, updatedCount)
            classifierWeightsPairDao.upsert(updatedPairEntity)

            finalGlobalWeights = updatedGlobal
            finalPairWeights = updatedPairEntity
        } else {
            finalGlobalWeights = globalWeights
            finalPairWeights = pairWeights
        }

        val scoreAfter = NotificationClassifier.score(features, finalGlobalWeights, opens, dismissals, finalPairWeights)
        notificationDao.updateScoreAfter(notificationId, scoreAfter)
    }

    /** Feedback-половина [com.hushbox.app.data.repository.NotificationRepository.recordEventForKey] —
     *  событие уже записано вызывающей стороной, здесь только обучение на open/dismiss. Другие
     *  типы событий (POSTED, REMOVED и т.д.) не несут сигнала о намерении пользователя. */
    suspend fun applyForEvent(notificationId: Long, packageName: String, features: NotificationFeatureEntity?, eventType: NotificationEventType, timestamp: Long) {
        val label = when (eventType) {
            NotificationEventType.OPENED -> 1
            NotificationEventType.DISMISSED -> 0
            else -> return
        }
        apply(notificationId, packageName, features, affinityLabel = label, sgdLabel = label, timestamp = timestamp)
    }

    /**
     * Как [com.hushbox.app.data.local.NotificationDao.markRead], но также применяет слабый
     * implicit-сигнал, если [priority] — LOW или IMPORTANT: уведомление прочитано внутри
     * приложения (не через шторку) и оставлено в той же панели — значит, пользователь скорее
     * согласен с текущей классификацией, чем нет. Двигает только [AppAffinityDao] этой пары
     * приложение+канал (через [apply] с `updateWeights = false`) — сигнал слишком неоднозначный
     * (может означать и "согласен с фильтром", и "просто проверяю, не пропустил ли что-то"),
     * чтобы двигать общие веса классификатора наравне с явной коррекцией или реальным
     * кликом/свайпом в шторке. Вызывающий должен сам гарантировать, что это первый переход
     * `isRead: false → true` для уведомления — см. [com.hushbox.app.ui.NotificationFeedViewModel.markRead].
     */
    suspend fun markReadWithFeedback(notificationId: Long, packageName: String, priority: Priority, timestamp: Long) {
        notificationDao.markRead(notificationId)
        val (eventType, affinityLabel) = when (priority) {
            Priority.LOW -> NotificationEventType.READ_HIDDEN to 0
            Priority.IMPORTANT -> NotificationEventType.READ_IMPORTANT to 1
            Priority.CRITICAL, Priority.SYSTEM -> return
        }
        notificationEventDao.insert(
            NotificationEventEntity(notificationId = notificationId, eventType = eventType, timestamp = timestamp),
        )

        val features = notificationFeatureDao.findFor(notificationId) ?: return
        apply(
            notificationId,
            packageName,
            features,
            affinityLabel = affinityLabel,
            sgdLabel = affinityLabel,
            timestamp = timestamp,
            magnitude = READ_WHILE_FILTERED_MAGNITUDE,
            updateWeights = false,
        )
    }

    /**
     * Ручная коррекция классификации конкретного оповещения (перенос между "важное"/"обычное").
     * В отличие от правила по пакету(+каналу) целиком (см. AppWhitelistRuleRepository), действует
     * только на это оповещение, но также делает один шаг SGD на его признаках — так похожие будущие
     * оповещения классифицируются иначе. Заодно обновляет affinity связки приложение+канал
     * ([AppAffinityDao.incrementOpen]/[incrementDismiss]) — тем же путём, что и реальные open/dismiss
     * (см. [applyForEvent]), так что ручной перенос учится наравне с ними.
     */
    suspend fun correctPriority(notificationId: Long, packageName: String, priority: Priority, timestamp: Long) {
        notificationDao.updateCorrectedPriority(notificationId, priority)
        val eventType = if (priority == Priority.IMPORTANT) NotificationEventType.MARKED_IMPORTANT else NotificationEventType.MARKED_NORMAL
        notificationEventDao.insert(
            NotificationEventEntity(notificationId = notificationId, eventType = eventType, timestamp = timestamp),
        )

        // Та же affinity, что и для реальных open/dismiss (см. applyForEvent), но SGD-шаг
        // втрое сильнее — явная коррекция однозначнее implicit-сигнала, см. CORRECTION_WEIGHT_MULTIPLIER.
        val label = if (priority == Priority.IMPORTANT) 1 else 0
        val features = notificationFeatureDao.findFor(notificationId) ?: return
        apply(
            notificationId,
            packageName,
            features,
            affinityLabel = label,
            sgdLabel = label,
            timestamp = timestamp,
            weightMultiplier = CORRECTION_WEIGHT_MULTIPLIER,
        )
    }

    /**
     * Отменяет ручную коррекцию, сделанную [correctPriority]: снимает флаг [com.hushbox.app.data.local.NotificationEntity.correctedPriority]
     * (оповещение возвращается в панель, куда его определил бы классификатор без коррекции) и делает обратный
     * шаг SGD — с той же величиной, но противоположным знаком ошибки, — на текущих весах, чтобы компенсировать
     * влияние коррекции на будущую классификацию. Так как SGD не обратим точно, это приближённая компенсация,
     * а не восстановление весов "как будто коррекции не было". Аналогично откатывает и affinity связки
     * приложение+канал через [AppAffinityDao.decrementOpen]/[decrementDismiss].
     */
    suspend fun revertCorrection(notificationId: Long, packageName: String, correctedPriority: Priority, timestamp: Long) {
        notificationDao.clearCorrectedPriority(notificationId)
        notificationEventDao.insert(
            NotificationEventEntity(notificationId = notificationId, eventType = NotificationEventType.CORRECTION_REVERTED, timestamp = timestamp),
        )

        // Обратный шаг SGD с противоположным label на текущих весах — см. комментарий к correctPriority.
        val originalLabel = if (correctedPriority == Priority.IMPORTANT) 1 else 0
        val sgdLabel = 1 - originalLabel
        val features = notificationFeatureDao.findFor(notificationId) ?: return
        // Компенсируем increment, сделанный в correctPriority, — той же связкой, но в обратную сторону,
        // с тем же усиленным weightMultiplier, чтобы обратный шаг оставался симметричным по силе прямому.
        apply(
            notificationId,
            packageName,
            features,
            affinityLabel = originalLabel,
            sgdLabel = sgdLabel,
            timestamp = timestamp,
            revert = true,
            weightMultiplier = CORRECTION_WEIGHT_MULTIPLIER,
        )
    }

    private companion object {
        /** Доля [weightMultiplier], которой обучается общая модель — сама пара учится с полным множителем. */
        const val GLOBAL_UPDATE_FRACTION = 0.3

        /** Втрое слабее полноценного события ([apply] по умолчанию `1.0`) — см. [markReadWithFeedback]. */
        const val READ_WHILE_FILTERED_MAGNITUDE = 0.3

        /** Втрое сильнее полноценного шага SGD ([apply] по умолчанию `1.0`) — явная ручная коррекция
         *  категории пользователем однозначнее implicit open/dismiss, см. [correctPriority] и [revertCorrection]. */
        const val CORRECTION_WEIGHT_MULTIPLIER = 3.0
    }
}
