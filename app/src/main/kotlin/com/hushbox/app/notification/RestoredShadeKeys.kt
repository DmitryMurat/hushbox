package com.hushbox.app.notification

import java.util.concurrent.ConcurrentHashMap

/** Текст, с которым уведомление вернули в шторку. Сравнение по title и text. */
internal data class RestoredShadeText(val title: String?, val text: String?)

/**
 * Ключи, которые пользователь вернул из рейтингового snooze.
 * Повторный [android.service.notification.NotificationListenerService.onNotificationPosted]
 * после unsnooze приходит в канал, уже закэшированный как SNOOZE, и без этого набора
 * шторка тут же усыпляет уведомление снова.
 * Другой текст того же ключа защиту снимает: это уже новое сообщение.
 */
internal class RestoredShadeKeys {
    private val contentByKey = ConcurrentHashMap<String, RestoredShadeText>()

    /** Явный unsnooze перекрывает то, что успела записать гидрация из базы. */
    fun remember(key: String, title: String?, text: String?) {
        contentByKey[key] = RestoredShadeText(title, text)
    }

    /** Старт процесса: не затирать ключ, который пользователь уже вернул в этом сеансе. */
    fun rememberIfAbsent(key: String, title: String?, text: String?) {
        contentByKey.putIfAbsent(key, RestoredShadeText(title, text))
    }

    fun forget(key: String) {
        contentByKey.remove(key)
    }

    fun contains(key: String): Boolean = contentByKey.containsKey(key)

    fun clear() {
        contentByKey.clear()
    }

    /**
     * Тот же текст — оставить в шторке. Ни один кандидат не совпал — снять защиту,
     * чтобы новый текст ключа снова прошёл рейтинг.
     * Удаление атомарное: гидрация или новый [remember] не теряются из-за старого сравнения.
     */
    fun keeps(key: String, candidates: List<Pair<String?, String?>>): Boolean {
        val expected = contentByKey[key] ?: return false
        if (candidates.any { it.first == expected.title && it.second == expected.text }) return true
        contentByKey.remove(key, expected)
        return false
    }
}

/** Ранний SNOOZE кэша канала не должен снова усыпить только что возвращённый ключ. */
internal fun shouldSkipCachedRatingSnooze(restoredKey: Boolean, cachedSnooze: Boolean): Boolean =
    restoredKey && cachedSnooze

/**
 * Возврат в шторку не должен заново пометить строку рейтинговым snooze
 * и не должен оставить её в «Скрытых»: модель по-прежнему LOW, но карточка уже важная.
 * Cancel (чёрный список, тихий режим) этим не трогаем.
 */
internal fun NotificationIngestionUseCase.Decision.leavingRestoredShade(): NotificationIngestionUseCase.Decision {
    if (shadeAction == ShadeAction.CANCEL) return this
    val unsnoozed = if (shadeAction == ShadeAction.SNOOZE) {
        copy(
            shadeAction = ShadeAction.LEAVE,
            shouldHide = false,
            ratingSnoozed = false,
            priority = Priority.IMPORTANT,
        )
    } else {
        this
    }
    return unsnoozed.copy(replacesHiddenRow = true)
}
