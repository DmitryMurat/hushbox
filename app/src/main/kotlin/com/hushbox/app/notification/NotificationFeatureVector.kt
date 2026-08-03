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
    fun from(features: NotificationFeatureEntity, affinityScore: Double?): FeatureVector = FeatureVector(
        bias = 1.0,
        channelImportanceNorm = features.channelImportance?.let { it / 5.0 } ?: 0.5,
        categoryPrior = categoryPrior(features.appCategory),
        affinityNorm = affinityScore ?: 0.5,
    )
}
