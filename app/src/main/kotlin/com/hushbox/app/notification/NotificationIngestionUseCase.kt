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
 *  - [persist] — сначала upsert строки (чтобы уведомление уже было в Hushbox), затем колбэк
 *    вызывающей стороны (там `cancelNotification()`, если [Decision.shouldHide]), затем остальные
 *    записи одной транзакцией. Так скрытие шторки не ждёт features/score, но крэш после cancel
 *    больше не теряет уведомление, а `onNotificationRemoved` уже находит строку.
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
     * Итог [decide] — всё, что нужно [persist] для записи в БД, плюс [shouldHide] для колбэка
     * `cancelNotification()` вызывающей стороны сразу после upsert строки, до остальных записей.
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
    )

    /**
     * Возвращает [Decision] — только классификация ([NotificationClassifier.decidePostedNotification]),
     * без единой записи в БД. `weights`/`pairWeights`/`affinity` (см. [ClassifierDataRepository])
     * по-прежнему читаются из Room, но на пути к `cancelNotification()` это теперь только чтения —
     * более медленные записи (см. [persist]) отложены на потом.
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
    ): Decision {
        val isWhitelisted = rawRulePriority == Priority.IMPORTANT

        // Системные не классифицируем моделью — но явное правило чёрного списка (в т.ч. с текстовым
        // условием) должно суметь скрыть часть системных уведомлений, которые реально можно смахнуть.
        // Для по-настоящему несмахиваемых (FLAG_ONGOING_EVENT/FLAG_NO_CLEAR) cancelNotification() и
        // так молча ничего не делает (см. isUnhideable) — отдельно различать эти случаи здесь не нужно.
        if (isSystemNotification) {
            val shouldHide = isBlacklisted || isQuietModeMuted(isWhitelisted, isCriticalPackage, isEmergencyPackage, isCallOrAlarmCategory)
            return Decision(
                notificationKey = notificationKey,
                packageName = packageName,
                postedAt = postedAt,
                title = title,
                text = text,
                isSystemNotification = true,
                isWhitelisted = isWhitelisted,
                isBlacklisted = isBlacklisted,
                attachmentPath = attachmentPath,
                ruleId = ruleId,
                features = null,
                score = null,
                priority = null,
                quietModeMuted = false,
                shouldHide = shouldHide,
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
        )

        // rawRulePriority передаётся классификатору как есть, без учёта тумблера «Обработка правил»
        // (processRuleNotifications): он управляет только видимостью whitelisted-уведомлений в
        // общих вкладках (см. NotificationEntity.isWhitelisted и NotificationDao.pagingSource), а не
        // их классификацией — совпадение с IMPORTANT-правилом форсирует приоритет независимо от того,
        // показывается ли уведомление в общих вкладках или только на экране «Отладка».
        val resolvedChannelId = channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        val weights = classifierDataRepository.getWeights()
        val pairWeights = classifierDataRepository.getPairWeights(packageName, resolvedChannelId)
        val affinity = classifierDataRepository.getAffinity(packageName, resolvedChannelId)
        val contentAffinity = features.templateId?.let { templateId ->
            classifierDataRepository.getContentAffinity(packageName, resolvedChannelId, templateId)
        }
        val classified = NotificationClassifier.decidePostedNotification(
            features,
            weights,
            affinity,
            rawRulePriority,
            isCriticalPackage,
            isEmergencyPackage,
            isBlacklisted,
            pairWeights,
            contentAffinity,
        )
        val quietModeMuted = classified.priority != Priority.CRITICAL &&
            isQuietModeMuted(isWhitelisted, isCriticalPackage, isEmergencyPackage, isCallOrAlarmCategory)

        return Decision(
            notificationKey = notificationKey,
            packageName = packageName,
            postedAt = postedAt,
            title = title,
            text = text,
            isSystemNotification = false,
            isWhitelisted = isWhitelisted,
            isBlacklisted = isBlacklisted,
            attachmentPath = attachmentPath,
            ruleId = ruleId,
            features = features,
            score = classified.score,
            priority = classified.priority,
            quietModeMuted = quietModeMuted,
            shouldHide = classified.shouldHide || quietModeMuted,
        )
    }

    /**
     * Запись уже готового [decision] (см. [decide]) в БД. Порядок важен, см.
     * [HushboxNotificationListenerService.onNotificationPosted]:
     *  1. upsert строки — коммитится сразу, чтобы уведомление не пропало из Hushbox, если дальше
     *     упадёт запись, и чтобы `onNotificationRemoved` уже нашёл строку;
     *  2. [afterRowWritten] — туда вызывающая сторона кладёт `cancelNotification()`, если
     *     [Decision.shouldHide]: скрытие шторки по-прежнему не ждёт features/score;
     *  3. POSTED-событие, признаки, скор и очередь тихого режима — одной [AppDatabase.withTransaction],
     *     чтобы крэш посередине не оставлял «строка есть, features/score нет» вперемешку.
     */
    suspend fun persist(decision: Decision, afterRowWritten: suspend () -> Unit = {}) {
        mutexFor(decision.packageName).withLock {
            val id = repository.upsert(
                NotificationEntity(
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
                    // Уведомления из белого и чёрного списков скрыты на главном экране всегда (см.
                    // NotificationFeedViewModel.notifications) — пользователь их там не видит и не
                    // может тапнуть, поэтому помечаем прочитанными сразу, иначе они бесконечно висят
                    // непрочитанными в "Истории".
                    isRead = decision.isWhitelisted || decision.isBlacklisted,
                ),
            )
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
    }

    /** Тихий режим приглушает всё, кроме критичных уведомлений (звонки/будильники/экстренные —
     *  см. вызывающую сторону) и, если включён [QuietModeStateStore.respectWhitelist], уведомлений из
     *  белого списка (см. [com.hushbox.app.data.local.AppRuleEntity]/[com.hushbox.app.data.local.RuleKind.WHITELIST]). */
    private fun isQuietModeMuted(
        isWhitelisted: Boolean,
        isCriticalPackage: Boolean,
        isEmergencyPackage: Boolean,
        isCallOrAlarmCategory: Boolean,
    ): Boolean {
        if (isCriticalPackage || isEmergencyPackage || isCallOrAlarmCategory) return false
        if (isWhitelisted && quietModeStateStore.respectWhitelist.value) return false
        return quietModeStateStore.isActiveNow()
    }
}
