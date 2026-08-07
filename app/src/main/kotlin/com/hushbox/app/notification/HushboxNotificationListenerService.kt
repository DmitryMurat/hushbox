package com.hushbox.app.notification

import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.repository.AppRuleRepository
import com.hushbox.app.data.repository.AppSettingsRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.di.NotificationServiceEntryPoint
import com.hushbox.app.di.TimeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class HushboxNotificationListenerService : NotificationListenerService() {

    private lateinit var repository: NotificationRepository
    private lateinit var criticalPackageRepository: CriticalPackageRepository
    private lateinit var appRuleRepository: AppRuleRepository
    private lateinit var appSettingsRepository: AppSettingsRepository
    private lateinit var applicationScope: CoroutineScope
    private lateinit var timeProvider: TimeProvider
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var statusNotifier: HushboxStatusNotifier

    override fun onCreate() {
        super.onCreate()
        val entryPoint = NotificationServiceEntryPoint.resolve(applicationContext)
        repository = entryPoint.notificationRepository()
        criticalPackageRepository = entryPoint.criticalPackageRepository()
        appRuleRepository = entryPoint.appRuleRepository()
        appSettingsRepository = entryPoint.appSettingsRepository()
        applicationScope = entryPoint.applicationScope()
        timeProvider = entryPoint.timeProvider()
        processingStateStore = entryPoint.processingStateStore()
        statusNotifier = entryPoint.statusNotifier()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        if (isOwnNotification(sbn.packageName, packageName)) return
        if (!processingStateStore.enabled.value) return
        val isUnhideableNotification = isUnhideable(sbn.notification.flags)
        // Недискардируемое уведомление стороннего (не системного) пакета — это постоянный статус
        // foreground-сервиса (VPN, плеер, навигация), а не уведомление о событии. Такое не может
        // обработать ни классификатор, ни cancelNotification() — пропускаем целиком, не сохраняя.
        if (isUnhideableNotification && !SystemPackageResolver.isSystemPackage(applicationContext, sbn.packageName)) return
        val isSystemNotification = isUnhideableNotification

        val extras = sbn.notification.extras
        var title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
        var text = extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()
        val channelId = sbn.notification.channelId

        // publicVersion — урезанная версия для экрана блокировки, а не обход sensitive-редактирования,
        // но иногда там остаётся хоть заголовок приложения/канала — подставляем как fallback, если есть.
        if (NotificationRedaction.isHidden(title, text)) {
            val publicExtras = sbn.notification.publicVersion?.extras
            val publicTitle = publicExtras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
            val publicText = publicExtras?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()
            if (!publicTitle.isNullOrBlank() && !NotificationRedaction.isHidden(publicTitle, null)) title = publicTitle
            if (!publicText.isNullOrBlank() && !NotificationRedaction.isHidden(null, publicText)) text = publicText
        }

        applicationScope.launch {
            val isCriticalPackage = criticalPackageRepository.isCriticalPackage(sbn.packageName)
            if (shouldSkipCriticalAppNotification(isCriticalPackage, processingStateStore.criticalAppsProcessingEnabled.value)) return@launch

            val matchesRule = appRuleRepository.matchesEnabledRule(sbn.packageName, channelId)
            if (shouldSkipWhitelistNotification(matchesRule, processingStateStore.whitelistProcessingEnabled.value)) return@launch

            val id = repository.upsert(
                NotificationEntity(
                    notificationKey = sbn.key,
                    packageName = sbn.packageName,
                    title = title,
                    text = text,
                    postedAt = sbn.postTime,
                    isSystem = isSystemNotification,
                ),
            )
            repository.recordEvent(
                NotificationEventEntity(
                    notificationId = id,
                    eventType = NotificationEventType.POSTED,
                    timestamp = sbn.postTime,
                ),
            )

            // Системные (isUnhideable) не классифицируем и не пытаемся скрыть — cancelNotification()
            // для них молча ничего не делает (см. isUnhideable), поэтому дальше в пайплайн не идём.
            if (isSystemNotification) return@launch

            val appCategory = AppCategoryResolver.resolve(applicationContext, sbn.packageName)
            val channelImportance = resolveChannel(rankingMap, sbn.key)?.importance
            val features = NotificationFeatureExtractor.extract(
                notificationId = id,
                appCategory = appCategory,
                channelId = channelId,
                channelImportance = channelImportance,
                title = title,
                text = text,
                postedAt = sbn.postTime,
            )
            repository.saveFeatures(features)

            val pinnedPriority = appSettingsRepository.getPinnedPriority(sbn.packageName)
            val weights = repository.getWeights()
            val affinity = repository.getAffinity(sbn.packageName, channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID)
            val decision = decidePostedNotification(features, weights, affinity, pinnedPriority, isCriticalPackage, matchesRule)
            repository.updateScore(id, decision.score)

            // Скрываем из системной шторки только "Общие" — оригинал остаётся доступен в самом
            // Hushbox (вкладка "Общие"). cancelNotification() здесь приходит в onNotificationRemoved
            // с REASON_LISTENER_CANCEL, а не REASON_CLICK/REASON_CANCEL, поэтому recordEventForKey
            // не интерпретирует это как implicit-дизлайк и не тренирует на этом SGD/affinity —
            // иначе автоскрытие само раскручивало бы понижение приоритета по кругу.
            if (decision.shouldHide) {
                cancelNotification(sbn.key)
            }
        }
    }

    override fun onNotificationRemoved(
        sbn: StatusBarNotification,
        rankingMap: RankingMap,
        reason: Int,
    ) {
        if (isOwnNotification(sbn.packageName, packageName)) {
            if (shouldRefreshOwnNotification(sbn.id, reason)) {
                applicationScope.launch { statusNotifier.refresh() }
            }
            return
        }

        applicationScope.launch {
            repository.recordEventForKey(
                notificationKey = sbn.key,
                eventType = removalReasonToEventType(reason),
                timestamp = timeProvider.nowMillis(),
                reasonCode = reason,
            )
        }
    }
}

