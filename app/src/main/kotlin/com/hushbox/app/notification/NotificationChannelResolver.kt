package com.hushbox.app.notification

import android.app.NotificationChannel
import android.os.Build
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import java.lang.reflect.Method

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

/** Один getRanking на binder-peek: sensitive + importance канала. */
internal data class RankingPeekFacts(
    val hasSensitiveContent: Boolean,
    val channelImportance: Int?,
)

internal fun rankingPeekFacts(rankingMap: RankingMap, key: String): RankingPeekFacts {
    val ranking = Ranking()
    if (!rankingMap.getRanking(key, ranking)) {
        return RankingPeekFacts(hasSensitiveContent = false, channelImportance = null)
    }
    val importance = ranking.channel?.importance
    return RankingPeekFacts(
        hasSensitiveContent = rankingHasSensitiveContent(ranking),
        channelImportance = importance,
    )
}

/**
 * Технический признак редакции Android 15+: система сочла уведомление чувствительным
 * (обычно OTP) и подменила title/text заглушкой ещё до слушателя.
 * [Ranking.hasSensitiveContent] — @SystemApi, в публичном SDK метода нет, но флаг
 * приходит в ranking и обычному слушателю. Читаем его рефлексией; если скрытый API
 * недоступен, вызывающий код сверяет текст с системной строкой-заглушкой.
 */
internal fun rankingHasSensitiveContent(rankingMap: RankingMap, key: String): Boolean {
    val ranking = Ranking()
    if (!rankingMap.getRanking(key, ranking)) return false
    return rankingHasSensitiveContent(ranking)
}

private fun rankingHasSensitiveContent(ranking: Ranking): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return false
    val method = sensitiveContentMethod ?: return false
    return runCatching { method.invoke(ranking) as? Boolean ?: false }.getOrDefault(false)
}

private val sensitiveContentMethod: Method? = runCatching {
    Ranking::class.java.getMethod("hasSensitiveContent")
}.getOrNull()
