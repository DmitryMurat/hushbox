package com.hushbox.app.notification

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Единый источник события "сменились календарные сутки" — эмитит [DateChangeReceiver] по
 * полуночному будильнику, ACTION_DATE_CHANGED/ACTION_TIME_CHANGED/ACTION_TIMEZONE_CHANGED
 * и явному sendBroadcast из живого процесса. Все today-зависимые Flow (например
 * [com.hushbox.app.ui.NotificationFeedViewModel.notifications], построенный поверх
 * [com.hushbox.app.data.repository.NotificationRepository.observeToday]) подписываются на
 * [events] и переисполняют свой запрос, а не полагаются на Room InvalidationTracker: тот
 * переэмитит Flow только при записи в таблицу notifications, а не при смене системной даты —
 * поэтому без этого сигнала кэш StateFlow (SharingStarted.WhileSubscribed) мог бы остаться на
 * границе вчерашнего дня, пока не случится любая реальная вставка/изменение в БД.
 *
 * extraBufferCapacity = 1 вместо conflate — на случай, если сигнал придёт до того, как подписчик
 * (например ViewModel, ещё не созданный в момент broadcast) успеет подписаться: событие не
 * теряется, а доставляется как только появится первый коллектор.
 */
@Singleton
class DateChangeSignal @Inject constructor() {
    private val _events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val events: SharedFlow<Unit> = _events.asSharedFlow()

    fun notifyDateChanged() {
        _events.tryEmit(Unit)
    }
}