/**
 * Без `reason` Android не даёт различить «пользователь открыл» (`REASON_CLICK`) и «пользователь
 * смахнул» (`REASON_CANCEL`) — а без этого различения implicit-обучение в Фазе 3 нереализуемо.
 * `REASON_GROUP_SUMMARY_CANCELED` приравнивается к `REASON_CANCEL` — сводное уведомление группы
 * система убирает по свайпу того же summary-элемента, это тот же пользовательский свайп, просто
 * применённый ко всей группе разом. Остальные reason-коды (приложение само убрало уведомление,
 * канал забанен и т.п.) не несут сигнала о намерении пользователя — пишем как раньше обобщённый
 * `REMOVED`.
 */
internal fun removalReasonToEventType(reason: Int): NotificationEventType = when (reason) {
    NotificationListenerService.REASON_CLICK -> NotificationEventType.OPENED
    NotificationListenerService.REASON_CANCEL,
    NotificationListenerService.REASON_GROUP_SUMMARY_CANCELED,
    -> NotificationEventType.DISMISSED
    else -> NotificationEventType.REMOVED
}

/** Человекочитаемое имя NotificationListenerService.REASON_* для экрана отладки. */
fun removalReasonName(reason: Int?): String? = when (reason) {
    null -> null
    NotificationListenerService.REASON_CLICK -> "REASON_CLICK"
    NotificationListenerService.REASON_CANCEL -> "REASON_CANCEL"
    NotificationListenerService.REASON_CANCEL_ALL -> "REASON_CANCEL_ALL"
    NotificationListenerService.REASON_ERROR -> "REASON_ERROR"
    NotificationListenerService.REASON_PACKAGE_CHANGED -> "REASON_PACKAGE_CHANGED"
    NotificationListenerService.REASON_USER_STOPPED -> "REASON_USER_STOPPED"
    NotificationListenerService.REASON_PACKAGE_BANNED -> "REASON_PACKAGE_BANNED"
    NotificationListenerService.REASON_APP_CANCEL -> "REASON_APP_CANCEL"
    NotificationListenerService.REASON_APP_CANCEL_ALL -> "REASON_APP_CANCEL_ALL"
    NotificationListenerService.REASON_LISTENER_CANCEL -> "REASON_LISTENER_CANCEL"
    NotificationListenerService.REASON_LISTENER_CANCEL_ALL -> "REASON_LISTENER_CANCEL_ALL"
    NotificationListenerService.REASON_GROUP_SUMMARY_CANCELED -> "REASON_GROUP_SUMMARY_CANCELED"
    NotificationListenerService.REASON_GROUP_OPTIMIZATION -> "REASON_GROUP_OPTIMIZATION"
    NotificationListenerService.REASON_PACKAGE_SUSPENDED -> "REASON_PACKAGE_SUSPENDED"
    NotificationListenerService.REASON_PROFILE_TURNED_OFF -> "REASON_PROFILE_TURNED_OFF"
    NotificationListenerService.REASON_UNAUTOBUNDLED -> "REASON_UNAUTOBUNDLED"
    NotificationListenerService.REASON_CHANNEL_BANNED -> "REASON_CHANNEL_BANNED"
    NotificationListenerService.REASON_SNOOZED -> "REASON_SNOOZED"
    NotificationListenerService.REASON_TIMEOUT -> "REASON_TIMEOUT"
    NotificationListenerService.REASON_CLEAR_DATA -> "REASON_CLEAR_DATA"
    NotificationListenerService.REASON_CHANNEL_REMOVED -> "REASON_CHANNEL_REMOVED"
    NotificationListenerService.REASON_ASSISTANT_CANCEL -> "REASON_ASSISTANT_CANCEL"
    NotificationListenerService.REASON_LOCKDOWN -> "REASON_LOCKDOWN"
    else -> "REASON_UNKNOWN($reason)"
}

