package com.hushbox.app.notification

import java.security.MessageDigest
import java.util.Locale

/**
 * Отпечаток содержимого уведомления: нормализованный текст (цифры/суммы/UUID/email схлопнуты)
 * и стабильный хеш. Один и тот же шаблон с разными номерами заказов даёт один [templateId];
 * уникальные тексты (чат, разовая рассылка) — разные. Используется как ключ третьего уровня
 * персонализации (пакет → канал → шаблон), см. [com.hushbox.app.data.local.ContentAffinityEntity].
 */
data class TemplateFingerprint(
    val templateId: String,
    val preview: String,
)

object NotificationTemplateFingerprint {
    const val PREVIEW_MAX_LENGTH = 80

    /** Длина hex SHA-256, которую храним как ключ — 128 бит, коллизии на одном устройстве несущественны. */
    const val TEMPLATE_ID_HEX_LENGTH = 32

    private val EMAIL = Regex("[\\w.+-]+@[\\w.-]+\\.[a-z]{2,}")
    private val UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val DIGITS = Regex("\\d+")
    private val HASH_RUN = Regex("#(?:[\\p{Punct}\\s]*#)+")
    private val WHITESPACE = Regex("\\s+")

    fun from(title: String?, text: String?): TemplateFingerprint {
        val normalized = normalize(title, text)
        return TemplateFingerprint(
            templateId = hash(normalized),
            preview = normalized.take(PREVIEW_MAX_LENGTH),
        )
    }

    fun normalize(title: String?, text: String?): String {
        val combined = listOfNotNull(title, text).joinToString(" ")
        if (combined.isBlank()) return ""
        var t = combined.lowercase(Locale.ROOT)
        t = EMAIL.replace(t, "#")
        t = UUID.replace(t, "#")
        t = DIGITS.replace(t, "#")
        t = HASH_RUN.replace(t, "#")
        return WHITESPACE.replace(t, " ").trim()
    }

    private fun hash(normalized: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }.take(TEMPLATE_ID_HEX_LENGTH)
    }
}
