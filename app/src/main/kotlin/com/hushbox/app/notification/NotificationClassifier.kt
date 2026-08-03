package com.hushbox.app.notification

import android.app.NotificationManager
import android.content.pm.ApplicationInfo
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

        return when (features.appCategory) {
            ApplicationInfo.CATEGORY_SOCIAL,
            ApplicationInfo.CATEGORY_GAME,
            ApplicationInfo.CATEGORY_AUDIO,
            ApplicationInfo.CATEGORY_VIDEO,
            ApplicationInfo.CATEGORY_IMAGE,
            ApplicationInfo.CATEGORY_NEWS,
            -> Priority.LOW

            ApplicationInfo.CATEGORY_PRODUCTIVITY,
            ApplicationInfo.CATEGORY_MAPS,
            ApplicationInfo.CATEGORY_ACCESSIBILITY,
            -> Priority.IMPORTANT

            else -> Priority.IMPORTANT // CATEGORY_UNDEFINED/null — нейтральный дефолт, лучше false positive, чем скрыть важное
        }
    }
}
