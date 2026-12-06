package com.hushbox.app.notification

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Мост UI -> HushboxNotificationListenerService: UI-слой не имеет доступа к
 * NotificationListenerService.cancelNotification (системный биндинг, а не Hilt-граф), поэтому
 * запрашивает отмену уже показанного системного уведомления через этот SharedFlow, а сервис
 * его слушает и вызывает cancelNotification сам — тот же паттерн, что и ProcessingStateStore.
 *
 * `onBufferOverflow = DROP_OLDEST` + буфер на 64: `tryEmit` теперь никогда не возвращает `false`
 * (раньше при полном буфере на 16 запрос молча терялся — уведомление оставалось в системной
 * шторке, хотя в Hushbox уже «Скрытое»). `requestCancel` вызывается только пользовательскими
 * действиями с карточкой, так что реально 64 не набирается; если гипотетически набралось —
 * теряется самый старый запрос, а не самый свежий.
 */
@Singleton
class NotificationCancellationBus @Inject constructor() {
    private val _cancellations = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val cancellations: SharedFlow<String> = _cancellations.asSharedFlow()

    private val _unsnoozes = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Вернуть в шторку постоянный статус, который Hushbox усыпил через [android.service.notification.NotificationListenerService.snoozeNotification]. */
    val unsnoozes: SharedFlow<String> = _unsnoozes.asSharedFlow()

    fun requestCancel(notificationKey: String) {
        _cancellations.tryEmit(notificationKey)
    }

    fun requestUnsnooze(notificationKey: String) {
        _unsnoozes.tryEmit(notificationKey)
    }

    private val _ratingSnoozes = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Снова усыпить рейтинговое скрытие (отмена «Вернуть»). */
    val ratingSnoozes: SharedFlow<String> = _ratingSnoozes.asSharedFlow()

    fun requestRatingSnooze(notificationKey: String) {
        _ratingSnoozes.tryEmit(notificationKey)
    }
}
