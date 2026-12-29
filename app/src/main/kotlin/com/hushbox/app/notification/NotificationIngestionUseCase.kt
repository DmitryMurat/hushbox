package com.hushbox.app.notification

import android.content.Context
import androidx.room.withTransaction
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.NotificationEventRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.ui.AppIconCache
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Пайплайн только что показанного уведомления — раньше был одним методом `ingest()`, который решал
 * ("скрывать ли") и одновременно писал историю/признаки/статистику в Room, из-за чего
 * `cancelNotification()` в [HushboxNotificationListenerService] дожидался не только чтения весов/
 * affinity/правил (см. [ClassifierDataRepository]), но и всех записей в БД (upsert строки,
 * событие POSTED, признаки, скор) — а именно записи (INSERT/UPDATE с commit) заметно дороже чтений.
 * Теперь разделён на два шага:
 *  - [decide] — только классификация (пары suspend-чтений через [ClassifierDataRepository]), без
 *    единой записи в БД,
 *  - [persist] — upsert строки, затем POSTED/features/score одной транзакцией.
 * Скрытие шторки (`cancelNotification`) вызывающая сторона делает сразу после [decide], до
 * [persist]; гонку с `onNotificationRemoved` закрывает [PendingListenerCancelStore].
 *
 * Гейтинг (own-notification, критичные приложения, allowlist) остаётся в вызывающей стороне
 * ([PostedNotificationGate]): он решает, нужно ли вообще обрабатывать уведомление, тогда как этот
 * класс уже работает с уведомлением, которое точно нужно классифицировать и сохранить.
 */
