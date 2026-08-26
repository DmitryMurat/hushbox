package com.hushbox.app.notification

import android.content.Context
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.CriticalPackageEntity
import com.hushbox.app.data.local.LastReasonRow
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.NotificationEventRepository
import com.hushbox.app.data.repository.findEnabledRulePriorityInMemory
import com.hushbox.app.data.repository.gateRulePriority
import com.hushbox.app.ui.NotificationListItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import javax.inject.Singleton

/** Общий контекст обогащения (приоритет/explainability), собранный из ограниченных по размеру
 * таблиц (веса, affinity, правила, события) — в отличие от самих уведомлений, не растёт
 * бесконечно, поэтому безопасно держать целиком в памяти и переиспользовать как для обычного
 * списка, так и для постраничной истории (см. [NotificationEnricher]). */
data class EnrichmentContext(
    val weights: ClassifierWeightsEntity,
    /** Персонализированные веса по паре пакет+канал (см. [ClassifierWeightsPairEntity]) — блендятся
     *  с [weights] в [NotificationClassifier.score] по мере накопления `updateCount` для пары. */
    val pairWeightsByKey: Map<Pair<String, String>, ClassifierWeightsPairEntity>,
    val affinityByKey: Map<Pair<String, String>, AppAffinityEntity>,
    val criticalPackages: Set<String>,
    /** Cell Broadcast/WEA-приёмники ([CriticalAppType.EMERGENCY]) — отдельно от [criticalPackages],
     * т.к. это единственный оверрайд, который [NotificationClassifier.classifyFromScore] обязан
     * проверить раньше даже `correctedPriority`. */
    val emergencyPackages: Set<String>,
    val lastReasonByNotificationId: Map<Long, Int?>,
    /** Только `enabled`-правила, без гейтинга и без выбора подходящего — сопоставление конкретному
     *  уведомлению (пакет/канал/текстовое условие правила) и гейтинг тумблером `processRuleNotifications`
     *  делает [resolveRulePriority] той же функцией сопоставления ([findEnabledRulePriorityInMemory]),
     *  что и [HushboxStatusNotifier.classifyLow] — раньше здесь были готовые карты `(пакет, канал) ->
     *  Priority`, которые строились без учёта текстового условия правила (`AppRuleEntity.textPattern`)
     *  и поэтому могли посчитать приоритет иначе, чем счётчик "непрочитано" у виджета/статус-уведомления
     *  для одного и того же уведомления с правилом по ключевому слову. */
    val enabledRules: List<AppRuleEntity>,
    val processRuleNotifications: Boolean,
)

/** Приоритет от подходящего правила для этого конкретного уведомления — см. комментарий у
 *  [EnrichmentContext.enabledRules]. Порядок важен: сначала выбирается самое специфичное совпавшее
 *  правило ([findEnabledRulePriorityInMemory]), и только потом её результат гейтится тумблером
 *  (а не наоборот — иначе гейтнутое более специфичное правило могло бы уступить менее специфичному,
 *  но негейтнутому совпадению, вместо того чтобы просто не сработать вовсе). */
private fun resolveRulePriority(ctx: EnrichmentContext, packageName: String, channelId: String?, title: String?, text: String?): Priority? =
    gateRulePriority(
        findEnabledRulePriorityInMemory(ctx.enabledRules, packageName, channelId, title, text),
        ctx.processRuleNotifications,
    )

/**
 * Превращает [NotificationEntity] + [EnrichmentContext] в [NotificationListItem] для UI —
 * приоритет, explainability, флаг совпадения с правилом. Вынесен из ViewModel, чтобы логику
 * классификации/объяснения можно было тестировать отдельно от Compose/Hilt-обвязки.
 */
