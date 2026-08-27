package com.hushbox.app.notification

import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.NotificationRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Записывает системное событие уведомления (открыто/смахнуто/...) по его ключу и, если событие
 * несёт сигнал о намерении пользователя (OPENED/DISMISSED), обучает на нём классификатор —
 * комбинирует [NotificationRepository.recordEventForKey] (чистый CRUD) и
 * [ClassifierFeedbackUseCase.applyForEvent] как оркестратор уровнем выше обоих.
 *
 * Раньше это делал сам [NotificationRepositoryImpl][com.hushbox.app.data.repository.NotificationRepositoryImpl]
 * изнутри `recordEventForKey`, инжектируя [ClassifierFeedbackUseCase] — но `ClassifierFeedbackUseCase`
 * сам должен инжектировать [NotificationRepository] (чтобы не ходить в БД в обход репозитория), а
 * это дало бы `NotificationRepositoryImpl -> ClassifierFeedbackUseCase -> NotificationRepository` —
 * цикл зависимостей Dagger. Вынос сюда, в отдельный класс, который не является зависимостью ни
 * одного из двух, разрывает цикл без Dagger-трюков вроде `Lazy`/`Provider`.
 *
 * Единственный вызывающий — [HushboxNotificationListenerService.onNotificationRemoved].
 */
@Singleton
class NotificationEventRecorder @Inject constructor(
    private val repository: NotificationRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    private val classifierFeedback: ClassifierFeedbackUseCase,
) {
    suspend fun recordEventForKey(notificationKey: String, eventType: NotificationEventType, timestamp: Long, reasonCode: Int? = null) {
        val recorded = repository.recordEventForKey(notificationKey, eventType, timestamp, reasonCode) ?: return
        // Не-обучающие события (POSTED, REMOVED, timeout, REASON_LISTENER_CANCEL) — самый частый
        // путь снятия уведомления; для них getFeatures/applyForEvent всё равно ничего не делают.
        if (!isClassifierTrainingEvent(eventType)) return
        val features = classifierDataRepository.getFeatures(recorded.notificationId)
        classifierFeedback.applyForEvent(recorded.notificationId, recorded.packageName, features, eventType, timestamp)
    }
}
