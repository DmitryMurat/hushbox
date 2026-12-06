package com.hushbox.app.notification

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.local.NotificationWithFeatures

/**
 * Уведомления, которые Android скрыл от слушателя (Ranking.hasSensitiveContent или заглушка
 * «Sensitive notification content hidden»), не попадают на вкладки «Сегодня», если пакет
 * уже есть в белом или чёрном списке. Текст заглушки бесполезен. Если правило или рейтинг
 * само уведомление фильтрует, шторка снимается обычным путём — вернуть её можно кнопкой.
 *
 * Достаточно любого включённого правила на пакет: текстовое условие по заглушке не проверить,
 * канал тоже не важен — пользователь уже отнёс само приложение к списку.
 */
internal fun excludeSensitiveListedFromToday(
    rows: List<NotificationWithFeatures>,
    whitelistRules: List<AppRuleEntity>,
    blacklistRules: List<AppRuleEntity>,
): List<NotificationWithFeatures> {
    val listedPackages = HashSet<String>()
    whitelistRules.collectEnabledPackages(listedPackages)
    blacklistRules.collectEnabledPackages(listedPackages)
    return rows.filter { row ->
        val notification = row.notification
        if (notification.isWhitelisted || notification.isBlacklisted) return@filter false
        if (notification.packageName in listedPackages &&
            isSensitiveHiddenFromListener(notification, row.features)
        ) {
            return@filter false
        }
        true
    }
}

internal fun isSensitiveHiddenFromListener(
    notification: NotificationEntity,
    features: NotificationFeatureEntity?,
): Boolean =
    features?.systemRedactedSensitive == true ||
        NotificationRedaction.isHidden(notification.title, notification.text)

private fun List<AppRuleEntity>.collectEnabledPackages(into: MutableSet<String>) {
    for (rule in this) {
        if (rule.enabled) into.add(rule.packageName)
    }
}