/**
 * Иначе наше же ongoing-уведомление статус-бара (HushboxStatusNotifier) триггерит
 * onNotificationPosted/onNotificationRemoved само на себя при каждом notify()/cancel() ->
 * бесконечный цикл обновлений (isRead сбрасывается при апдейте той же записи, счётчик
 * никогда не доходит до 0).
 */
internal fun isOwnNotification(notificationPackageName: String, ownPackageName: String): Boolean =
    notificationPackageName == ownPackageName

/**
 * Отличает пользовательский свайп собственной сводки Hushbox (STATUS_NOTIFICATION_ID,
 * REASON_CANCEL/REASON_GROUP_SUMMARY_CANCELED) от прочих причин снятия своих уведомлений — только
 * для свайпа нужно восстанавливать сводку через [HushboxStatusNotifier.refresh].
 */
internal fun shouldRefreshOwnNotification(notificationId: Int, reason: Int): Boolean =
    notificationId == STATUS_NOTIFICATION_ID &&
        (
            reason == NotificationListenerService.REASON_CANCEL ||
                reason == NotificationListenerService.REASON_GROUP_SUMMARY_CANCELED
            )

/**
 * Android документирует, что [NotificationListenerService.cancelNotification] не действует на
 * уведомления с FLAG_ONGOING_EVENT/FLAG_NO_CLEAR (USB-debugging, VPN-статус, foreground-service
 * и т.п.) — вызов молча ничего не делает. Сам по себе этот флаг не отличает системный компонент ОС
 * от стороннего приложения с постоянным foreground-статусом (VPN, плеер, навигация) — для этого
 * в [HushboxNotificationListenerService.onNotificationPosted] результат комбинируется с
 * [SystemPackageResolver.isSystemPackage]: только недискардируемые уведомления системных пакетов
 * попадают во вкладку "Системные" ([Priority.SYSTEM], см. [NotificationEntity.isSystem]), а
 * недискардируемые уведомления сторонних пакетов пропускаются целиком.
 */
internal fun isUnhideable(flags: Int): Boolean =
    (flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0 ||
        (flags and android.app.Notification.FLAG_NO_CLEAR) != 0

/**
 * Пока пользователь явно не включит переключатель в Настройках, уведомления от часов/календарей/SMS
 * (см. [com.hushbox.app.data.local.CriticalPackageEntity]) не должны попадать в Hushbox вообще — не
 * просто скрываться из шторки, как LOW-приоритет, а не сохраняться в БД (см. [decidePostedNotification]).
 */
internal fun shouldSkipCriticalAppNotification(isCriticalPackage: Boolean, criticalAppsProcessingEnabled: Boolean): Boolean =
    isCriticalPackage && !criticalAppsProcessingEnabled

/**
 * Пока пользователь явно не включит переключатель "Обрабатывать уведомления от приложений из
 * белого списка" в Настройках, уведомления, совпадающие с включённым правилом (см.
 * com.hushbox.app.data.local.AppRuleEntity), не форсируются в IMPORTANT — они пропускаются
 * приложением целиком (не сохраняются в БД), как и критичные приложения выше (см.
 * [shouldSkipCriticalAppNotification]).
 */
internal fun shouldSkipWhitelistNotification(matchesRule: Boolean, whitelistProcessingEnabled: Boolean): Boolean =
    matchesRule && !whitelistProcessingEnabled

internal data class PostedNotificationDecision(val priority: Priority, val score: Double, val shouldHide: Boolean)

/**
 * Скрываем из системной шторки только "Общие" (LOW) — оригинал остаётся доступен в самом
 * Hushbox (вкладка "Общие"). Вынесено отдельно от [HushboxNotificationListenerService], так как
 * `StatusBarNotification`/`RankingMap` не собрать в юнит-тесте без Robolectric-специфичных
 * трюков, а сама решающая логика (классификация -> прятать ли) в этом не нуждается.
 */
internal fun decidePostedNotification(
    features: NotificationFeatureEntity,
    weights: ClassifierWeightsEntity,
    affinity: AppAffinityEntity?,
    pinnedPriority: Priority?,
    isCriticalPackage: Boolean = false,
    matchesRule: Boolean = false,
): PostedNotificationDecision {
    val priority = NotificationClassifier.classify(
        features,
        weights,
        affinity?.score,
        pinnedPriority,
        affinity?.dismissals ?: 0,
        isCriticalPackage = isCriticalPackage,
        matchesRule = matchesRule,
    )
    val score = NotificationClassifier.score(features, weights, affinity?.score, affinity?.dismissals ?: 0)
    return PostedNotificationDecision(priority, score, shouldHide = priority == Priority.LOW)
}
