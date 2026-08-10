package com.hushbox.app.notification

import android.app.Notification
import android.app.PendingIntent
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

internal data class CachedNotificationActions(
    val contentIntent: PendingIntent?,
    /** Только actions без RemoteInput (Reply-actions сознательно не поддерживаются, см. PLAN.md) —
     *  отфильтровано ещё на входе в [put], чтобы кэш не таскал данные, которыми некому пользоваться. */
    val actions: List<Notification.Action>,
    val postedAt: Long,
)

/**
 * PendingIntent — Binder-токен, которым владеет system_server, а не наш процесс: Room/SQLite
 * не умеет его сериализовать, а после перезапуска процесса Hushbox (обычное дело в фоне —
 * сервис не foreground) кэш неизбежно теряется целиком. Это осознанная граница возможностей
 * кнопки "Открыть" на карточке, а не забытый случай.
 *
 * Запись не чистится в onNotificationRemoved — именно это даёт кнопке смысл: пользователь
 * может смахнуть уведомление и позже вернуться к его действию в Hushbox, пока процесс жив.
 * Вместо этого чистим по возрасту (см. [purgeOlderThan]) — то же окно "свежести" в 24 часа,
 * что и у вкладки "Уведомления" (RECENT_WINDOW_MS в NotificationFeedViewModel).
 */
@Singleton
class NotificationActionCache @Inject constructor() {
    private val entries = ConcurrentHashMap<String, CachedNotificationActions>()

    fun put(key: String, contentIntent: PendingIntent?, actions: List<Notification.Action>, postedAt: Long) {
        entries[key] = CachedNotificationActions(contentIntent, actions.filter { it.remoteInputs.isNullOrEmpty() }, postedAt)
    }

    fun contentIntent(key: String): PendingIntent? = entries[key]?.contentIntent

    fun actions(key: String): List<Notification.Action> = entries[key]?.actions ?: emptyList()

    fun purgeOlderThan(cutoffMillis: Long) {
        entries.values.removeIf { it.postedAt < cutoffMillis }
    }

    companion object {
        const val TTL_MILLIS = 24 * 60 * 60 * 1000L
    }
}
