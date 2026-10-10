package com.hushbox.app.notification

import com.hushbox.app.data.local.NotificationFeatureEntity

/**
 * Чистая функция сборки признаков — не зависит от Android-классов, легко тестируется.
 * Вызывающий код (сервис) отвечает за извлечение сырых значений (category/channelImportance/
 * channelId через [AppCategoryResolver]/[resolveChannel]).
 */
object NotificationFeatureExtractor {
    fun extract(
        notificationId: Long,
        appCategory: Int?,
        channelId: String?,
        channelImportance: Int?,
        title: String?,
        text: String?,
        postedAt: Long,
        isCallOrAlarmCategory: Boolean = false,
        notificationCategory: String? = null,
        systemRedactedSensitive: Boolean = false,
    ): NotificationFeatureEntity {
        // Заглушка Android одинакова у всех скрытых уведомлений — отпечаток отравил бы content_affinity.
        val fingerprint = if (systemRedactedSensitive) {
            null
        } else {
            NotificationTemplateFingerprint.from(title, text)
        }
        return NotificationFeatureEntity(
            notificationId = notificationId,
            appCategory = appCategory,
            channelId = channelId,
            channelImportance = channelImportance,
            hasSensitiveKeyword = SensitiveKeywordMatcher.matches(title, text),
            hourOfDay = hourOfDay(postedAt),
            isCallOrAlarmCategory = isCallOrAlarmCategory,
            notificationCategory = notificationCategory,
            templateId = fingerprint?.templateId,
            templatePreview = fingerprint?.preview,
            systemRedactedSensitive = systemRedactedSensitive,
        )
    }
}
