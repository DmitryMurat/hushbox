package com.hushbox.app.notification

/** Сводка для виджета «Цифровой детокс» (1x4) — см. [HushboxStatusNotifier.widgetSummary].
 *  [changeVsYesterdayPercent], [isNoisyDay] и [calmStreakDays] — `null`, пока в истории
 *  пользователя недостаточно дней для осмысленного сравнения: виджет в этом случае показывает
 *  нейтральное состояние. */
data class WidgetSummary(
    val hiddenToday: Int,
    val timeSavedMs: Long,
    val changeVsYesterdayPercent: Int?,
    val isNoisyDay: Boolean?,
    val calmStreakDays: Int?,
    val hasUnreadToday: Boolean,
) {
    companion object {
        /** Заглушка, пока native SQLCipher недоступен — виджет остаётся кликабельным и открывает приложение. */
        val UNAVAILABLE = WidgetSummary(
            hiddenToday = 0,
            timeSavedMs = 0L,
            changeVsYesterdayPercent = null,
            isNoisyDay = null,
            calmStreakDays = null,
            hasUnreadToday = false,
        )
    }
}
