package com.hushbox.app.data.local

/**
 * Сколько уведомлений пары пакет+канал лежит в истории и сколько среди них различных
 * [NotificationFeatureEntity.templateId] — вход для
 * [com.hushbox.app.notification.ContentTemplatePolicy.isHighEntropy].
 */
data class TemplateUniquenessCounts(
    val total: Int,
    val distinctTemplates: Int,
)
