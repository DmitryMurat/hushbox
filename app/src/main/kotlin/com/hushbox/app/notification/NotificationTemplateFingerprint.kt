package com.hushbox.app.notification

import java.security.MessageDigest
import java.util.Locale

/**
 * Отпечаток содержимого уведомления: нормализованный текст (цифры/суммы/UUID/email,
 * дни недели, месяцы и относительные даты на русском и английском схлопнуты) и стабильный хеш. Один и тот же
 * шаблон с разными номерами заказов или датами выдачи даёт один [templateId];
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

    /**
     * Дни недели, месяцы и относительные даты на русском (все падежи) и английском.
     * Границы через `\p{L}`, а не `\b`: в Java `\b` не считает кириллицу словом
     * и не матчит «воскресенья».
     */
    private val DATE_WORDS = Regex(
        """(?<!\p{L})(?:""" +
            listOf(
                "послезавтра",
                "позавчера",
                "сегодня",
                "завтра",
                "вчера",
                "понедельник(?:а|у|ом|е)?",
                "вторник(?:а|у|ом|е)?",
                "сред(?:а|ы|е|у|ою|ой)",
                "четверг(?:а|у|ом|е)?",
                "пятниц(?:а|ы|е|у|ею|ей)",
                "суббот(?:а|ы|е|у|ою|ой)",
                "воскресень(?:е|я|ю|ем|ём)",
                "январ(?:ь|я|ю|ем|ём|е)",
                "феврал(?:ь|я|ю|ем|ём|е)",
                "март(?:а|у|ом|е)?",
                "апрел(?:ь|я|ю|ем|ём|е)",
                "ма(?:й|я|ю|ем|ём|е)",
                "июн(?:ь|я|ю|ем|ём|е)",
                "июл(?:ь|я|ю|ем|ём|е)",
                "август(?:а|у|ом|е)?",
                "сентябр(?:ь|я|ю|ем|ём|е)",
                "октябр(?:ь|я|ю|ем|ём|е)",
                "ноябр(?:ь|я|ю|ем|ём|е)",
                "декабр(?:ь|я|ю|ем|ём|е)",
                "tomorrow",
                "yesterday",
                "today",
                "wednesday(?:['\u2019]s|s)?",
                "thursday(?:['\u2019]s|s)?",
                "saturday(?:['\u2019]s|s)?",
                "tuesday(?:['\u2019]s|s)?",
                "monday(?:['\u2019]s|s)?",
                "friday(?:['\u2019]s|s)?",
                "sunday(?:['\u2019]s|s)?",
                "september",
                "november",
                "december",
                "january",
                "february",
                "october",
                "august",
                "march",
                "april",
                "june",
                "july",
                "thurs",
                "tues",
                "thur",
                "sept",
                "jan",
                "feb",
                "mar",
                "apr",
                "jun",
                "jul",
                "aug",
                "sep",
                "oct",
                "nov",
                "dec",
                "mon",
                "tue",
                "wed",
                "thu",
                "fri",
                "sat",
                "sun",
                "may",
            ).joinToString("|") +
            """)(?!\p{L})""",
    )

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
        t = DATE_WORDS.replace(t, "#")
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
