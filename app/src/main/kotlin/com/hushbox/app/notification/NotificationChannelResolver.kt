package com.hushbox.app.notification

import android.app.NotificationChannel
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap

/**
 * Извлекает [NotificationChannel] уведомления через `RankingMap.getRanking(key).channel` —
 * единственный доступ к чужому каналу, доступный обычному (непривилегированному) notification
 * listener.
 *
 * **Важно:** `NotificationListenerService.getNotificationChannels(pkg, user)` требует
 * привилегированного доступа (companion device / системное приложение) и бросает
 * `SecurityException("... does not have access")` для обычных листенеров — это выяснилось
 * крашем на реальном устройстве (Robolectric эту проверку не эмулирует и не поймал бы её).
 * `Ranking.getChannel()`, в отличие от этого, — официально документированный способ узнать канал
 * конкретного уведомления без лишних привилегий.
 */
fun resolveChannel(rankingMap: RankingMap, key: String): NotificationChannel? {
    val ranking = Ranking()
    return if (rankingMap.getRanking(key, ranking)) ranking.channel else null
}
