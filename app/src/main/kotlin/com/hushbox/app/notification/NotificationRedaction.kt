package com.hushbox.app.notification

/**
 * Начиная с Android 15 (targetSdk 35+) система подменяет EXTRA_TITLE/EXTRA_TEXT уведомлений,
 * которые классификатор Android System Intelligence счёл содержащими чувствительные данные
 * (в первую очередь одноразовые коды из SMS), этой плейсхолдер-строкой — ещё до доставки в
 * NotificationListenerService. RECEIVE_SENSITIVE_NOTIFICATIONS для получения оригинала недоступен
 * сторонним приложениям (protectionLevel signature|role), поэтому реального текста тут не достать.
 */
object NotificationRedaction {

    private const val HIDDEN_MARKER = "Sensitive notification content hidden"

    fun isHidden(title: String?, text: String?): Boolean =
        title.equalsMarker() || text.equalsMarker()

    private fun String?.equalsMarker(): Boolean =
        this != null && this.trim().equals(HIDDEN_MARKER, ignoreCase = true)
}
