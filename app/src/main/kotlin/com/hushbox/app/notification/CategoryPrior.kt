package com.hushbox.app.notification

import android.content.pm.ApplicationInfo

/**
 * Грубый приор важности по декларированной категории приложения: `-1.0` — категории,
 * которые обычно шум (соцсети/игры/медиа/новости), `1.0` — обычно важные (продуктивность/карты),
 * `0.0` — нейтрально (включая `CATEGORY_UNDEFINED`/неизвестно). Общий для rule-based
 * [NotificationClassifier] и признакового вектора [NotificationFeatureVector] — единственное
 * место, где определены эти бакеты.
 */
fun categoryPrior(appCategory: Int?): Double = when (appCategory) {
    ApplicationInfo.CATEGORY_SOCIAL,
    ApplicationInfo.CATEGORY_GAME,
    ApplicationInfo.CATEGORY_AUDIO,
    ApplicationInfo.CATEGORY_VIDEO,
    ApplicationInfo.CATEGORY_IMAGE,
    ApplicationInfo.CATEGORY_NEWS,
    -> -1.0

    ApplicationInfo.CATEGORY_PRODUCTIVITY,
    ApplicationInfo.CATEGORY_MAPS,
    ApplicationInfo.CATEGORY_ACCESSIBILITY,
    -> 1.0

    else -> 0.0 // CATEGORY_UNDEFINED/null — нейтрально
}
