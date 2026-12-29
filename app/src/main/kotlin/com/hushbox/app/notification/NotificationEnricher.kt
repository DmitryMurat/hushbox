package com.hushbox.app.notification

import android.content.Context
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.ContentAffinityEntity
import com.hushbox.app.data.local.CriticalPackageEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.repository.AppBlacklistRuleRepository
import com.hushbox.app.data.repository.EmptyAppBlacklistRuleRepository
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.findEnabledRulePriorityInMemory
import com.hushbox.app.data.repository.gateRulePriority
import com.hushbox.app.di.ApplicationScope
import com.hushbox.app.ui.NotificationListItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/** Общий контекст обогащения (приоритет/explainability), собранный из ограниченных по размеру
 * таблиц (веса, affinity, правила) — в отличие от самих уведомлений, не растёт
 * бесконечно, поэтому безопасно держать целиком в памяти и переиспользовать как для обычного
 * списка, так и для постраничной истории (см. [NotificationEnricher]).
 *
 * Last-reason по событиям сюда намеренно не входит: единственный UI-потребитель —
 * [com.hushbox.app.ui.DebugScreen], а подписка на append-only `notification_events` иначе
 * пересобирала бы ленту/историю/избранное/статистику на каждое POSTED/OPENED/DISMISSED. */