@Singleton
class NotificationEnricher @Inject constructor(
    private val eventRepository: NotificationEventRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    private val criticalPackageRepository: CriticalPackageRepository,
    private val appWhitelistRuleRepository: AppWhitelistRuleRepository,
    private val processingStateStore: ProcessingStateStore,
    @ApplicationContext private val context: Context,
) {
    /** [EnrichmentContext], собираемый из тех же источников для любого потребителя (лента, история,
     * статистика) — вынесен сюда, чтобы не дублировать сборку контекста в каждом ViewModel. */
    val enrichmentContext: Flow<EnrichmentContext> = combine(
        classifierDataRepository.observeAffinities(),
        classifierDataRepository.observePairWeights(),
        eventRepository.observeLastReasons(),
        criticalPackageRepository.observeCriticalPackages(),
        appWhitelistRuleRepository.observeRules(),
        processingStateStore.processRuleNotifications,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val affinities = values[0] as List<AppAffinityEntity>

        @Suppress("UNCHECKED_CAST")
        val pairWeights = values[1] as List<ClassifierWeightsPairEntity>

        @Suppress("UNCHECKED_CAST")
        val lastReasons = values[2] as List<LastReasonRow>

        @Suppress("UNCHECKED_CAST")
        val criticalPackages = values[3] as List<CriticalPackageEntity>

        @Suppress("UNCHECKED_CAST")
        val rules = values[4] as List<AppRuleEntity>
        val processRuleNotifications = values[5] as Boolean

        EnrichmentContext(
            weights = classifierDataRepository.getWeights(),
            pairWeightsByKey = pairWeights.associateBy { it.packageName to it.channelId },
            affinityByKey = affinities.associateBy { it.packageName to it.channelId },
            criticalPackages = criticalPackages.map { it.packageName }.toSet(),
            emergencyPackages = criticalPackages.filter { it.appType == CriticalAppType.EMERGENCY }.map { it.packageName }.toSet(),
            lastReasonByNotificationId = lastReasons.associate { it.notificationId to it.reasonCode },
            enabledRules = rules.filter { it.enabled },
            processRuleNotifications = processRuleNotifications,
        )
    }

    /**
     * [includeDebugFields] считает `currentScore`/`affinityConfidence`/`reasons` — используются
     * только на [com.hushbox.app.ui.DebugScreen] (см. [NotificationListItem]), но без этого флага
     * пришлось бы считать их для каждого элемента любого списка (Лента/История/Избранное), включая
     * повторный прогон [NotificationClassifier.score] и построение [Explainability.topReasons] —
     * заметная лишняя работа на каждую сборку контекста/страницу пагинации, если ничего из этого
     * нигде не показывается. По умолчанию выключено; включает только
     * [com.hushbox.app.ui.NotificationFeedViewModel] — там общий расчёт делят между собой главный
     * экран и экран отладки, поэтому эти поля не могут быть выключены персонально для одного лишь
     * главного экрана.
     */
    fun toListItem(
        entity: NotificationEntity,
        ctx: EnrichmentContext,
        features: NotificationFeatureEntity?,
        includeDebugFields: Boolean = false,
    ): NotificationListItem = with(entity) {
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
            val rulePriority = resolveRulePriority(ctx, packageName, null, title, text)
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
        val isEmergencyPackage = packageName in ctx.emergencyPackages
        val rulePriority = resolveRulePriority(ctx, packageName, features.channelId, title, text)
        val matchesRule = rulePriority != null
        val priority = NotificationClassifier.classifyFromScore(
            features,
            score,
            rulePriority,
            correctedPriority,
            isCriticalPackage,
            isEmergencyPackage,
        )
        // Только для экрана отладки: во что превратился бы скор этого же уведомления по текущим
        // (уже обучившимся с момента появления) весам — сам priority выше от этого не зависит,
        // см. комментарий про NotificationClassifier.classifyFromScore.
        val currentScore: Double?
        val affinityConfidence: Double?
        val originalReasons: List<String>
        if (includeDebugFields) {
            val pairWeights = ctx.pairWeightsByKey[packageName to channelId]
            currentScore = NotificationClassifier.score(features, weights, opens, dismissals, pairWeights)
            affinityConfidence = AffinitySmoothing.confidence(opens, dismissals)
            originalReasons = if (isEmergencyPackage) {
                listOf("экстренное оповещение (WEA/Cell Broadcast)")
            } else if (rulePriority == Priority.IMPORTANT) {
                // Не дублируем: совпадение с правилом «Показывать всегда» и так видно по полю
                // «Классификация» (приоритет становится IMPORTANT).
                emptyList()
            } else if (rulePriority == Priority.LOW) {
                listOf("Понижено правилом")
            } else if (features.hasSensitiveKeyword) {
                listOf("похоже на код подтверждения/OTP")
            } else if (features.isCallOrAlarmCategory) {
                listOf("похоже на звонок или будильник")
            } else {
                // weights здесь только для текста объяснения "почему" — сам priority выше от него не зависит.
                val vector = NotificationFeatureVector.from(features, opens, dismissals)
                Explainability.topReasons(vector, weights)
                    .filterNot { it.startsWith("обычная реакция") || it.startsWith("важность канала") }
            }
        } else {
            currentScore = null
            affinityConfidence = null
            originalReasons = emptyList()
        }
        return NotificationListItem(
            notification = this,
            priority = priority,
            affinityScore = affinityScore,
            reasons = originalReasons,
            isPinned = correctedPriority != null || rulePriority != null,
            appCategory = appCategory,
            channelImportance = features.channelImportance,
            removalReasonLabel = removalReasonLabel,
            channelId = features.channelId,
            matchesRule = matchesRule,
            currentScore = currentScore,
            affinityConfidence = affinityConfidence,
            notificationCategory = features.notificationCategory,
        )
    }
}
