package com.hushbox.app.notification

/** Что сделать со шторкой обычного (смахиваемого) уведомления. */
enum class ShadeAction {
    /** Оставить в шторке. */
    LEAVE,

    /** Снять сразу: чёрный список или тихий режим. */
    CANCEL,

    /** Усыпить на [RATING_SNOOZE_DURATION_MS]: рейтинг уже дал «Скрытые», и этот шаблон или канал уже смахивали. */
    SNOOZE,
}

/**
 * Двое суток, на которые рейтинговое скрытие уходит из шторки.
 * Дольше календарных суток, чтобы уведомление не всплыло раньше полуночного снятия.
 */
internal const val RATING_SNOOZE_DURATION_MS = 2L * 24 * 60 * 60 * 1000

/**
 * Обычное уведомление прячем только после смахивания пользователя, как [ongoingLearnedHide].
 * [userDismissals] — смахивания этого шаблона или канала, что больше. Чёрный список и тихий
 * режим этим порогом не удерживаем — их снимаем сразу.
 */
internal fun ratingShadeAction(
    modelPriority: Priority,
    isBlacklisted: Boolean,
    quietModeMuted: Boolean,
    userDismissals: Double,
): ShadeAction {
    if (isBlacklisted || quietModeMuted) return ShadeAction.CANCEL
    if (modelPriority != Priority.LOW) return ShadeAction.LEAVE
    return if (userDismissals > 0.0) ShadeAction.SNOOZE else ShadeAction.LEAVE
}

/**
 * Пока шторку не трогаем, карточку пишем во «Важные», даже если сырой скор ниже порога.
 * Скор при этом не затирается — его хранит вызывающая сторона отдельно.
 */
internal fun storedPriorityForShade(modelPriority: Priority, action: ShadeAction): Priority =
    if (action == ShadeAction.LEAVE && modelPriority == Priority.LOW) Priority.IMPORTANT else modelPriority

/**
 * Вкладка читает снимок [storedPriorityForShade], а не сырой скор.
 * Первое ещё видимое LOW/MIN остаётся во «Важных»; коррекция и правило уже сидят в [scorePriority].
 * Если уведомление усыплено рейтингом ([ratingSnoozed]), оно уже скрыто из шторки и не может
 * считаться «ещё видимым» даже при устаревшем снимке [classifiedPriority].
 */
internal fun listPriorityForShade(
    scorePriority: Priority,
    correctedPriority: Priority?,
    rulePriority: Priority?,
    classifiedPriority: Priority?,
    ratingSnoozed: Boolean = false,
): Priority {
    if (scorePriority != Priority.LOW) return scorePriority
    if (correctedPriority != null || rulePriority != null) return scorePriority
    if (ratingSnoozed) return Priority.LOW
    if (classifiedPriority == Priority.IMPORTANT) return Priority.IMPORTANT
    return scorePriority
}
