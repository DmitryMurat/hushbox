package com.hushbox.app.notification

import com.hushbox.app.data.local.TemplateUniquenessCounts
import com.hushbox.app.data.repository.ClassifierDataRepository
import javax.inject.Inject
import javax.inject.Singleton

private const val DAY_MS = 24 * 60 * 60 * 1000L

/**
 * Промоут шаблона в `content_affinity` и сидирование opens/dismissals из истории карточек
 * с тем же [com.hushbox.app.data.local.NotificationFeatureEntity.templateId] в окне ретеншна.
 */
@Singleton
class ContentTemplatePromoter @Inject constructor(
    private val classifierDataRepository: ClassifierDataRepository,
    private val retentionStore: RetentionStore,
) {

    fun windowSincePostedAt(anchorTimestamp: Long): Long {
        val days = retentionStore.retentionDays.value
        return anchorTimestamp - days * DAY_MS
    }

    /**
     * Если шаблон должен трекаться и строки ещё нет — создаёт [ContentAffinityEntity] из истории.
     * @param smsSenderId не-null при soft SMS: энтропия и count ≥ 2 считаются внутри отправителя (T2/7A).
     * @return true, если шаблонный слой активен для этой тройки (уже был или только что промоутнут).
     */
    suspend fun seedFromHistoryIfNeeded(
        packageName: String,
        channelId: String,
        templateId: String,
        preview: String,
        anchorTimestamp: Long,
        excludeNotificationId: Long,
        smsSenderId: String? = null,
    ): Boolean {
        val sincePostedAt = windowSincePostedAt(anchorTimestamp)
        if (!shouldTrackTemplate(packageName, channelId, templateId, sincePostedAt, smsSenderId)) {
            return false
        }
        if (classifierDataRepository.getContentAffinity(packageName, channelId, templateId) != null) {
            return true
        }
        val notifications = if (smsSenderId != null) {
            classifierDataRepository.findTemplateNotificationsSinceForSender(
                packageName,
                channelId,
                templateId,
                smsSenderId,
                sincePostedAt,
            )
        } else {
            classifierDataRepository.findTemplateNotificationsSince(
                packageName,
                channelId,
                templateId,
                sincePostedAt,
            )
        }
        val events = classifierDataRepository.findTrainingEventsForNotifications(
            notifications.map { it.notificationId },
        )
        val signals = ContentAffinitySeed.buildSignals(notifications, events, excludeNotificationId)
        val seeded = ContentAffinitySeed.foldSignals(
            packageName,
            channelId,
            templateId,
            preview,
            signals,
        )
        if (seeded != null) {
            classifierDataRepository.saveContentAffinity(seeded)
        }
        return true
    }

    suspend fun shouldTrackTemplate(
        packageName: String,
        channelId: String,
        templateId: String,
        sincePostedAt: Long,
        smsSenderId: String? = null,
    ): Boolean {
        val alreadyPromoted = classifierDataRepository.getContentAffinity(packageName, channelId, templateId) != null
        val count: Int
        val uniqueness: TemplateUniquenessCounts
        if (smsSenderId != null) {
            count = classifierDataRepository.countByTemplateSinceForSender(
                packageName, channelId, templateId, smsSenderId, sincePostedAt,
            )
            uniqueness = classifierDataRepository.templateUniquenessSinceForSender(
                packageName, channelId, smsSenderId, sincePostedAt,
            )
        } else {
            count = classifierDataRepository.countByTemplateSince(packageName, channelId, templateId, sincePostedAt)
            uniqueness = classifierDataRepository.templateUniquenessSince(packageName, channelId, sincePostedAt)
        }
        return ContentTemplatePolicy.shouldTrackTemplate(
            alreadyPromoted = alreadyPromoted,
            notificationsWithThisTemplate = count,
            totalInChannel = uniqueness.total,
            distinctTemplates = uniqueness.distinctTemplates,
        )
    }

    suspend fun isTemplateTracked(
        packageName: String,
        channelId: String,
        templateId: String,
        anchorTimestamp: Long,
        smsSenderId: String? = null,
    ): Boolean {
        val sincePostedAt = windowSincePostedAt(anchorTimestamp)
        return shouldTrackTemplate(packageName, channelId, templateId, sincePostedAt, smsSenderId)
    }
}
