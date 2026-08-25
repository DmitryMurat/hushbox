package com.hushbox.app.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.updateAll
import com.hushbox.app.di.NotificationServiceEntryPoint
import com.hushbox.app.widget.HiddenCountWidget
import com.hushbox.app.widget.HushboxSummaryWidget
import kotlinx.coroutines.launch

/**
 * Единственный способ пересчитать сводку "Скрытых" за сегодня — новая эмиссия Flow в
 * [HushboxStatusNotifier.start] (приход/удаление уведомления, смена настроек). Если после
 * полуночи долго не было ни одного такого события, сводка в шторке и число на виджете остаются
 * посчитанными по вчерашней границе суток. ACTION_DATE_CHANGED (естественная смена дня) и
 * ACTION_TIME_CHANGED (ручной перевод часов пользователем, в т.ч. через 23:59 → 00:00 при
 * тестировании) — единственные implicit-broadcast'ы, которые система всё ещё доставляет
 * manifest-декларированному ресиверу в фоне без runtime-регистрации (в отличие от
 * ACTION_TIME_TICK).
 *
 * Виджет и статус-уведомление обновляются здесь же напрямую (push, в рамках окна [goAsync]).
 * Экран «Сегодня» (шторка) построен поверх Room Flow ([NotificationRepository.observeToday]),
 * который Room переисполняет только по записи в таблицу notifications, а не по смене системной
 * даты — поэтому для него [DateChangeSignal.notifyDateChanged] эмитит тот же факт смены дня
 * отдельным (pull) каналом, на который подписывается [com.hushbox.app.ui.NotificationFeedViewModel]
 * и другие today-зависимые ViewModel.
 */
class DateChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val entryPoint = NotificationServiceEntryPoint.resolve(context)
        entryPoint.dateChangeSignal().notifyDateChanged()
        val pendingResult = goAsync()
        entryPoint.applicationScope().launch {
            try {
                // refresh() сама запускает обновление виджета тем же fire-and-forget способом,
                // что и обычный поток уведомлений (см. HushboxStatusNotifier.updateNotification) —
                // здесь дожидаемся его явно, чтобы pendingResult.finish() не завершил окно
                // goAsync() раньше, чем виджет реально перерисуется.
                entryPoint.statusNotifier().refresh()
                HiddenCountWidget().updateAll(context)
                HushboxSummaryWidget().updateAll(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
