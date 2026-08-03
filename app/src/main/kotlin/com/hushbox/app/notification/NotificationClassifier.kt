package com.hushbox.app.notification

import android.app.NotificationManager
import com.hushbox.app.data.local.NotificationFeatureEntity

/**
 * Rule-based приоритет по `category`/`channelImportance`/`keyword`. Пересчитывается на чтении,
 * не персистится — правила можно менять и переприменять к старой истории без миграций.
 * `app_affinity` (Фаза 2, задел) сознательно не подмешивается: использование в решении
 * о приоритете — задача Фазы 3.
 */
object NotificationClassifier {

    fun classify(features: NotificationFeatureEntity): Priority {
        if (features.hasSensitiveKeyword) return Priority.CRITICAL

        features.channelImportance?.let { importance ->
            return when {
                importance >= NotificationManager.IMPORTANCE_DEFAULT -> Priority.IMPORTANT
                else -> Priority.LOW
            }
        }

        return when {
            categoryPrior(features.appCategory) < 0.0 -> Priority.LOW
            else -> Priority.IMPORTANT // включая нейтральный приор (0.0) — лучше false positive, чем скрыть важное
        }
    }
}
