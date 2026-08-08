package com.hushbox.app.notification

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
 */
@Singleton
class NotificationCancellationBus @Inject constructor() {
    private val _cancellations = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val cancellations: SharedFlow<String> = _cancellations.asSharedFlow()

    fun requestCancel(notificationKey: String) {
        _cancellations.tryEmit(notificationKey)
    }
}
