package com.hushbox.app.notification

import androidx.room.withTransaction
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.ContentAffinityEntity
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.local.SenderAffinityEntity
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.NotificationEventRepository
import com.hushbox.app.data.repository.NotificationRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Все сценарии обратной связи классификатора: implicit-сигналы (open/dismiss в шторке, прочтение
 * внутри приложения) и explicit-коррекция приоритета пользователем — вместе с низкоуровневым
 * [apply], объединяющим affinity-инкремент и шаг SGD ([OnlineLogisticRegression]) сразу
 * на двух моделях — общей singleton-модели и персонализированной под конкретную пару пакет+канал
 * (обе читаются/пишутся через [com.hushbox.app.data.repository.ClassifierDataRepository] — это
 * единственный класс, который пишет `app_affinity`/`classifier_weights`/`classifier_weights_pair`/
 * `content_affinity`, что и делает in-memory кэш этих таблиц в репозитории безопасным).
 *
 * Если для уведомления уже активен шаблонный слой (`content_affinity` / промоут по
 * [ContentTemplatePolicy]), реакция идёт **только** в `content_affinity`: `app_affinity` и
 * SGD pair/global не трогаются — иначе NPS и оплаты из одного канала дважды двигали бы общий
 * скор связки. До промоута шаблона (первое появление текста) поведение прежнее: канал + модели.
 * Раньше сценарии верхнего уровня ([markReadWithFeedback], [correctPriority], [revertCorrection])
 * жили в [com.hushbox.app.data.repository.NotificationRepositoryImpl] — обучение классификатора на
 * пользовательской реакции смешивало доступ к данным уведомлений с ML-логикой персонализации.
 *
 * `NotificationRepositoryImpl` этот класс больше не инжектирует — обучение на системном событии
 * (open/dismiss из шторки) теперь оркестрирует [NotificationEventRecorder] уровнем выше, комбинируя
 * этот класс и [com.hushbox.app.data.repository.NotificationRepository] как равноправные зависимости
 * (раньше `NotificationRepositoryImpl` сам вызывал [applyForEvent] изнутри `recordEventForKey`, что
 * не позволяло этому классу инжектировать [com.hushbox.app.data.repository.NotificationRepository] в
 * ответ — вышел бы цикл зависимостей Dagger). Поэтому [apply] и остальные методы ниже безопасно
 * читают/пишут `notifications` через [com.hushbox.app.data.repository.NotificationRepository], а не
 * напрямую через DAO.
 *
 * `affinityLabel` и `sgdLabel` определяют, какое действие фиксируется в affinity/на каком шаге SGD
 * обучается модель (1 — "открыто", 0 — "скрыто/дизмисс"); для всех сценариев ниже они совпадают.
 * Откат коррекции ([revertCorrection]) не использует `apply` вовсе — он восстанавливает точный
 * снимок состояния до коррекции ([ClassifierAdjustmentSnapshot]), а не компенсирующий шаг SGD в
 * обратную сторону (тот необратим точно).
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

/** Снимок состояния классификатора для пары пакет+канал непосредственно ДО [ClassifierFeedbackUseCase.correctPriority] —
 *  позволяет [ClassifierFeedbackUseCase.revertCorrection] восстановить ровно то же состояние, а не
 *  подбирать компенсирующий шаг SGD в обратную сторону. `null` в `priorGlobalWeights`/`priorPairWeights`/
 *  `priorAffinity` означает, что соответствующей строки не было вовсе — тогда откат её удаляет,
 *  а не оставляет "нулевую" или только что засеянную. */
data class ClassifierAdjustmentSnapshot(
    val packageName: String,
    val channelId: String,
    val priorGlobalWeights: ClassifierWeightsEntity?,
    val priorPairWeights: ClassifierWeightsPairEntity?,
    val priorAffinity: AppAffinityEntity?,
    val priorContentAffinity: ContentAffinityEntity? = null,
    val templateId: String? = null,
    val priorSenderAffinity: SenderAffinityEntity? = null,
    val senderId: String? = null,
)

