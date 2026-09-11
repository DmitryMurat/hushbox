package com.hushbox.app.notification

/**
 * Ключ отправителя SMS для [com.hushbox.app.data.local.SenderAffinityEntity] и T2-политики шаблонов.
 * Берётся из title уведомления как есть после trim — без lowercasing, чтобы не склеивать разные
 * брендовые ID. Пустой/whitespace title (и redacted без publicVersion) → null: слой sender не учим.
 */
object SmsSenderKey {
    fun fromTitle(title: String?): String? {
        val trimmed = title?.trim().orEmpty()
        return trimmed.ifEmpty { null }
    }
}
