package com.hushbox.app.notification

import android.content.Context
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.gateRulePriority
import com.hushbox.app.ui.NotificationListItem
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Общий контекст обогащения (приоритет/explainability), собранный из ограниченных по размеру
 * таблиц (веса, affinity, правила, события) — в отличие от самих уведомлений, не растёт
 * бесконечно, поэтому безопасно держать целиком в памяти и переиспользовать как для обычного
 * списка, так и для постраничной истории (см. [NotificationEnricher]). */
data class EnrichmentContext(
    val weights: ClassifierWeightsEntity,
    val affinityByKey: Map<Pair<String, String>, AppAffinityEntity>,
    val criticalPackages: Set<String>,
    val lastReasonByNotificationId: Map<Long, Int?>,
    /** Приоритет из включённого правила «Все каналы» (см. [AppRuleEntity.ALL_CHANNELS_ID]) — уже
     * гейтится тумблером `allowlistProcessingEnabled` для IMPORTANT (см. [gateRulePriority]). */
    val allChannelsRulePriority: Map<String, Priority>,
    /** Приоритет из включённого правила на конкретный канал — специфичнее, чем «Все каналы». */
    val channelRulePriority: Map<Pair<String, String>, Priority>,
)

/**
 * Превращает [NotificationEntity] + [EnrichmentContext] в [NotificationListItem] для UI —
 * приоритет, explainability, флаг совпадения с правилом. Вынесен из ViewModel, чтобы логику
 * классификации/объяснения можно было тестировать отдельно от Compose/Hilt-обвязки.
 */
@Singleton
class NotificationEnricher @Inject constructor(
    private val repository: NotificationRepository,
    @ApplicationContext private val context: Context,
) {
    /** Версия для постраничной истории — Paging грузит и мапит элементы по одному, поэтому
     * batch-запрос признаков (см. основной [toListItem]) здесь недоступен. */
    suspend fun toListItem(entity: NotificationEntity, ctx: EnrichmentContext): NotificationListItem =
        toListItem(entity, ctx, repository.getFeatures(entity.id))

    fun toListItem(entity: NotificationEntity, ctx: EnrichmentContext, features: NotificationFeatureEntity?): NotificationListItem = with(entity) {
        val weights = ctx.weights
        val removalReasonLabel = removalReasonName(ctx.lastReasonByNotificationId[id])
        val appCategory = AppCategoryResolver.resolve(context, packageName)
        val channelId = features?.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        val affinity = ctx.affinityByKey[packageName to channelId]
        val affinityScore = affinity?.score
        val opens = affinity?.opens ?: 0.0
        val dismissals = affinity?.dismissals ?: 0.0

        if (isSystem) {
            return NotificationListItem(
                notification = this,
                priority = Priority.SYSTEM,
                affinityScore = affinityScore,
                reasons = emptyList(),
                isPinned = false,
                appCategory = appCategory,
                channelImportance = features?.channelImportance,
                removalReasonLabel = removalReasonLabel,
                channelId = features?.channelId,
            )
        }

        if (features == null) {
            val rulePriority = ctx.allChannelsRulePriority[packageName]
            return NotificationListItem(
                notification = this,
                priority = correctedPriority ?: rulePriority ?: Priority.IMPORTANT,
                affinityScore = affinityScore,
                reasons = emptyList(),
                isPinned = correctedPriority != null || rulePriority != null,
                appCategory = appCategory,
                channelImportance = null,
                removalReasonLabel = removalReasonLabel,
                channelId = null,
                matchesRule = rulePriority != null,
            )
        }

        // Приоритет — по скору, сохранённому на момент постановки уведомления (см.
        // NotificationClassifier.classifyFromScore), а не пересчитан заново по текущим весам:
        // иначе обучение модели на одной ручной коррекции задним числом меняло бы видимый тип
        // у других уже показанных уведомлений, включая уведомления других приложений.
        val isCriticalPackage = packageName in ctx.criticalPackages
        val rulePriority = ctx.channelRulePriority[packageName to channelId] ?: ctx.allChannelsRulePriority[packageName]
        val matchesRule = rulePriority != null
        val priority = NotificationClassifier.classifyFromScore(features, score, rulePriority, correctedPriority, isCriticalPackage)
        val originalReasons = if (rulePriority == Priority.IMPORTANT) {
            listOf("Совпадает с правилом «Показывать всегда»")
        } else if (rulePriority == Priority.LOW) {
            listOf("Понижено правилом")
        } else if (features.hasSensitiveKeyword) {
            listOf("похоже на код подтверждения/OTP")
        } else {
            // weights здесь только для текста объяснения "почему" — сам priority выше от него не зависит.
            val vector = NotificationFeatureVector.from(features, opens, dismissals)
            // "обычная реакция" дублирует важность канала, которая теперь показывается отдельной
            // строкой на экране отладки — не дублируем её ещё и в списке причин.
            Explainability.topReasons(vector, weights).filterNot { it.startsWith("обычная реакция") }
        }
        val reasons = if (correctedPriority != null) {
            originalReasons + "категория изменена пользователем"
        } else {
            originalReasons
        }
        return NotificationListItem(
            notification = this,
            priority = priority,
            affinityScore = affinityScore,
            reasons = reasons,
            isPinned = correctedPriority != null || rulePriority != null,
            appCategory = appCategory,
            channelImportance = features.channelImportance,
            removalReasonLabel = removalReasonLabel,
            channelId = features.channelId,
            matchesRule = matchesRule,
        )
    }
}
