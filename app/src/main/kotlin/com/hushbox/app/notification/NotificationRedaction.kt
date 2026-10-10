package com.hushbox.app.notification

import android.content.res.Resources

/**
 * Начиная с Android 15 (targetSdk 35+) система подменяет EXTRA_TITLE/EXTRA_TEXT уведомлений,
 * которые классификатор Android System Intelligence счёл содержащими чувствительные данные
 * (в первую очередь одноразовые коды из SMS), плейсхолдером — ещё до доставки в
 * NotificationListenerService. RECEIVE_SENSITIVE_NOTIFICATIONS для получения оригинала недоступен
 * сторонним приложениям (protectionLevel signature|role), поэтому реального текста тут не достать.
 *
 * Основной признак — [rankingHasSensitiveContent] (флаг ranking, не текст). Здесь запасной
 * путь: живая системная строка `redacted_notification_message` (локаль и формулировка ОС),
 * плюс исходный английский маркер на случай, если ресурс недоступен.
 */
object NotificationRedaction {

    private const val HIDDEN_MARKER = "Sensitive notification content hidden"
    private const val SYSTEM_PLACEHOLDER_NAME = "redacted_notification_message"

    fun isHidden(title: String?, text: String?): Boolean {
        val markers = markers()
        return title.matchesAny(markers) || text.matchesAny(markers)
    }

    private fun markers(): List<String> {
        val fromSystem = systemPlaceholder()
        return if (fromSystem.isNullOrBlank() || fromSystem.equals(HIDDEN_MARKER, ignoreCase = true)) {
            listOf(HIDDEN_MARKER)
        } else {
            listOf(HIDDEN_MARKER, fromSystem)
        }
    }

    private fun systemPlaceholder(): String? = runCatching {
        val resources = Resources.getSystem()
        val id = resources.getIdentifier(SYSTEM_PLACEHOLDER_NAME, "string", "android")
        if (id == 0) null else resources.getString(id)
    }.getOrNull()

    private fun String?.matchesAny(markers: List<String>): Boolean {
        if (this == null) return false
        val trimmed = trim()
        return markers.any { trimmed.equals(it, ignoreCase = true) }
    }
}
