package com.hushbox.app.notification

import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.repository.AppBlacklistRuleRepository
import com.hushbox.app.data.repository.AppRuleRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.di.NotificationServiceEntryPoint
import com.hushbox.app.di.TimeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class HushboxNotificationListenerService : NotificationListenerService() {

    private lateinit var repository: NotificationRepository
    private lateinit var criticalPackageRepository: CriticalPackageRepository
    private lateinit var appRuleRepository: AppRuleRepository
    private lateinit var appBlacklistRuleRepository: AppBlacklistRuleRepository
    private lateinit var ingestionUseCase: NotificationIngestionUseCase
    private lateinit var applicationScope: CoroutineScope
    private lateinit var timeProvider: TimeProvider
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var statusNotifier: HushboxStatusNotifier
    private lateinit var cancellationBus: NotificationCancellationBus
    private lateinit var actionCache: NotificationActionCache
    private var cancellationJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        val entryPoint = NotificationServiceEntryPoint.resolve(applicationContext)
        repository = entryPoint.notificationRepository()
        criticalPackageRepository = entryPoint.criticalPackageRepository()
        appRuleRepository = entryPoint.appRuleRepository()
        appBlacklistRuleRepository = entryPoint.appBlacklistRuleRepository()
        ingestionUseCase = entryPoint.ingestionUseCase()
        applicationScope = entryPoint.applicationScope()
        timeProvider = entryPoint.timeProvider()
        processingStateStore = entryPoint.processingStateStore()
        statusNotifier = entryPoint.statusNotifier()
        cancellationBus = entryPoint.cancellationBus()
        actionCache = entryPoint.notificationActionCache()

        // Пользователь пометил уведомление как скрытое ("Пометить как скрытое" в меню карточки)
        // уже после того, как оно было показано и попало в шторку — onNotificationPosted сам
        // скрывает только новые уведомления, а это нужно снять задним числом, как будто смахнули.
        cancellationJob = applicationScope.launch {
            cancellationBus.cancellations.collect { key -> cancelNotification(key) }
        }
    }

    override fun onDestroy() {
        cancellationJob?.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        if (isOwnNotification(sbn.packageName, packageName)) return
        if (shouldSkipWhilePaused(processingStateStore.enabled.value)) return
        // Сводное уведомление группы (например "5 новых сообщений от Васи") не несёт своего
        // содержимого — каждое дочернее уведомление и так приходит отдельным onNotificationPosted.
        // Обрабатывать summary наравне с детьми означало бы задваивать счётчики/статистику и
        // N+1-кратно тренировать affinity/классификатор на одном и том же пользовательском событии.
        // Но некоторые приложения (особенно на старых Android) шлют ТОЛЬКО summary без раскрытых
        // детей — тогда это единственное представление события, и его нужно обработать как обычное
        // уведомление, а не выбросить вникуда.
        if (isGroupSummary(sbn.notification.flags) &&
            hasSiblingGroupChildren(sbn.toActiveNotificationInfo(), activeNotifications.toGroupInfoList())
        ) {
            return
        }
        val isUnhideableNotification = isUnhideable(sbn.notification.flags)
        val isSystemPackage = SystemPackageResolver.isSystemPackage(applicationContext, sbn.packageName)
        // Недискардируемое уведомление стороннего (не системного) пакета — это постоянный статус
        // foreground-сервиса (VPN, плеер, навигация), а не уведомление о событии. Такое не может
        // обработать ни классификатор, ни cancelNotification() — пропускаем целиком, не сохраняя.
        if (isUnhideableNotification && !isSystemPackage) return

        // Пункт меню "Открыть приложение" — пытается сначала точный contentIntent именно этого
        // показа уведомления, и только при неудаче делает generic-запуск приложения. Кэшируется
        // здесь, а не после ingest, чтобы не зависеть от async-пайплайна ниже; переживает
        // onNotificationRemoved (пользователь может смахнуть уведомление и вернуться к действию
        // позже), чистится только по возрасту.
        actionCache.put(sbn.key, sbn.notification.contentIntent, sbn.postTime)
        actionCache.purgeOlderThan(timeProvider.nowMillis() - NotificationActionCache.TTL_MILLIS)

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

        val notificationCategory = sbn.notification.category
        val isCallOrAlarmCategory = isCallOrAlarmCategory(notificationCategory)

        applicationScope.launch {
            // Cell Broadcast/WEA-приёмник — единственный пакетный тип, который должен пробить даже
            // ветку SYSTEM/isUnhideable ниже (см. isSystemNotification и NotificationClassifier про
            // то, почему это самый первый оверрайд из всех).
            val isEmergencyPackage = criticalPackageRepository.isEmergencyPackage(sbn.packageName)
            // Часы — не CRITICAL-оверрайд, а всегда SYSTEM (см. isSystemNotification ниже), поэтому
            // исключены из isCriticalPackage.
            val isClockPackage = criticalPackageRepository.isClockPackage(sbn.packageName)
            // Часы шлют два разных уведомления под одним пакетом: постоянный фоновый статус
            // ("следующий будильник во столько") и реально звонящий будильник (category=alarm).
            // Первое должно уйти в "Системные", как и раньше, а второе — не провалиться туда же
            // молча, а дойти до классификатора и стать CRITICAL через isCallOrAlarmCategory ниже.
            val isRingingClockAlarm = isRingingClockAlarm(isClockPackage, notificationCategory)
            val isCriticalPackage = !isClockPackage && !isEmergencyPackage && criticalPackageRepository.isCriticalPackage(sbn.packageName)
            val isSystemNotification = isSystemNotification(isUnhideableNotification, isClockPackage, isRingingClockAlarm, isEmergencyPackage, isSystemPackage, isCriticalPackage)

            val rawRulePriority = appRuleRepository.findEnabledRulePriority(sbn.packageName, channelId, title, text)
            val isBlacklisted = appBlacklistRuleRepository.isRuleEnabled(sbn.packageName, channelId, title, text)

            val shouldHide = ingestionUseCase.ingest(
                notificationKey = sbn.key,
                packageName = sbn.packageName,
                channelId = channelId,
                postedAt = sbn.postTime,
                title = title,
                text = text,
                isSystemNotification = isSystemNotification,
                channelImportance = resolveChannel(rankingMap, sbn.key)?.importance,
                rawRulePriority = rawRulePriority,
                isCriticalPackage = isCriticalPackage,
                isCallOrAlarmCategory = isCallOrAlarmCategory,
                notificationCategory = notificationCategory,
                isEmergencyPackage = isEmergencyPackage,
                isBlacklisted = isBlacklisted,
            )

            // Скрываем из системной шторки только "Скрытые" — оригинал остаётся доступен в самом
            // Hushbox (вкладка "Скрытые"). cancelNotification() здесь приходит в onNotificationRemoved
            // с REASON_LISTENER_CANCEL, а не REASON_CLICK/REASON_CANCEL, поэтому recordEventForKey
            // не интерпретирует это как implicit-дизлайк и не тренирует на этом SGD/affinity —
            // иначе автоскрытие само раскручивало бы понижение приоритета по кругу.
            if (shouldHide) {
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
        if (shouldSkipWhilePaused(processingStateStore.enabled.value)) return

        // Если это удаление summary-уведомления группы, которое мы проигнорировали в
        // onNotificationPosted (см. isGroupSummary), для sbn.key нет строки в notifications —
        // recordEventForKey найдёт notificationId == null и тихо не сделает ничего (не создаст
        // событие, не тронет affinity/веса классификатора). Это и есть желаемое поведение: реальные
        // dismissed/opened-события уже приходят по каждому child-уведомлению группы отдельно, а
        // summary не должен добавлять ещё одно избыточное событие поверх них.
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
 * Кнопка "Отключить" в сводке статус-бара (см. [HushboxStatusNotifier], [NotificationDisableReceiver])
 * выставляет [ProcessingStateStore.enabled] = false — пока он выключен, ни постановка, ни снятие
 * стороннего уведомления не должны писать в БД: сбор новых данных приостановлен, а уже накопленная
 * история (см. [NotificationRepository]) не трогается.
 */
internal fun shouldSkipWhilePaused(enabled: Boolean): Boolean = !enabled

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
 * [SystemPackageResolver.isSystemPackage]: недискардируемые уведомления сторонних (не системных)
 * пакетов пропускаются целиком, а любые уведомления системных пакетов (дискардируемые или нет —
 * см. [isSystemNotification]) попадают во вкладку "Системные" ([Priority.SYSTEM], см.
 * [NotificationEntity.isSystem]). Уведомления часов
 * ([CriticalAppType.CLOCK]) попадают в "Системные" независимо от этого флага — см.
 * `isClockPackage` в `onNotificationPosted` — кроме реально звонящего будильника, см.
 * [isRingingClockAlarm].
 */
internal fun isUnhideable(flags: Int): Boolean =
    (flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0 ||
        (flags and android.app.Notification.FLAG_NO_CLEAR) != 0

/**
 * `isEmergencyPackage` (Cell Broadcast/WEA-приёмник, [CriticalAppType.EMERGENCY]) исключён из этой
 * ветки на верхнем уровне (`!isEmergencyPackage &&`), а не только из [NotificationClassifier]: сам
 * приёмник — системный пакет ([SystemPackageResolver.isSystemPackage]), и его алерты по WEA-гайдлайнам
 * обычно не смахиваемы (`FLAG_ONGOING_EVENT`/`FLAG_NO_CLEAR`), то есть без этого исключения они бы
 * попали сюда как `isUnhideableNotification` и молча ушли в SYSTEM/пропуск классификации — тогда как
 * они должны дойти до классификатора и стать CRITICAL, см. `isEmergencyPackage` в [NotificationClassifier].
 *
 * `isSystemPackage` — любое уведомление системного пакета ОС ([SystemPackageResolver.isSystemPackage]),
 * а не только недискардируемое: например "No internet"/"Нет интернета" от пакета `android`
 * (канал `NETWORK_STATUS`) закрываемо (без `FLAG_ONGOING_EVENT`/`FLAG_NO_CLEAR`), но всё равно должно
 * попасть в "Системные", а не пройти через ML-классификатор, где уведомления с низкой важностью канала
 * (`IMPORTANCE_LOW`/`IMPORTANCE_MIN`, как у `NETWORK_STATUS`) получают `Priority.LOW` и оседают в
 * "Скрытых". `!isRingingClockAlarm` по-прежнему исключает реально звонящий будильник, даже если сам
 * пакет часов системный — он должен дойти до классификатора и стать CRITICAL через
 * [isCallOrAlarmCategory], а не молча уйти в SYSTEM.
 *
 * `!isCriticalPackage` исключает предустановленные OEM-приложения календаря/SMS/телефона/банкинга:
 * они часто лежат в `/system` и потому проходят [SystemPackageResolver.isSystemPackage], но по смыслу
 * это критические пакеты — они должны дойти до классификатора и стать CRITICAL, а не молча уйти
 * в SYSTEM в обход [NotificationClassifier].
 */
internal fun isSystemNotification(
    isUnhideableNotification: Boolean,
    isClockPackage: Boolean,
    isRingingClockAlarm: Boolean,
    isEmergencyPackage: Boolean,
    isSystemPackage: Boolean,
    isCriticalPackage: Boolean,
): Boolean = !isEmergencyPackage && !isRingingClockAlarm && !isCriticalPackage &&
    (isUnhideableNotification || isClockPackage || isSystemPackage)

/**
 * `Notification.category` CALL/ALARM — жёсткий CRITICAL-оверрайд в [NotificationClassifier],
 * не завязанный на конкретный пакет (в отличие от [com.hushbox.app.data.local.CriticalPackageEntity]).
 * Ловит сторонние VoIP-звонки (мессенджеры) и будильники не из seed-списка PHONE/CLOCK.
 */
internal fun isCallOrAlarmCategory(category: String?): Boolean =
    category == android.app.Notification.CATEGORY_CALL || category == android.app.Notification.CATEGORY_ALARM

/**
 * true только для реально звонящего будильника (category=alarm) из пакета часов — в отличие от
 * постоянного фонового уведомления часов ("следующий будильник во столько"), которое остаётся
 * [Priority.SYSTEM] как раньше. См. использование в onNotificationPosted.
 */
internal fun isRingingClockAlarm(isClockPackage: Boolean, category: String?): Boolean =
    isClockPackage && category == android.app.Notification.CATEGORY_ALARM

/**
 * FLAG_GROUP_SUMMARY помечает служебную "обёртку" группы (напр. "5 новых сообщений от Васи"),
 * которую Android формирует поверх уже показанных дочерних уведомлений — своего содержимого
 * она не несёт. См. [HushboxNotificationListenerService.onNotificationPosted].
 */
internal fun isGroupSummary(flags: Int): Boolean =
    (flags and android.app.Notification.FLAG_GROUP_SUMMARY) != 0

/** Минимум полей StatusBarNotification, нужный для [hasSiblingGroupChildren] — без Android-типов, чтобы легко тестировать. */
internal data class GroupNotificationInfo(
    val key: String,
    val packageName: String,
    val groupKey: String?,
    val isGroupSummary: Boolean,
)

private fun StatusBarNotification.toActiveNotificationInfo(): GroupNotificationInfo =
    GroupNotificationInfo(
        key = key,
        packageName = packageName,
        groupKey = notification.group,
        isGroupSummary = isGroupSummary(notification.flags),
    )

private fun Array<StatusBarNotification>?.toGroupInfoList(): List<GroupNotificationInfo> =
    this?.map { it.toActiveNotificationInfo() } ?: emptyList()

/**
 * true, если среди активных уведомлений есть настоящий (не-summary) дочерний элемент той же
 * группы того же приложения — тогда summary из [current] избыточен и его можно проигнорировать
 * (см. [isGroupSummary] в onNotificationPosted). Если детей нет, summary — единственное
 * представление события и должен быть обработан как обычное уведомление.
 */
internal fun hasSiblingGroupChildren(
    current: GroupNotificationInfo,
    active: List<GroupNotificationInfo>,
): Boolean =
    current.groupKey != null &&
        active.any { other ->
            other.key != current.key &&
                other.packageName == current.packageName &&
                other.groupKey == current.groupKey &&
                !other.isGroupSummary
        }

