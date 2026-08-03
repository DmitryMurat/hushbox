package com.hushbox.app.notification

import com.hushbox.app.data.local.ClassifierWeightsEntity
import kotlin.math.abs

data class FeatureContribution(val label: String, val contribution: Double)

/**
 * «Почему это важно»: линейная модель делает объяснимость тривиальной — вклад каждого
 * признака в скор это просто `weight * featureValue`, без отдельного UX-механизма поверх
 * непрозрачной модели. `bias` не включается — это константа, а не наблюдаемый сигнал,
 * который можно объяснить пользователю.
 */
object Explainability {

    fun explain(vector: FeatureVector, weights: ClassifierWeightsEntity): List<FeatureContribution> =
        listOf(
            FeatureContribution("важность канала у приложения", weights.wChannelImportance * vector.channelImportanceNorm),
            FeatureContribution("категория приложения", weights.wCategoryPrior * vector.categoryPrior),
            FeatureContribution("ваша обычная реакция на уведомления этого приложения", weights.wAffinity * vector.affinityNorm),
        ).sortedByDescending { abs(it.contribution) }

    fun topReasons(vector: FeatureVector, weights: ClassifierWeightsEntity, limit: Int = 2): List<String> =
        explain(vector, weights).take(limit).map { contribution ->
            val direction = if (contribution.contribution >= 0) "важно" else "неважно"
            "${contribution.label} → $direction"
        }
}