/**
 * Только эти типы событий несут сигнал о намерении пользователя и обучают классификатор — единая
 * точка правды для [ClassifierFeedbackUseCase.applyForEvent] и для вызывающего его
 * [NotificationEventRecorder], чтобы тот не грузил `features` из БД впустую на
 * POSTED/REMOVED/timeout/REASON_LISTENER_CANCEL.
 */
internal fun isClassifierTrainingEvent(eventType: NotificationEventType): Boolean =
    eventType == NotificationEventType.OPENED || eventType == NotificationEventType.DISMISSED

@Singleton
class ClassifierFeedbackUseCase @Inject constructor(
    private val notificationRepository: NotificationRepository,
    private val notificationEventRepository: NotificationEventRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    private val contentTemplatePromoter: ContentTemplatePromoter,
    private val criticalPackageRepository: CriticalPackageRepository,
    private val processingStateStore: ProcessingStateStore,
    private val database: AppDatabase,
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
        magnitude: Double = 1.0,
        updateWeights: Boolean = true,
        weightMultiplier: Double = 1.0,
    ) {
        try {
            database.withTransaction {
                applyInTransaction(
                    notificationId,
                    packageName,
                    features,
                    affinityLabel,
                    sgdLabel,
                    timestamp,
                    magnitude,
                    updateWeights,
                    weightMultiplier,
                )
            }
        } catch (t: Throwable) {
            // Write-through кэша уже мог принять промежуточные значения внутри откатившейся
            // транзакции — следующее чтение должно пойти в БД, а не в грязный кэш.
            classifierDataRepository.invalidateCaches()
            throw t
        }
    }

    private suspend fun applyInTransaction(
        notificationId: Long,
        packageName: String,
        features: NotificationFeatureEntity?,
        affinityLabel: Int,
        sgdLabel: Int,
        timestamp: Long,
        magnitude: Double,
        updateWeights: Boolean,
        weightMultiplier: Double,
    ) {
        // Заглушка Android не несёт ни отправителя, ни текста — реакции на неё не учат модель.
        if (features?.systemRedactedSensitive == true) return

        val channelId = features?.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        val softSms = isSoftSmsPackage(packageName)
        val senderId = if (softSms) {
            SmsSenderKey.fromTitle(notificationRepository.findById(notificationId)?.title)
        } else {
            null
        }
        // Сначала шаблон: если слой активен, канал/sender и модели не учим — иначе один и тот же
        // open/dismiss дважды двигает и content_affinity, и affinity/SGD.
        val templateLayerActive = features != null && applyContentAffinityIfTracked(
            notificationId,
            packageName,
            features,
            affinityLabel,
            timestamp,
            magnitude,
            smsSenderId = senderId,
        )

        if (!templateLayerActive) {
            if (softSms) {
                // Soft SMS: только sender_affinity; app_affinity и SGD не трогаем.
                if (senderId != null) {
                    if (affinityLabel == 1) {
                        classifierDataRepository.incrementSenderAffinityOpen(
                            packageName, channelId, senderId, timestamp, magnitude,
                        )
                    } else {
                        classifierDataRepository.incrementSenderAffinityDismiss(
                            packageName, channelId, senderId, timestamp, magnitude,
                        )
                    }
                }
            } else if (affinityLabel == 1) {
                classifierDataRepository.incrementAffinityOpen(packageName, channelId, timestamp, magnitude)
            } else {
                classifierDataRepository.incrementAffinityDismiss(packageName, channelId, timestamp, magnitude)
            }
        }

        if (features == null) return

        val opens: Double
        val dismissals: Double
        if (softSms) {
            val senderAffinity = senderId?.let {
                classifierDataRepository.getSenderAffinity(packageName, channelId, it)
            }
            opens = senderAffinity?.opens ?: 0.0
            dismissals = senderAffinity?.dismissals ?: 0.0
        } else {
            val affinity = classifierDataRepository.getAffinity(packageName, channelId)
            opens = affinity?.opens ?: 0.0
            dismissals = affinity?.dismissals ?: 0.0
        }
        val contentAffinity = features.templateId?.let {
            classifierDataRepository.getContentAffinity(packageName, channelId, it)
        }

        val globalWeights = classifierDataRepository.getWeights()
        val pairWeights = classifierDataRepository.getPairWeights(packageName, channelId)
            ?: ClassifierWeightsPairEntity.seedFrom(globalWeights, packageName, channelId)

        val finalGlobalWeights: ClassifierWeightsEntity
        val finalPairWeights: ClassifierWeightsPairEntity?
        // Soft SMS и активный шаблон: SGD pair/global не учим.
        val trainChannelModels = updateWeights && !templateLayerActive && !softSms
        if (trainChannelModels) {
            val vector = NotificationFeatureVector.from(features, opens, dismissals)
            val updatedGlobal = OnlineLogisticRegression.update(
                vector,
                globalWeights,
                sgdLabel,
                timestamp,
                learningRateMultiplier = weightMultiplier * GLOBAL_UPDATE_FRACTION,
            )
            classifierDataRepository.saveWeights(updatedGlobal)

            val updatedPairModel = OnlineLogisticRegression.update(
                vector,
                pairWeights.toWeights(),
                sgdLabel,
                timestamp,
                learningRateMultiplier = weightMultiplier,
            )
            val updatedPairEntity = pairWeights.withUpdatedWeights(updatedPairModel, pairWeights.updateCount + 1)
            classifierDataRepository.savePairWeights(updatedPairEntity)

            finalGlobalWeights = updatedGlobal
            finalPairWeights = updatedPairEntity
        } else {
            finalGlobalWeights = globalWeights
            finalPairWeights = if (softSms) null else pairWeights
        }

        val scoreAfter = NotificationClassifier.score(
            features,
            finalGlobalWeights,
            opens,
            dismissals,
            finalPairWeights,
            templateOpens = contentAffinity?.opens ?: 0.0,
            templateDismissals = contentAffinity?.dismissals ?: 0.0,
        )
        notificationRepository.updateScoreAfter(notificationId, scoreAfter)
    }

    /**
     * Учит шаблон только если [ContentTemplatePolicy] считает его повтором, а канал не
     * высокоэнтропийный. Уникальные тексты (чат, разовая рассылка) не получают строки.
     * @return true, если шаблонный слой активен (уже был или только что промоутнут) — вызывающий
     *  не должен тогда трогать `app_affinity`/SGD пары.
     */
    private suspend fun applyContentAffinityIfTracked(
        notificationId: Long,
        packageName: String,
        features: NotificationFeatureEntity,
        affinityLabel: Int,
        timestamp: Long,
        magnitude: Double,
        smsSenderId: String? = null,
    ): Boolean {
        val templateId = features.templateId ?: return false
        val channelId = features.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        val preview = features.templatePreview.orEmpty()
        if (!contentTemplatePromoter.seedFromHistoryIfNeeded(
                packageName,
                channelId,
                templateId,
                preview,
                timestamp,
                excludeNotificationId = notificationId,
                smsSenderId = smsSenderId,
            )
        ) {
            return false
        }
        if (affinityLabel == 1) {
            classifierDataRepository.incrementContentAffinityOpen(
                packageName, channelId, templateId, preview, timestamp, magnitude,
            )
        } else {
            classifierDataRepository.incrementContentAffinityDismiss(
                packageName, channelId, templateId, preview, timestamp, magnitude,
            )
        }
        return true
    }

    /** Feedback-половина [com.hushbox.app.data.repository.NotificationRepository.recordEventForKey] —
     *  событие уже записано вызывающей стороной, здесь только обучение на open/dismiss. Другие
     *  типы событий (POSTED, REMOVED и т.д.) не несут сигнала о намерении пользователя. */
    suspend fun applyForEvent(notificationId: Long, packageName: String, features: NotificationFeatureEntity?, eventType: NotificationEventType, timestamp: Long) {
        if (!isClassifierTrainingEvent(eventType)) return
        val label = if (eventType == NotificationEventType.OPENED) 1 else 0
        apply(notificationId, packageName, features, affinityLabel = label, sgdLabel = label, timestamp = timestamp)
    }

    /**
     * Как [com.hushbox.app.data.local.NotificationDao.markRead], но также применяет слабый
     * implicit-сигнал, если [priority] — LOW или IMPORTANT: уведомление прочитано внутри
     * приложения (не через шторку) и оставлено в той же панели — значит, пользователь скорее
     * согласен с текущей классификацией, чем нет. Двигает только affinity (см.
     * [com.hushbox.app.data.repository.ClassifierDataRepository]) этой пары приложение+канал
     * (через [apply] с `updateWeights = false`) — сигнал слишком неоднозначный
     * (может означать и "согласен с фильтром", и "просто проверяю, не пропустил ли что-то"),
     * чтобы двигать общие веса классификатора наравне с явной коррекцией или реальным
     * кликом/свайпом в шторке. Вызывающий должен сам гарантировать, что это первый переход
     * `isRead: false → true` для уведомления — см. [com.hushbox.app.ui.NotificationFeedViewModel.markRead].
     */
    suspend fun markReadWithFeedback(notificationId: Long, packageName: String, priority: Priority, timestamp: Long) {
        notificationRepository.markRead(notificationId)
        val (eventType, affinityLabel) = when (priority) {
            Priority.LOW -> NotificationEventType.READ_HIDDEN to 0
            Priority.IMPORTANT -> NotificationEventType.READ_IMPORTANT to 1
            Priority.CRITICAL, Priority.SYSTEM -> return
        }
        notificationEventRepository.recordEvent(
            NotificationEventEntity(notificationId = notificationId, eventType = eventType, timestamp = timestamp),
        )

        val features = classifierDataRepository.getFeatures(notificationId) ?: return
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
     * оповещения классифицируются иначе. Заодно обновляет affinity связки приложение+канал (через
     * [apply]) — тем же путём, что и реальные open/dismiss (см. [applyForEvent]), так что ручной
     * перенос учится наравне с ними.
     *
     * Перед изменением снимает состояние весов и affinity этой пары ([ClassifierAdjustmentSnapshot]) —
     * без него [revertCorrection] не смог бы восстановить их точно, а не компенсирующим шагом SGD в
     * обратную сторону. `null` в возврате — коррекция не тронула классификатор вовсе (не было
     * сохранённых признаков уведомления), откатывать нечего. Если для текста уже активен шаблон,
     * коррекция учит только `content_affinity` (см. [applyInTransaction]), а не связку пакет+канал.
     */
    suspend fun correctPriority(notificationId: Long, packageName: String, priority: Priority, timestamp: Long): ClassifierAdjustmentSnapshot? {
        // Та же affinity, что и для реальных open/dismiss (см. applyForEvent), но SGD-шаг
        // втрое сильнее — явная коррекция однозначнее implicit-сигнала, см. CORRECTION_WEIGHT_MULTIPLIER.
        val label = if (priority == Priority.IMPORTANT) 1 else 0
        // Признаков может не быть (системное уведомление) — тогда приоритет и событие всё равно
        // пишутся, а SGD/affinity пропускаются и снимок откатывать нечему (возврат null).
        val features = classifierDataRepository.getFeatures(notificationId)
        val channelId = features?.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        // Снимок — до любой записи, чтобы priorWeights/priorAffinity были состоянием ДО SGD-шага.
        val snapshot = features?.let {
            val templateId = it.templateId
            val softSms = isSoftSmsPackage(packageName)
            val senderId = if (softSms) {
                SmsSenderKey.fromTitle(notificationRepository.findById(notificationId)?.title)
            } else {
                null
            }
            ClassifierAdjustmentSnapshot(
                packageName = packageName,
                channelId = channelId,
                // getRawWeights(), а не getWeights() — снимок должен различать "строки не было" от
                // "были дефолтные значения", см. её комментарий.
                priorGlobalWeights = classifierDataRepository.getRawWeights(),
                priorPairWeights = classifierDataRepository.getPairWeights(packageName, channelId),
                priorAffinity = classifierDataRepository.getAffinity(packageName, channelId),
                priorContentAffinity = templateId?.let { id ->
                    classifierDataRepository.getContentAffinity(packageName, channelId, id)
                },
                templateId = templateId,
                priorSenderAffinity = senderId?.let { id ->
                    classifierDataRepository.getSenderAffinity(packageName, channelId, id)
                },
                senderId = senderId,
            )
        }
        val eventType = if (priority == Priority.IMPORTANT) NotificationEventType.MARKED_IMPORTANT else NotificationEventType.MARKED_NORMAL
        // Приоритет, событие и SGD-шаг — одной транзакцией: крэш посередине не должен оставить
        // строку с новым correctedPriority, но со старыми весами (или наоборот). Тот же приём и
        // тот же откат кэша при сбое, что в [apply].
        try {
            database.withTransaction {
                notificationRepository.updateCorrectedPriority(notificationId, priority)
                notificationEventRepository.recordEvent(
                    NotificationEventEntity(notificationId = notificationId, eventType = eventType, timestamp = timestamp),
                )
                if (features != null) {
                    applyInTransaction(
                        notificationId,
                        packageName,
                        features,
                        affinityLabel = label,
                        sgdLabel = label,
                        timestamp = timestamp,
                        magnitude = 1.0,
                        updateWeights = true,
                        weightMultiplier = CORRECTION_WEIGHT_MULTIPLIER,
                    )
                }
            }
        } catch (t: Throwable) {
            classifierDataRepository.invalidateCaches()
            throw t
        }
        return snapshot
    }

    /**
     * Отменяет ручную коррекцию, сделанную [correctPriority]: возвращает [com.hushbox.app.data.local.NotificationEntity.correctedPriority]
     * и `scoreAfter` к значению до коррекции, а веса и affinity связки пакет+канал — точно к
     * [snapshot], снятому непосредственно перед коррекцией. Строка, которой до коррекции не было
     * ([ClassifierAdjustmentSnapshot.priorPairWeights]/`priorAffinity` — `null`), удаляется, а не
     * оставляется "нулевой" или только что засеянной. `snapshot == null` — коррекция не трогала
     * классификатор (см. [correctPriority]), тогда восстанавливается только приоритет.
     */
    suspend fun revertCorrection(
        notificationId: Long,
        priorCorrectedPriority: Priority?,
        priorScoreAfter: Double?,
        snapshot: ClassifierAdjustmentSnapshot?,
        timestamp: Long,
    ) {
        // Приоритет, событие, score, веса и affinity откатываются одной транзакцией — крэш
        // посередине не должен оставить приоритет откаченным, а веса нет (или наоборот). Тот же
        // приём и тот же откат кэша при сбое, что в [apply].
        try {
            database.withTransaction {
                if (priorCorrectedPriority != null) {
                    notificationRepository.updateCorrectedPriority(notificationId, priorCorrectedPriority)
                } else {
                    notificationRepository.clearCorrectedPriority(
                        notificationId,
                        classifiedPriorityWithoutCorrection(notificationId),
                    )
                }
                notificationEventRepository.recordEvent(
                    NotificationEventEntity(notificationId = notificationId, eventType = NotificationEventType.CORRECTION_REVERTED, timestamp = timestamp),
                )
                notificationRepository.updateScoreAfter(notificationId, priorScoreAfter)

                // snapshot == null — коррекция не трогала классификатор (см. [correctPriority]),
                // тогда восстанавливается только приоритет/score/событие выше.
                if (snapshot != null) {
                    if (snapshot.priorGlobalWeights != null) {
                        classifierDataRepository.saveWeights(snapshot.priorGlobalWeights)
                    }
                    if (snapshot.priorPairWeights != null) {
                        classifierDataRepository.savePairWeights(snapshot.priorPairWeights)
                    } else {
                        classifierDataRepository.deletePairWeightsFor(snapshot.packageName, snapshot.channelId)
                    }
                    if (snapshot.priorAffinity != null) {
                        classifierDataRepository.saveAffinity(snapshot.priorAffinity)
                    } else {
                        classifierDataRepository.deleteAffinityFor(snapshot.packageName, snapshot.channelId)
                    }
                    val templateId = snapshot.templateId
                    if (templateId != null) {
                        if (snapshot.priorContentAffinity != null) {
                            classifierDataRepository.saveContentAffinity(snapshot.priorContentAffinity)
                        } else {
                            classifierDataRepository.deleteContentAffinityFor(
                                snapshot.packageName,
                                snapshot.channelId,
                                templateId,
                            )
                        }
                    }
                    val senderId = snapshot.senderId
                    if (senderId != null) {
                        if (snapshot.priorSenderAffinity != null) {
                            classifierDataRepository.saveSenderAffinity(snapshot.priorSenderAffinity)
                        } else {
                            classifierDataRepository.deleteSenderAffinityFor(
                                snapshot.packageName,
                                snapshot.channelId,
                                senderId,
                            )
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            classifierDataRepository.invalidateCaches()
            throw t
        }
    }

    /** Soft SMS: пакет типа SMS и тумблер «Обработка SMS» включён. */
    private suspend fun isSoftSmsPackage(packageName: String): Boolean =
        processingStateStore.smsProcessingEnabled.value &&
            criticalPackageRepository.lookup(packageName) == CriticalAppType.SMS

    /** Итоговый приоритет без текущей ручной коррекции — для [clearCorrectedPriority] при откате
     *  к состоянию «коррекции не было». Правила с textPattern не подмешиваем: они live, а колонка
     *  хранит снимок на постановку/коррекцию. */
    private suspend fun classifiedPriorityWithoutCorrection(notificationId: Long): Priority {
        val notification = notificationRepository.findById(notificationId) ?: return Priority.IMPORTANT
        if (notification.isSystem) return Priority.SYSTEM
        val features = classifierDataRepository.getFeatures(notificationId)
            ?: return if ((notification.score ?: 1.0) >= NotificationClassifier.LOW_SCORE_THRESHOLD) {
                Priority.IMPORTANT
            } else {
                Priority.LOW
            }
        val isEmergency = database.criticalPackageDao().containsEmergency(notification.packageName)
        val isClock = database.criticalPackageDao().containsClock(notification.packageName)
        val softSms = isSoftSmsPackage(notification.packageName)
        val isCritical = !isEmergency && !isClock && !softSms &&
            database.criticalPackageDao().contains(notification.packageName)
        return NotificationClassifier.classifyFromScore(
            features,
            notification.score,
            rulePriority = null,
            correctedPriority = null,
            isCriticalPackage = isCritical,
            isEmergencyPackage = isEmergency,
        )
    }

    private companion object {
        /** Доля [weightMultiplier], которой обучается общая модель — сама пара учится с полным множителем. */
        const val GLOBAL_UPDATE_FRACTION = 0.3

        /** Втрое слабее полноценного события ([apply] по умолчанию `1.0`) — см. [markReadWithFeedback]. */
        const val READ_WHILE_FILTERED_MAGNITUDE = 0.3

        /** Втрое сильнее полноценного шага SGD ([apply] по умолчанию `1.0`) — явная ручная коррекция
         *  категории пользователем однозначнее implicit open/dismiss, см. [correctPriority]. */
        const val CORRECTION_WEIGHT_MULTIPLIER = 3.0
    }
}
