package com.hushbox.app.notification

import android.app.PendingIntent
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

internal data class CachedNotificationActions(
    val contentIntent: PendingIntent?,
    val postedAt: Long,
)

/**
 * PendingIntent — Binder-токен, которым владеет system_server, а не наш процесс: Room/SQLite
 * не умеет его сериализовать, а после перезапуска процесса Hushbox (обычное дело в фоне —
 * сервис не foreground) кэш неизбежно теряется целиком. Это осознанная граница возможностей
 * пункта меню "Открыть приложение" (пытается точное действие исходного уведомления перед
 * generic-запуском), а не забытый случай.
 *
 * Запись не чистится в onNotificationRemoved — именно это даёт пункту меню смысл: пользователь
 * может смахнуть уведомление и позже вернуться к его действию в Hushbox, пока процесс жив.
 * Вместо этого чистим по возрасту (см. [purgeOlderThan]) — то же окно "свежести" в 24 часа,
 * что и у вкладки "Уведомления" (RECENT_WINDOW_MS в NotificationFeedViewModel).
 */
@Singleton
class NotificationActionCache @Inject constructor() {
    private val entries = ConcurrentHashMap<String, CachedNotificationActions>()

    fun put(key: String, contentIntent: PendingIntent?, postedAt: Long) {
        entries[key] = CachedNotificationActions(contentIntent, postedAt)
    }

    fun contentIntent(key: String): PendingIntent? = entries[key]?.contentIntent

    fun purgeOlderThan(cutoffMillis: Long) {
        entries.values.removeIf { it.postedAt < cutoffMillis }
    }

    companion object {
        const val TTL_MILLIS = 24 * 60 * 60 * 1000L
    }
}
