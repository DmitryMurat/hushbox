package com.hushbox.app.notification

import com.hushbox.app.data.local.NotificationFeatureEntity

/**
 * Компактный вектор из 4 признаков для [OnlineLogisticRegression] — не one-hot по категориям
 * ([categoryPrior] уже сжимает их в один сигнал): данных на одном устройстве немного,
 * меньше параметров сходится быстрее и устойчивее к шуму на редких категориях.
 */
data class FeatureVector(
    val bias: Double,
    val channelImportanceNorm: Double,
    val categoryPrior: Double,
    val affinityNorm: Double,
)

object NotificationFeatureVector {
    /**
     * `channelImportance` (важность канала) и `appCategory` (категория приложения) — это
     * декларации самого приложения, их легко выставить так, чтобы обойти фильтрацию. Обеим даём
     * полное доверие только пока для пары приложение+канал нет реальной статистики (`confidence`
     * = 0 при opens=dismissals=0); по мере накопления open/dismiss [AffinitySmoothing.confidence]
     * растёт, и вклад деклараций в вектор плавно уступает место тому, что пользователь реально
     * делает с уведомлениями — см. [AffinitySmoothing].
     */
    fun from(features: NotificationFeatureEntity, opens: Double = 0.0, dismissals: Double = 0.0): FeatureVector {
        val confidence = AffinitySmoothing.confidence(opens, dismissals)
        val smoothedAffinity = AffinitySmoothing.smoothedScore(opens, dismissals)

        val declaredChannelImportanceNorm = features.channelImportance?.let { it / 5.0 } ?: 0.5
        val effectiveChannelImportanceNorm = declaredChannelImportanceNorm * (1 - confidence) + smoothedAffinity * confidence

        val rawCategoryPrior = categoryPrior(features.appCategory)
        val gatedCategoryPrior = if (rawCategoryPrior < 0.0) rawCategoryPrior * confidence else rawCategoryPrior

        return FeatureVector(
            bias = 1.0,
            channelImportanceNorm = effectiveChannelImportanceNorm,
            categoryPrior = gatedCategoryPrior,
            affinityNorm = smoothedAffinity,
        )
    }
}
