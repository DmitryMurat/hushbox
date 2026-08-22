package com.hushbox.app.notification

import android.content.Context
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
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
 * Пайплайн сохранения и классификации только что показанного уведомления — сохранить строку,
 * записать событие POSTED, извлечь признаки, посчитать скор/приоритет. Вынесен из
 * [HushboxNotificationListenerService], которая теперь отвечает только за гейтинг (свои/критичные/
 * allowlist-уведомления), разбор `StatusBarNotification`/`RankingMap` и вызов этого use case — так
 * пайплайн можно тестировать напрямую, без Android-инстанса `NotificationListenerService` и без
 * системных классов `StatusBarNotification`/`RankingMap` (берёт уже разобранные простые значения).
 *
 * Гейтинг (own-notification, критичные приложения, allowlist) остаётся в вызывающей стороне: он
 * решает, нужно ли вообще сохранять уведомление, тогда как этот класс уже работает с уведомлением,
 * которое точно нужно сохранить.
 */
@Singleton
class NotificationIngestionUseCase @Inject constructor(
    private val repository: NotificationRepository,
    private val eventRepository: NotificationEventRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    private val quietModeStateStore: QuietModeStateStore,
    @ApplicationContext private val context: Context,
) {
    /** Мьютекс на пакет — сериализует [ingest] для уведомлений одного приложения. Без этого два
     *  почти одновременных `onNotificationPosted` для семантически одного и того же уведомления
     *  (Android иногда перевыпускает его с новым notificationKey за миллисекунды) могут выполнить
     *  свои SELECT в [com.hushbox.app.data.local.NotificationDao.upsert] раньше, чем закоммитится
     *  INSERT другого — оба не найдут существующую строку и создадут два дубля, которые затем
     *  независимо классифицируются по общему изменяемому состоянию (веса/affinity) и расходятся
     *  по разным вкладкам. Ключ — только `packageName`, т.к. [findRecentDuplicateByContent][com.hushbox.app.data.local.NotificationDao.findRecentDuplicateByContent]
     *  ищет дубль по содержимому в рамках всего пакета, без учёта канала. */
    private val ingestMutexes = ConcurrentHashMap<String, Mutex>()

    private fun mutexFor(packageName: String): Mutex =
        ingestMutexes.computeIfAbsent(packageName) { Mutex() }

    /** Возвращает `true`, если уведомление нужно скрыть из системной шторки (см.
     *  [NotificationClassifier.decidePostedNotification]) — вызывающая сторона сама решает, звать
     *  ли `cancelNotification`, этот класс с Android-шторкой напрямую не работает. */
    suspend fun ingest(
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
    ): Boolean = mutexFor(packageName).withLock {
        val isWhitelisted = rawRulePriority == Priority.IMPORTANT
        val id = repository.upsert(
            NotificationEntity(
                notificationKey = notificationKey,
                packageName = packageName,
                title = title,
                text = text,
                postedAt = postedAt,
                isSystem = isSystemNotification,
                isWhitelisted = isWhitelisted,
                isBlacklisted = isBlacklisted,
                attachmentPath = attachmentPath,
                // Уведомления из белого и чёрного списков скрыты на главном экране всегда (см.
                // NotificationFeedViewModel.notifications) — пользователь их там не видит и не может
                // тапнуть, поэтому помечаем прочитанными сразу, иначе они бесконечно висят
                // непрочитанными в "Истории".
                isRead = isWhitelisted || isBlacklisted,
            ),
        )
        eventRepository.recordEvent(
            NotificationEventEntity(
                notificationId = id,
                eventType = NotificationEventType.POSTED,
                timestamp = postedAt,
                ruleId = ruleId,
            ),
        )

        // Системные не классифицируем моделью — но явное правило чёрного списка (в т.ч. с текстовым
        // условием) должно суметь скрыть часть системных уведомлений, которые реально можно смахнуть.
        // Для по-настоящему несмахиваемых (FLAG_ONGOING_EVENT/FLAG_NO_CLEAR) cancelNotification() и
        // так молча ничего не делает (см. isUnhideable) — отдельно различать эти случаи здесь не нужно.
        if (isSystemNotification) return isBlacklisted || isQuietModeMuted(isWhitelisted, isCriticalPackage, isEmergencyPackage, isCallOrAlarmCategory)

        val appCategory = AppCategoryResolver.resolve(context, packageName)
        val features = NotificationFeatureExtractor.extract(
            notificationId = id,
            appCategory = appCategory,
            channelId = channelId,
            channelImportance = channelImportance,
            title = title,
            text = text,
            postedAt = postedAt,
            isCallOrAlarmCategory = isCallOrAlarmCategory,
            notificationCategory = notificationCategory,
        )
        classifierDataRepository.saveFeatures(features)

        // rawRulePriority передаётся классификатору как есть, без учёта тумблера «Обработка правил»
        // (processRuleNotifications): он управляет только видимостью whitelisted-уведомлений в
        // общих вкладках (см. NotificationEntity.isWhitelisted и NotificationDao.pagingSource), а не
        // их классификацией — совпадение с IMPORTANT-правилом форсирует приоритет независимо от того,
        // показывается ли уведомление в общих вкладках или только на экране «Отладка».
        val resolvedChannelId = channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        val weights = classifierDataRepository.getWeights()
        val pairWeights = classifierDataRepository.getPairWeights(packageName, resolvedChannelId)
        val affinity = classifierDataRepository.getAffinity(packageName, resolvedChannelId)
        val decision = NotificationClassifier.decidePostedNotification(
            features,
            weights,
            affinity,
            rawRulePriority,
            isCriticalPackage,
            isEmergencyPackage,
            isBlacklisted,
            pairWeights,
        )
        repository.updateScore(id, decision.score)
        val quietModeMuted = decision.priority != Priority.CRITICAL &&
            isQuietModeMuted(isWhitelisted, isCriticalPackage, isEmergencyPackage, isCallOrAlarmCategory)
        // Настройка «Важные уведомления» (см. QuietModeStateStore.queueImportantEnabled): важное
        // уведомление, приглушённое тихим режимом, не пропадает безвозвратно — помечается для
        // повторного показа по завершении тихого режима (см. QueuedImportantNotifier).
        if (quietModeMuted && decision.priority == Priority.IMPORTANT && quietModeStateStore.queueImportantEnabled.value) {
            repository.setQueuedForQuietMode(id)
        }
        return decision.shouldHide || quietModeMuted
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
