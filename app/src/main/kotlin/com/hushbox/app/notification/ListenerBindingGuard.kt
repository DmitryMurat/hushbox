package com.hushbox.app.notification

/**
 * Android 15 (HyperOS на Xiaomi в том числе) бросает это исключение, если биндинг
 * [android.service.notification.NotificationListenerService] уже снят, а процесс ещё
 * вызывает cancel/snooze/activeNotifications. Гонка со шторкой, не сбой приложения:
 * в Crashlytics её не пишем.
 *
 * Не путать с [RuntimeException] «Could not read bitmap blob» при getActiveNotifications
 * на Android 8.1: там биндинг жив, просто битый Icon — rebind не нужен.
 */
internal fun isUnknownNotificationListener(error: Throwable): Boolean =
    error is SecurityException &&
        error.message?.contains("unknown notification listener") == true

/**
 * Как часто звать requestRebind после обрыва. HyperOS снимает listener и сам его
 * не поднимает; без лимита пара disconnect/rebind крутится без остановки.
 */
internal class ListenerRebindGate(
    private val minIntervalMs: Long = LISTENER_REBIND_MIN_INTERVAL_MS,
    private val maxPerWindow: Int = LISTENER_REBIND_MAX_PER_WINDOW,
    private val windowMs: Long = LISTENER_REBIND_WINDOW_MS,
) {
    private var lastAllowedElapsedMs = Long.MIN_VALUE
    private val attempts = ArrayDeque<Long>()

    fun allow(nowElapsedMs: Long): Boolean {
        while (attempts.isNotEmpty() && nowElapsedMs - attempts.first() >= windowMs) {
            attempts.removeFirst()
        }
        if (attempts.size >= maxPerWindow) return false
        if (
            lastAllowedElapsedMs != Long.MIN_VALUE &&
            nowElapsedMs - lastAllowedElapsedMs < minIntervalMs
        ) {
            return false
        }
        lastAllowedElapsedMs = nowElapsedMs
        attempts.addLast(nowElapsedMs)
        return true
    }
}

/** Пауза после unbind: немедленный requestRebind HyperOS часто игнорирует. */
internal const val LISTENER_REBIND_DELAY_MS = 1_000L

internal const val LISTENER_REBIND_MIN_INTERVAL_MS = 1_000L
internal const val LISTENER_REBIND_MAX_PER_WINDOW = 5
internal const val LISTENER_REBIND_WINDOW_MS = 60_000L
