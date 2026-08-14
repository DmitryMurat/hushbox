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
    @ApplicationContext private val context: Context,
) {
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
    ): Boolean {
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
            ),
        )

        // Системные не классифицируем моделью — но явное правило чёрного списка (в т.ч. с текстовым
        // условием) должно суметь скрыть часть системных уведомлений, которые реально можно смахнуть.
        // Для по-настоящему несмахиваемых (FLAG_ONGOING_EVENT/FLAG_NO_CLEAR) cancelNotification() и
        // так молча ничего не делает (см. isUnhideable) — отдельно различать эти случаи здесь не нужно.
        if (isSystemNotification) return isBlacklisted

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
        return decision.shouldHide
    }
}