data class EnrichmentContext(
    val weights: ClassifierWeightsEntity,
    /** Персонализированные веса по паре пакет+канал (см. [ClassifierWeightsPairEntity]) — блендятся
     *  с [weights] в [NotificationClassifier.score] по мере накопления `updateCount` для пары. */
    val pairWeightsByKey: Map<Pair<String, String>, ClassifierWeightsPairEntity>,
    val affinityByKey: Map<Pair<String, String>, AppAffinityEntity>,
    /** Шаблонный слой (пакет+канал+templateId) — для live-`currentScore` на отладке, тот же
     *  иерархический бленд, что [NotificationClassifier.score] на ingest и после коррекции. */
    val contentAffinityByKey: Map<Triple<String, String, String>, ContentAffinityEntity> = emptyMap(),
    val criticalPackages: Set<String>,
    /** Cell Broadcast/WEA-приёмники ([CriticalAppType.EMERGENCY]) — отдельно от [criticalPackages],
     * т.к. это единственный оверрайд, который [NotificationClassifier.classifyFromScore] обязан
     * проверить раньше даже `correctedPriority`. */
    val emergencyPackages: Set<String>,
    /** Только `enabled`-правила, без гейтинга и без выбора подходящего — сопоставление конкретному
     *  уведомлению (пакет/канал/текстовое условие правила) и гейтинг тумблером `processRuleNotifications`
     *  делает [resolveRulePriority] той же функцией сопоставления ([findEnabledRulePriorityInMemory]),
     *  что и [HushboxStatusNotifier] — раньше здесь были готовые карты `(пакет, канал) ->
     *  Priority`, которые строились без учёта текстового условия правила (`AppRuleEntity.textPattern`)
     *  и поэтому могли посчитать приоритет иначе, чем счётчик "непрочитано" у виджета/статус-уведомления
     *  для одного и того же уведомления с правилом по ключевому слову. */
    val enabledRules: List<AppRuleEntity>,
    val processRuleNotifications: Boolean,
    /** Включённые правила чёрного списка — для ленты «Сегодня»: заглушка sensitive не показывается,
     *  если пакет уже в списке. В [resolveRulePriority] не участвует (там только белый список). */
    val enabledBlacklistRules: List<AppRuleEntity> = emptyList(),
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
    private val classifierDataRepository: ClassifierDataRepository,
    private val criticalPackageRepository: CriticalPackageRepository,
    private val appWhitelistRuleRepository: AppWhitelistRuleRepository,
    private val processingStateStore: ProcessingStateStore,
    @ApplicationContext private val context: Context,
    @ApplicationScope private val appScope: CoroutineScope,
    private val appBlacklistRuleRepository: AppBlacklistRuleRepository = EmptyAppBlacklistRuleRepository(),
) {
    /** Холодная сборка [EnrichmentContext] из тех же источников для любого потребителя (лента,
     * история, статистика). Наружу не отдаётся — потребители читают горячий [enrichmentContext],
     * чтобы не плодить параллельные Room-подписки и пересчёт на каждую эмиссию.
     * Last-reason не входит: см. [EnrichmentContext]; debug-экран комбинирует его сам. */
    private val enrichmentContextSource: Flow<EnrichmentContext> = combine(
        combine(
            classifierDataRepository.observeAffinities(),
            classifierDataRepository.observePairWeights(),
            classifierDataRepository.observeWeights(),
        ) { affinities, pairWeights, weights ->
            Triple(affinities, pairWeights, weights)
        },
        combine(
            criticalPackageRepository.observeCriticalPackages(),
            appWhitelistRuleRepository.observeRules(),
            appBlacklistRuleRepository.observeRules(),
            processingStateStore.processRuleNotifications,
            processingStateStore.smsProcessingEnabled,
        ) { criticalPackages, rules, blacklistRules, processRuleNotifications, smsProcessingEnabled ->
            // Soft SMS: пакет остаётся в critical_packages, но UI/classifyFromScore не форсят CRITICAL.
            val effectiveCritical = if (smsProcessingEnabled) {
                criticalPackages.filterNot { it.appType == CriticalAppType.SMS }
            } else {
                criticalPackages
            }
            PackageRulesSlice(effectiveCritical, rules, blacklistRules, processRuleNotifications)
        },
        classifierDataRepository.observeContentAffinities(),
    ) { affinitiesAndWeights, packagesAndRules, contentAffinities ->
        val (affinities, pairWeights, weights) = affinitiesAndWeights
        val (criticalPackages, rules, blacklistRules, processRuleNotifications) = packagesAndRules
        EnrichmentContext(
            weights = weights,
            pairWeightsByKey = pairWeights.associateBy { it.packageName to it.channelId },
            affinityByKey = affinities.associateBy { it.packageName to it.channelId },
            contentAffinityByKey = contentAffinities.associateBy {
                Triple(it.packageName, it.channelId, it.templateId)
            },
            criticalPackages = criticalPackages.map { it.packageName }.toSet(),
            emergencyPackages = criticalPackages.filter { it.appType == CriticalAppType.EMERGENCY }.map { it.packageName }.toSet(),
            enabledRules = rules.filter { it.enabled },
            processRuleNotifications = processRuleNotifications,
            enabledBlacklistRules = blacklistRules.filter { it.enabled },
        )
    }

    /** Единый горячий snapshot [EnrichmentContext] для всех потребителей (лента, статус-уведомление,
     * история, избранное): одна общая подписка на источники вместо независимой в каждом ViewModel.
     * `stateIn` на [ApplicationScope] со стартом [SharingStarted.Eagerly] — источники всё равно
     * держатся живыми постоянным наблюдателем в [HushboxStatusNotifier], а `.value` нужен его
     * синхронным путям. Начальное значение — нейтральный контекст (дефолтные веса, пустые карты):
     * перекрывается первой реальной эмиссией раньше, чем его успевает прочитать любой потребитель
     * (у всех на входе ещё и Room-запрос своих данных). */
    val enrichmentContext: StateFlow<EnrichmentContext> = enrichmentContextSource.stateIn(
        appScope,
        SharingStarted.Eagerly,
        EnrichmentContext(
            weights = ClassifierWeightsEntity.DEFAULT,
            pairWeightsByKey = emptyMap(),
            affinityByKey = emptyMap(),
            contentAffinityByKey = emptyMap(),
            criticalPackages = emptySet(),
            emergencyPackages = emptySet(),
            enabledRules = emptyList(),
            processRuleNotifications = processingStateStore.processRuleNotifications.value,
        ),
    )

    /**
     * [includeDebugFields] считает `currentScore`/`affinityConfidence`/`reasons` и
     * `removalReasonLabel` — используются только на [com.hushbox.app.ui.DebugScreen]
     * (см. [NotificationListItem]), но без этого флага пришлось бы считать их для каждого
     * элемента любого списка (Лента/История/Избранное), включая повторный прогон
     * [NotificationClassifier.score] и построение [Explainability.topReasons] — заметная лишняя
     * работа на каждую сборку контекста/страницу пагинации, если ничего из этого нигде не
     * показывается. По умолчанию выключено; включает только
     * [com.hushbox.app.ui.NotificationFeedViewModel] для экрана отладки.
     *
     * [lastReasonByNotificationId] передаётся только debug-путём (не часть [EnrichmentContext]),
     * чтобы лента не пересобиралась на каждое событие.
     */
    fun toListItem(
        entity: NotificationEntity,
        ctx: EnrichmentContext,
        features: NotificationFeatureEntity?,
        includeDebugFields: Boolean = false,
        lastReasonByNotificationId: Map<Long, Int?> = emptyMap(),
    ): NotificationListItem = with(entity) {
        val weights = ctx.weights
        val removalReasonLabel = if (includeDebugFields) {
            removalReasonName(lastReasonByNotificationId[id])
        } else {
            null
        }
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
                explanation = null,
                systemRedactedSensitive = features?.systemRedactedSensitive == true,
            )
        }

        if (features == null) {
            val rulePriority = resolveRulePriority(ctx, packageName, null, title, text)
            val priority = correctedPriority ?: rulePriority ?: Priority.IMPORTANT
            val isEmergencyPackage = packageName in ctx.emergencyPackages
            val isCriticalPackage = packageName in ctx.criticalPackages
            return NotificationListItem(
                notification = this,
                priority = priority,
                affinityScore = affinityScore,
                reasons = emptyList(),
                isPinned = correctedPriority != null || rulePriority != null,
                appCategory = appCategory,
                channelImportance = null,
                removalReasonLabel = removalReasonLabel,
                channelId = null,
                matchesRule = rulePriority != null,
                explanation = UserFacingExplanationResolver.resolve(
                    priority = priority,
                    correctedPriority = correctedPriority,
                    rulePriority = rulePriority,
                    isEmergencyPackage = isEmergencyPackage,
                    isCriticalPackage = isCriticalPackage,
                    features = null,
                    opens = opens,
                    dismissals = dismissals,
                ),
            )
        }

        // Приоритет — по скору, сохранённому на момент постановки уведомления (см.
        // NotificationClassifier.classifyFromScore), а не пересчитан заново по текущим весам:
        // иначе обучение модели на одной ручной коррекции задним числом меняло бы видимый тип
        // у других уже показанных уведомлений, включая уведомления других приложений.
        // Исключение — первое ещё видимое LOW/MIN: скор ниже порога, но шторку не трогали,
        // и classifiedPriority уже IMPORTANT (см. listPriorityForShade).
        val isCriticalPackage = packageName in ctx.criticalPackages
        val isEmergencyPackage = packageName in ctx.emergencyPackages
        val rulePriority = resolveRulePriority(ctx, packageName, features.channelId, title, text)
        val matchesRule = rulePriority != null
        val priority = listPriorityForShade(
            scorePriority = NotificationClassifier.classifyFromScore(
                features,
                score,
                rulePriority,
                correctedPriority,
                isCriticalPackage,
                isEmergencyPackage,
            ),
            correctedPriority = correctedPriority,
            rulePriority = rulePriority,
            classifiedPriority = classifiedPriority,
            ratingSnoozed = ratingSnoozed,
        )
        // Только для экрана отладки: во что превратился бы скор этого же уведомления по текущим
        // (уже обучившимся с момента появления) весам — сам priority выше от этого не зависит,
        // см. комментарий про NotificationClassifier.classifyFromScore.
        val currentScore: Double?
        val affinityConfidence: Double?
        val originalReasons: List<String>
        if (includeDebugFields) {
            val pairWeights = ctx.pairWeightsByKey[packageName to channelId]
            val contentAffinity = features.templateId?.let { templateId ->
                ctx.contentAffinityByKey[Triple(packageName, channelId, templateId)]
            }
            currentScore = NotificationClassifier.score(
                features,
                weights,
                opens,
                dismissals,
                pairWeights,
                templateOpens = contentAffinity?.opens ?: 0.0,
                templateDismissals = contentAffinity?.dismissals ?: 0.0,
            )
            affinityConfidence = AffinitySmoothing.confidence(opens, dismissals)
            originalReasons = if (isEmergencyPackage) {
                listOf("экстренное оповещение (WEA/Cell Broadcast)")
            } else if (rulePriority == Priority.IMPORTANT) {
                // Не дублируем: совпадение с правилом «Показывать всегда» и так видно по полю
                // «Классификация» (приоритет становится IMPORTANT).
                emptyList()
            } else if (rulePriority == Priority.LOW) {
                listOf("Понижено правилом")
            } else if (features.systemRedactedSensitive && priority != Priority.LOW) {
                listOf("Система скрыла текст уведомления")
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
            explanation = UserFacingExplanationResolver.resolve(
                priority = priority,
                correctedPriority = correctedPriority,
                rulePriority = rulePriority,
                isEmergencyPackage = isEmergencyPackage,
                isCriticalPackage = isCriticalPackage,
                features = features,
                opens = opens,
                dismissals = dismissals,
            ),
            systemRedactedSensitive = features.systemRedactedSensitive,
        )
    }
}

/** Срез пакетов и правил для [EnrichmentContext] — четыре значения не влезают в [Triple]. */
private data class PackageRulesSlice(
    val criticalPackages: List<CriticalPackageEntity>,
    val whitelistRules: List<AppRuleEntity>,
    val blacklistRules: List<AppRuleEntity>,
    val processRuleNotifications: Boolean,
)
