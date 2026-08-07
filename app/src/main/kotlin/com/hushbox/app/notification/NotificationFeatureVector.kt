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

/** Сколько смахиваний конкретного приложения нужно накопить, прежде чем шумная категория
 *  (соцсети/игры/медиа/новости, см. [categoryPrior]) начнёт понижать его приоритет. До этого
 *  порога новое приложение получает нейтральный приор — первое же уведомление не должно
 *  сразу прятаться в "Общие" только из-за декларированной категории. */
private const val MIN_DISMISSALS_FOR_NEGATIVE_CATEGORY_PRIOR = 2

object NotificationFeatureVector {
    fun from(features: NotificationFeatureEntity, opens: Int = 0, dismissals: Int = 0): FeatureVector {
        val rawCategoryPrior = categoryPrior(features.appCategory)
        val gatedCategoryPrior = if (rawCategoryPrior < 0.0 && dismissals < MIN_DISMISSALS_FOR_NEGATIVE_CATEGORY_PRIOR) {
            0.0
        } else {
            rawCategoryPrior
        }
        return FeatureVector(
            bias = 1.0,
            channelImportanceNorm = features.channelImportance?.let { it / 5.0 } ?: 0.5,
            categoryPrior = gatedCategoryPrior,
            affinityNorm = AffinitySmoothing.smoothedScore(opens, dismissals),
        )
    }
}