@Singleton
class NotificationIngestionUseCase @Inject constructor(
    private val repository: NotificationRepository,
    private val eventRepository: NotificationEventRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    private val quietModeStateStore: QuietModeStateStore,
    private val database: AppDatabase,
    @ApplicationContext private val context: Context,
) {
    /** Мьютекс на пакет — сериализует [persist] для уведомлений одного приложения. Без этого два
     *  почти одновременных `onNotificationPosted` для семантически одного и того же уведомления
     *  (Android иногда перевыпускает его с новым notificationKey за миллисекунды) могут выполнить
     *  свои SELECT в [com.hushbox.app.data.local.NotificationDao.upsert] раньше, чем закоммитится
     *  INSERT другого — оба не найдут существующую строку и создадут два дубля, которые затем
     *  независимо классифицируются по общему изменяемому состоянию (веса/affinity) и расходятся
     *  по разным вкладкам. [decide] в мьютексе не нуждается — он не пишет в БД. */
    private val ingestMutexes = ConcurrentHashMap<String, Mutex>()

    private fun mutexFor(packageName: String): Mutex =
        ingestMutexes.computeIfAbsent(packageName) { Mutex() }

    /**
     * Итог [decide] — всё, что нужно [persist] для записи в БД, плюс [shouldHide] для
     * `cancelNotification()` вызывающей стороны сразу после decide (до persist).
     */
    data class Decision(
        val notificationKey: String,
        val packageName: String,
        val postedAt: Long,
        val title: String?,
        val text: String?,
        val isSystemNotification: Boolean,
        val isWhitelisted: Boolean,
        val isBlacklisted: Boolean,
        val attachmentPath: String?,
        val ruleId: Long?,
        val features: NotificationFeatureEntity?,
        val score: Double?,
        val priority: Priority?,
        val quietModeMuted: Boolean,
        val shouldHide: Boolean,
        /** Зеркало ranking/заглушки — для [NotificationDao.upsert], даже когда [features] == null. */
        val systemRedactedSensitive: Boolean = false,
        /** Чем снимать шторку. [shouldHide] истинно, когда это не [ShadeAction.LEAVE]. */
        val shadeAction: ShadeAction = if (shouldHide) ShadeAction.CANCEL else ShadeAction.LEAVE,
        /** Рейтинговый snooze, который можно вернуть до смены суток. */
        val ratingSnoozed: Boolean = false,
        /**
         * Повторный posted после возврата из рейтингового snooze.
         * [persist] обновляет уже перенесённую в «Важные» строку, а не вставляет вторую.
         */
        val replacesHiddenRow: Boolean = false,
        /** Смахивания канала на момент [decide]. Кэш шторки не пишет шаблонный snooze на весь канал, пока здесь ноль. */
        val channelDismissals: Double = 0.0,
        /** Смахивания отпечатка текста на момент [decide]. Вместе с [channelDismissals] открывают [ShadeAction.SNOOZE]. */
        val templateDismissals: Double = 0.0,
    )

    /**
     * Возвращает [Decision] — только классификация ([NotificationClassifier.decidePostedNotification]),
     * без единой записи в БД. `weights`/`pairWeights`/`affinity` (см. [ClassifierDataRepository])
     * по-прежнему читаются из Room, но на пути к `cancelNotification()` это теперь только чтения —
     * более медленные записи (см. [persist]) идут уже после cancel на вызывающей стороне.
     */
    suspend fun decide(
        notificationKey: String,
        packageName: String,
        channelId: String?,
        postedAt: Long,
        title: String?,
        text: String?,
        isSystemNotification: Boolean,
        channelImportance: Int?,
        rawRulePriority: Priority?,
        isCriticalPackage: Boolean,
        isCallOrAlarmCategory: Boolean = false,
        notificationCategory: String? = null,
        isEmergencyPackage: Boolean = false,
        isBlacklisted: Boolean = false,
        attachmentPath: String? = null,
        ruleId: Long? = null,
        isSmsPackage: Boolean = false,
        smsProcessingEnabled: Boolean = false,
        systemRedactedSensitive: Boolean = false,
    ): Decision {
        // Ranking.hasSensitiveContent: текст слушателю подменён. Если источник уже фильтруется
        // (чёрный список, рейтинг, тихий режим), идём обычным путём и снимаем шторку.
        // Заглушку в ключ отправителя не кладём — по ней sender не отличить.
        val systemRedacted = systemRedactedSensitive
        val isWhitelisted = rawRulePriority == Priority.IMPORTANT
        val effectiveBlacklisted = isBlacklisted

        // Системные не классифицируем моделью — но явное правило чёрного списка (в т.ч. с текстовым
        // условием) должно суметь скрыть часть системных уведомлений, которые реально можно смахнуть.
        // Для по-настоящему несмахиваемых (FLAG_ONGOING_EVENT/FLAG_NO_CLEAR) cancelNotification() и
        // так молча ничего не делает (см. isUnhideable) — отдельно различать эти случаи здесь не нужно.
        if (isSystemNotification) {
            val shouldHide = isBlacklisted || isQuietModeMuted(
                quietModeStateStore = quietModeStateStore,
                isWhitelisted = isWhitelisted,
                isCriticalPackage = isCriticalPackage,
                isEmergencyPackage = isEmergencyPackage,
                isCallOrAlarmCategory = isCallOrAlarmCategory,
            )
            return Decision(
                notificationKey = notificationKey,
                packageName = packageName,
                postedAt = postedAt,
                title = title,
                text = text,
                isSystemNotification = true,
                isWhitelisted = isWhitelisted,
                isBlacklisted = effectiveBlacklisted,
                attachmentPath = attachmentPath,
                ruleId = ruleId,
                features = null,
                score = null,
                priority = null,
                quietModeMuted = false,
                shouldHide = shouldHide,
                systemRedactedSensitive = systemRedacted,
                shadeAction = if (shouldHide) ShadeAction.CANCEL else ShadeAction.LEAVE,
            )
        }

        val appCategory = AppCategoryResolver.resolve(context, packageName)
        // notificationId — заглушка 0L, реальный id строки появляется только в persist() после
        // upsert(); для самой классификации id не участвует ни в одном признаке, только для
        // хранения (см. persist(), который подставляет настоящий id перед saveFeatures()).
        val features = NotificationFeatureExtractor.extract(
            notificationId = 0L,
            appCategory = appCategory,
            channelId = channelId,
            channelImportance = channelImportance,
            title = title,
            text = text,
            postedAt = postedAt,
            isCallOrAlarmCategory = isCallOrAlarmCategory,
            notificationCategory = notificationCategory,
            systemRedactedSensitive = systemRedacted,
        )

        // rawRulePriority передаётся классификатору как есть, без учёта тумблера «Обработка правил»
        // (processRuleNotifications): он управляет только видимостью whitelisted-уведомлений в
        // общих вкладках (см. NotificationEntity.isWhitelisted и NotificationDao.pagingSource), а не
        // их классификацией — совпадение с IMPORTANT-правилом форсирует приоритет независимо от того,
        // показывается ли уведомление в общих вкладках или только на экране «Отладка».
        val resolvedChannelId = channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        val softSms = isSmsPackage && smsProcessingEnabled
        val weights = classifierDataRepository.getWeights()
        // Soft SMS: канал Messages не учим и не читаем для бленда — слой affinity = sender.
        val pairWeights = if (softSms) {
            null
        } else {
            classifierDataRepository.getPairWeights(packageName, resolvedChannelId)
        }
        val affinity = if (softSms) {
            null
        } else {
            classifierDataRepository.getAffinity(packageName, resolvedChannelId)
        }
        val senderKey = if (softSms && !NotificationRedaction.isHidden(title, null)) {
            SmsSenderKey.fromTitle(title)
        } else {
            null
        }
        val senderAffinity = senderKey?.let {
            classifierDataRepository.getSenderAffinity(packageName, resolvedChannelId, it)
        }
        val contentAffinity = features.templateId?.let { templateId ->
            classifierDataRepository.getContentAffinity(packageName, resolvedChannelId, templateId)
        }
        val classified = NotificationClassifier.decidePostedNotification(
            features = features,
            weights = weights,
            affinity = affinity,
            rulePriority = rawRulePriority,
            isCriticalPackage = isCriticalPackage,
            isEmergencyPackage = isEmergencyPackage,
            isBlacklisted = effectiveBlacklisted,
            pairWeights = pairWeights,
            contentAffinity = contentAffinity,
            senderOpens = if (softSms) (senderAffinity?.opens ?: 0.0) else null,
            senderDismissals = if (softSms) (senderAffinity?.dismissals ?: 0.0) else null,
        )
        val quietModeMuted = classified.priority != Priority.CRITICAL &&
            isQuietModeMuted(
                quietModeStateStore = quietModeStateStore,
                isWhitelisted = isWhitelisted,
                isCriticalPackage = isCriticalPackage,
                isEmergencyPackage = isEmergencyPackage,
                isCallOrAlarmCategory = isCallOrAlarmCategory,
            )
        // Soft SMS не пишет app_affinity: смахивания копятся на отправителе.
        // Обычный текст: шторка смотрит и канал, и шаблон. Свайп уже выделенного шаблона
        // канал не увеличивает, но следующую копию того же текста прячет.
        val channelDismissals = affinity?.dismissals ?: 0.0
        val templateDismissals = contentAffinity?.dismissals ?: 0.0
        val userDismissals = if (softSms) {
            senderAffinity?.dismissals ?: 0.0
        } else {
            maxOf(channelDismissals, templateDismissals)
        }
        val shadeAction = ratingShadeAction(
            modelPriority = classified.priority,
            isBlacklisted = effectiveBlacklisted,
            quietModeMuted = quietModeMuted,
            userDismissals = userDismissals,
        )
        val storedPriority = storedPriorityForShade(classified.priority, shadeAction)

        return Decision(
            notificationKey = notificationKey,
            packageName = packageName,
            postedAt = postedAt,
            title = title,
            text = text,
            isSystemNotification = false,
            isWhitelisted = isWhitelisted,
            isBlacklisted = effectiveBlacklisted,
            attachmentPath = attachmentPath,
            ruleId = ruleId,
            features = features,
            score = classified.score,
            priority = storedPriority,
            quietModeMuted = quietModeMuted,
            shouldHide = shadeAction != ShadeAction.LEAVE,
            systemRedactedSensitive = systemRedacted,
            shadeAction = shadeAction,
            ratingSnoozed = shadeAction == ShadeAction.SNOOZE,
            channelDismissals = if (softSms) 0.0 else channelDismissals,
            templateDismissals = if (softSms) 0.0 else templateDismissals,
        )
    }

    /**
     * Запись уже готового [decision] (см. [decide]) в БД. Порядок:
     *  1. upsert строки — коммитится сразу;
     *  2. [afterRowWritten] — опциональный колбэк сразу после строки, до features/score
     *     (раньше сюда клали `cancelNotification`; теперь cancel до persist, колбэк остаётся
     *     для тестов и редких побочных эффектов);
     *  3. POSTED-событие, признаки, скор и очередь тихого режима — одной [AppDatabase.withTransaction],
     *     чтобы крэш посередине не оставлял «строка есть, features/score нет» вперемешку.
     */
    suspend fun persist(decision: Decision, afterRowWritten: suspend () -> Unit = {}) {
        mutexFor(decision.packageName).withLock {
            val entity = NotificationEntity(
                notificationKey = decision.notificationKey,
                packageName = decision.packageName,
                title = decision.title,
                text = decision.text,
                postedAt = decision.postedAt,
                isSystem = decision.isSystemNotification,
                isWhitelisted = decision.isWhitelisted,
                isBlacklisted = decision.isBlacklisted,
                attachmentPath = decision.attachmentPath,
                // Системные в decide() не классифицируются (priority == null) — колонка всё равно
                // нужна SQL-агрегатам Hidden, чтобы не принять сырой score за LOW.
                classifiedPriority = if (decision.isSystemNotification) {
                    Priority.SYSTEM
                } else {
                    decision.priority
                },
                ratingSnoozed = decision.ratingSnoozed,
                // Уведомления из белого и чёрного списков скрыты на главном экране всегда (см.
                // NotificationFeedViewModel.notifications) — пользователь их там не видит и не
                // может тапнуть, поэтому помечаем прочитанными сразу, иначе они бесконечно висят
                // непрочитанными в "Истории".
                isRead = decision.isWhitelisted || decision.isBlacklisted,
            )
            // Возврат из «Скрытых» уже переписал ту же карточку в «Важные».
            // Обычный upsert при другом тексте extras вставил бы вторую строку.
            val replacedHiddenRow = decision.replacesHiddenRow && !decision.isSystemNotification
            val id = if (replacedHiddenRow) {
                repository.absorbRestoredShade(entity)
            } else {
                repository.upsert(entity, systemRedactedSensitive = decision.systemRedactedSensitive)
            }
            if (!replacedHiddenRow) {
                repository.updateShadeClassification(id, entity.classifiedPriority, decision.ratingSnoozed)
            }
            afterRowWritten()
            database.withTransaction {
                eventRepository.recordEvent(
                    NotificationEventEntity(
                        notificationId = id,
                        eventType = NotificationEventType.POSTED,
                        timestamp = decision.postedAt,
                        ruleId = decision.ruleId,
                    ),
                )

                val features = decision.features ?: return@withTransaction
                classifierDataRepository.saveFeatures(features.copy(notificationId = id))
                repository.updateScore(id, decision.score)
                // Настройка «Важные уведомления» (см. QuietModeStateStore.queueImportantEnabled): важное
                // уведомление, приглушённое тихим режимом, не пропадает безвозвратно — помечается для
                // повторного показа по завершении тихого режима (см. QueuedImportantNotifier).
                if (decision.quietModeMuted && decision.priority == Priority.IMPORTANT && quietModeStateStore.queueImportantEnabled.value) {
                    repository.setQueuedForQuietMode(id)
                }
            }
        }
        // Вне мьютекса БД: запись значка на диск не должна сериализовать ingest того же пакета.
        AppIconCache.ensureDiskIcon(context, decision.packageName)
    }
}
