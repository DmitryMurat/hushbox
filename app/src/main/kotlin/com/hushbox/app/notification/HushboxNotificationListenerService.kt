package com.hushbox.app.notification

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import android.util.Log
import com.hushbox.app.crash.CrashReporter
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureEntity
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.RemovalContentMatch
import com.hushbox.app.di.NotificationServiceEntryPoint
import com.hushbox.app.di.TimeProvider
import com.hushbox.app.di.scheduleOnStartupThread
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class HushboxNotificationListenerService : NotificationListenerService() {

    private lateinit var notificationEventRecorder: NotificationEventRecorder
    private lateinit var gate: PostedNotificationGate
    private lateinit var ingestionUseCase: NotificationIngestionUseCase
    private lateinit var applicationScope: CoroutineScope
    /** До cancel на posted — отдельно от persist на [applicationScope]. */
    private lateinit var hideCancelScope: CoroutineScope
    private lateinit var timeProvider: TimeProvider
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var quietModeStateStore: QuietModeStateStore
    private lateinit var statusNotifier: HushboxStatusNotifier
    private lateinit var cancellationBus: NotificationCancellationBus
    private lateinit var dateChangeSignal: DateChangeSignal
    private lateinit var notificationRepository: NotificationRepository
    private lateinit var pendingListenerCancelStore: PendingListenerCancelStore
    private lateinit var crashReporter: CrashReporter
    private lateinit var hideFastPath: NotificationHideFastPath
    private lateinit var learnedHideSeeder: LearnedHideSeeder
    private lateinit var criticalPackageRepository: CriticalPackageRepository
    private lateinit var classifierDataRepository: ClassifierDataRepository
    private lateinit var classifierFeedback: ClassifierFeedbackUseCase
    private var cancellationJob: Job? = null
    private val ingestLimiter = IngestLimiter()
    /**
     * false, пока SQLCipher и ключ БД не готовы — колбэки не трогают lateinit-зависимости.
     * Пишется на главном потоке после фоновой инициализации.
     */
    @Volatile
    private var storageReady = false

    /**
     * HideDecisionCache + snapshot + hideFastPath готовы без SQLCipher —
     * binder может peek-HIDE по снимку, пока Room ещё открывается.
     */
    @Volatile
    private var earlyPeekReady = false

    /** onDestroy уже вызван — фоновый bind не должен публиковать зависимости. */
    @Volatile
    private var destroyed = false

    /**
     * [ListenerBind.Pending] — onListenerConnected ещё не было, вызовы пробуем:
     * часть прошивок шлёт onNotificationPosted раньше. [ListenerBind.Disconnected] —
     * биндинг снят, повторный вызов только снова получит SecurityException.
     */
    @Volatile
    private var listenerBind = ListenerBind.Pending

    private val rebindGate = ListenerRebindGate()
    private val rebindScheduled = AtomicBoolean(false)
    private val rebindRunnable = Runnable {
        rebindScheduled.set(false)
        rebindListenerIfNeeded()
    }

    /**
     * Кэш critical_packages прогрет. Пока false, ongoing не усыпляем: холодный кэш не отличает
     * WEA/Cell Broadcast от обычного системного статуса.
     */
    @Volatile
    private var criticalCacheReady = false

    /**
     * Keystore (`Cipher.init` в [com.hushbox.app.data.local.DatabaseKeyProvider]) и открытие
     * Room на главном потоке в onCreate дают ANR: система поднимает listener вместе с процессом,
     * а перебор провайдеров и binder к keystore2 легко превышают таймаут. Граф резолвим на IO.
     *
     * Сам scope нельзя собирать в инициализаторе поля. Первый доступ к [Dispatchers.IO]
     * инициализирует kotlinx-coroutines на том потоке, где к нему обратились, а сервис
     * создаётся на главном — это тот же фоновый ANR, что раньше давал `Application.onCreate`.
     * Scope появляется уже на потоке `hushbox-start`.
     */
    @Volatile
    private var storageInitScope: CoroutineScope? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingEvents = ArrayDeque<PendingListenerEvent>()

    /**
     * Ключи ongoing, которые сейчас в шторке из-за коррекции «Важные».
     * Свайп в [onNotificationRemoved] помечает ключ синхронно, до повторного [onNotificationPosted].
     */
    private val keptVisibleOngoingKeys = ConcurrentHashMap.newKeySet<String>()
    /** Ключи, которые после неудачного cancel усыплённого надо снять на следующем posted. */
    private val cancelOnNextPost = ConcurrentHashMap.newKeySet<String>()

    /**
     * Рейтинговый snooze, который пользователь вернул в шторку.
     * Unsnooze будит уведомление обычным posted, а кэш канала тут же усыпил бы его снова.
     */
    private val restoredShadeKeys = RestoredShadeKeys()

    /** Пользователь снова смахнул ongoing, который до этого вернул в «Важные». Следующий пост усыпляем. */
    private val swipeHidesOngoingKeys = ConcurrentHashMap.newKeySet<String>()

    /**
     * Каналы, усыплённые до открытия SQLCipher. На повторе колбэка решение корутины
     * либо подтверждает snooze, либо возвращает статус в шторку.
     */
    private val peekSnoozedKeys = ConcurrentHashMap.newKeySet<String>()

    /** Доступен до Hilt: peek-snooze не ждёт Keystore и Room. */
    private val ongoingSnoozeCache by lazy { OngoingSnoozeCache(applicationContext) }

    override fun onCreate() {
        super.onCreate()
        scheduleOnStartupThread {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            storageInitScope = scope
            if (destroyed) {
                scope.cancel()
                return@scheduleOnStartupThread
            }
            scope.launch {
                if (destroyed) return@launch
                // Снимок HIDE до Keystore/SQLCipher — peek в окне !storageReady.
                try {
                    bindEarlyPeek()
                } catch (t: Throwable) {
                    Log.e(TAG, "early peek bind failed", t)
                }
                if (destroyed) return@launch
                val bound = try {
                    bindStorage()
                } catch (t: Throwable) {
                    Log.e(TAG, "listener storage init failed", t)
                    false
                }
                if (!bound || destroyed) return@launch
                criticalCacheReady = try {
                    criticalPackageRepository.ensureCacheLoaded()
                    true
                } catch (t: Throwable) {
                    Log.e(TAG, "critical package cache failed", t)
                    false
                }
                try {
                    gate.ensurePeekRulesLoaded()
                } catch (t: Throwable) {
                    Log.e(TAG, "peek rules cache failed", t)
                }
                // Выученные HIDE в peek-кэш до storageReady — первый пост после kill без полного decide.
                try {
                    learnedHideSeeder.seedFromAffinity()
                } catch (t: Throwable) {
                    Log.e(TAG, "learned hide seed failed", t)
                }
                try {
                    classifierDataRepository.warmCachesForPostedDecide()
                } catch (t: Throwable) {
                    Log.e(TAG, "classifier cache warm failed", t)
                }
                if (destroyed) return@launch
                mainHandler.post { activateStorageOnMain() }
            }
        }
    }

    /** Только cached HIDE со снимка — без critical/rules (ещё могут быть холодными). */
    private fun peekCachedHideBeforeStorageReady(sbn: StatusBarNotification) {
        if (isOwnNotification(sbn.packageName, packageName)) return
        val notification = sbn.notification
        when (
            hideFastPath.peekCachedShade(
                packageName = sbn.packageName,
                channelId = notification.channelId,
                isCallOrAlarm = isCallOrAlarmCategory(notification.category),
                isUnhideable = isUnhideable(notification.flags),
                // Critical-кэш может быть холоден: SMS в снимок не пишем (remember/seeders).
                isSmsPackage = false,
            )
        ) {
            ShadePeek.SNOOZE -> snoozePosted(sbn.key)
            ShadePeek.CANCEL -> cancelPosted(sbn.key)
            ShadePeek.NONE -> return
        }
    }

    /**
     * Зависимости peek без SQLCipher: кэш, снимок с диска, fast-path, pending cancel.
     * EntryPoint для этих синглтонов не должен открывать БД.
     */
    private fun bindEarlyPeek() {
        val entryPoint = NotificationServiceEntryPoint.resolve(applicationContext)
        pendingListenerCancelStore = entryPoint.pendingListenerCancelStore()
        hideFastPath = entryPoint.hideFastPath()
        entryPoint.hideDecisionSnapshotStore().restoreInto(entryPoint.hideDecisionCache())
        earlyPeekReady = true
    }

    /**
     * @return false, если native недоступен — Hilt не резолвим, иначе
     * [com.hushbox.app.data.local.DatabaseUnavailableException] убьёт процесс.
     * Поля пишутся здесь; публикация [storageReady] — только на главном потоке.
     */
    private fun bindStorage(): Boolean {
        if (!SqlCipherNative.ensureLoaded(this)) return false
        val entryPoint = NotificationServiceEntryPoint.resolve(applicationContext)
        notificationEventRecorder = entryPoint.notificationEventRecorder()
        gate = entryPoint.postedNotificationGate()
        ingestionUseCase = entryPoint.ingestionUseCase()
        applicationScope = entryPoint.applicationScope()
        hideCancelScope = entryPoint.hideCancelScope()
        timeProvider = entryPoint.timeProvider()
        processingStateStore = entryPoint.processingStateStore()
        quietModeStateStore = entryPoint.quietModeStateStore()
        statusNotifier = entryPoint.statusNotifier()
        criticalPackageRepository = entryPoint.criticalPackageRepository()
        classifierDataRepository = entryPoint.classifierDataRepository()
        classifierFeedback = entryPoint.classifierFeedback()
        cancellationBus = entryPoint.cancellationBus()
        dateChangeSignal = entryPoint.dateChangeSignal()
        notificationRepository = entryPoint.notificationRepository()
        pendingListenerCancelStore = entryPoint.pendingListenerCancelStore()
        crashReporter = entryPoint.crashReporter()
        hideFastPath = entryPoint.hideFastPath()
        learnedHideSeeder = entryPoint.learnedHideSeeder()
        // Если early peek не успел — поднять снимок здесь, до seedFromAffinity.
        if (!earlyPeekReady) {
            entryPoint.hideDecisionSnapshotStore().restoreInto(entryPoint.hideDecisionCache())
            earlyPeekReady = true
        }
        return true
    }

    private fun activateStorageOnMain() {
        if (destroyed || storageReady) return
        // Пользователь пометил уведомление как скрытое ("Пометить как скрытое" в меню карточки)
        // уже после того, как оно было показано и попало в шторку — onNotificationPosted сам
        // скрывает только новые уведомления, а это нужно снять задним числом, как будто смахнули.
        cancellationJob = applicationScope.launch {
            launch { cancellationBus.cancellations.collect { key -> hidePostedFromShade(key) } }
            launch { cancellationBus.unsnoozes.collect { key -> releaseOngoingSnooze(key) } }
            launch { cancellationBus.ratingSnoozes.collect { key ->
                restoredShadeKeys.forget(key)
                snoozePosted(key)
            } }
            launch { dateChangeSignal.events.collect { promoteExpiredRatingSnoozes() } }
        }
        storageReady = true
        applicationScope.launch { hydrateRestoredShadeKeys() }
        val queued = pendingEvents.toList()
        pendingEvents.clear()
        queued.forEach { event ->
            when (event) {
                is PendingListenerEvent.Posted -> onNotificationPosted(event.sbn, event.rankingMap)
                is PendingListenerEvent.Removed -> onNotificationRemoved(event.sbn, event.rankingMap, event.reason)
                is PendingListenerEvent.InterruptionFilter ->
                    applySystemDndSync(quietModeStateStore, event.interruptionFilter)
            }
        }
        if (listenerBind == ListenerBind.Connected) {
            applicationScope.launch {
                snoozeVisibleOngoing()
                promoteExpiredRatingSnoozes()
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        listenerBind = ListenerBind.Connected
        mainHandler.removeCallbacks(rebindRunnable)
        rebindScheduled.set(false)
        if (storageReady) {
            applicationScope.launch {
                snoozeVisibleOngoing()
                promoteExpiredRatingSnoozes()
            }
        }
    }

    override fun onListenerDisconnected() {
        // HyperOS (Xiaomi, Android 15) снимает биндинг и сам его не поднимает.
        // Пока не попросить requestRebind, следующие cancel/snooze получают
        // SecurityException «unknown notification listener».
        listenerBind = ListenerBind.Disconnected
        super.onListenerDisconnected()
        scheduleListenerRebind()
    }

    override fun onDestroy() {
        destroyed = true
        listenerBind = ListenerBind.Disconnected
        storageReady = false
        pendingEvents.clear()
        keptVisibleOngoingKeys.clear()
        swipeHidesOngoingKeys.clear()
        peekSnoozedKeys.clear()
        cancelOnNextPost.clear()
        restoredShadeKeys.clear()
        mainHandler.removeCallbacks(rebindRunnable)
        rebindScheduled.set(false)
        storageInitScope?.cancel()
        cancellationJob?.cancel()
        super.onDestroy()
    }

    /** Колбэки listener'а приходят на главный поток — очередь без своей синхронизации. */
    private fun enqueueUntilReady(event: PendingListenerEvent) {
        if (pendingEvents.size >= MAX_PENDING_EVENTS) pendingEvents.removeFirst()
        pendingEvents.addLast(event)
    }

    /**
     * Системный "Не беспокоить" изменился (например, пользователь включил его из шторки или через
     * кнопку громкости) — если включена [QuietModeStateStore.syncSystemDnd], зеркалируем в ручной тихий
     * режим Hushbox. Однонаправленно: этот сервис только читает Interruption Filter, не меняет его
     * (запись потребовала бы отдельного разрешения ACCESS_NOTIFICATION_POLICY).
     */
    override fun onInterruptionFilterChanged(interruptionFilter: Int) {
        super.onInterruptionFilterChanged(interruptionFilter)
        if (!storageReady) {
            if (!destroyed) enqueueUntilReady(PendingListenerEvent.InterruptionFilter(interruptionFilter))
            return
        }
        applySystemDndSync(quietModeStateStore, interruptionFilter)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        if (!storageReady) {
            // База ещё открывается — уже выученный канал усыпляем сразу, карточку допишем на повторе.
            if (peekSnoozeOngoing(sbn)) peekSnoozedKeys.add(sbn.key)
            // Снимок HIDE вне SQLCipher: cancel до Ready, без quiet/content-free (кэши правил холодные).
            if (earlyPeekReady) peekCachedHideBeforeStorageReady(sbn)
            if (!destroyed) enqueueUntilReady(PendingListenerEvent.Posted(sbn, rankingMap))
            return
        }
        if (isOwnNotification(sbn.packageName, packageName)) return
        if (shouldSkipWhilePaused(processingStateStore.enabled.value)) return
        if (cancelOnNextPost.remove(sbn.key)) {
            cancelPosted(sbn.key)
            hideCancelScope.launch { notificationRepository.clearRatingSnoozedByKey(sbn.key) }
            return
        }

        val notification = sbn.notification
        val isUnhideableNotification = isUnhideable(notification.flags)
        val isCallOrAlarm = isCallOrAlarmCategory(notification.category)
        // Peek-HIDE до снимка шторки и до extras: cancel не ждёт Dispatchers.IO.
        // isSmsPackage из синхронного кэша critical_packages (9B: SMS hide не peek’аем).
        // Sensitive от уже отфильтрованного канала снимаем так же, как обычное.
        val isSmsPackage =
            criticalPackageRepository.cachedLookup(sbn.packageName) == CriticalAppType.SMS
        val binderPeek = hideFastPath.peekCachedShade(
            packageName = sbn.packageName,
            channelId = notification.channelId,
            isCallOrAlarm = isCallOrAlarm,
            isUnhideable = isUnhideableNotification,
            isSmsPackage = isSmsPackage,
        )
        val binderPeekHide = binderPeek != ShadePeek.NONE
        // Тихий режим — тоже до снимка шторки. Холодный кэш правил оставляет путь через корутину.
        val quietPeekHide = !binderPeekHide &&
            gate.quietModePeekFacts(sbn.packageName, notification.channelId)?.let { facts ->
                hideFastPath.peekQuietModeHide(
                    packageName = sbn.packageName,
                    channelId = notification.channelId,
                    isCallOrAlarm = isCallOrAlarm,
                    isUnhideable = isUnhideableNotification,
                    isSmsPackage = isSmsPackage,
                    facts = facts,
                )
            } == true
        // Blacklist без текста и тихий режим, если кэши уже тёплые — тот же ответ, что в корутине,
        // но до снимка шторки. SMS не снимаем: фильтр отправителя виден только после title.
        // Холодный кэш остаётся на IO.
        val contentFreeHints = if (!binderPeekHide && !quietPeekHide &&
            !isSmsPackage && !isUnhideableNotification
        ) {
            gate.contentFreeHintsCached(
                sbn.packageName,
                notification.channelId,
                notification.category,
            )
        } else {
            null
        }
        val contentFreeHide = contentFreeHints?.let { hints ->
            hideFastPath.resolveWithoutContent(
                packageName = sbn.packageName,
                channelId = notification.channelId,
                hints = hints,
            ) is NotificationHideFastPath.Outcome.Hide
        } == true
        // LOW/MIN сам по себе больше не снимаем: ждём первое смахивание, карточку пишем во «Важные».
        val earlyCancel = quietPeekHide || contentFreeHide || binderPeek == ShadePeek.CANCEL
        // Возвращённый ключ нельзя усыплять на этом же posted: unsnooze как раз им будит шторку.
        val earlySnooze = !earlyCancel && binderPeek == ShadePeek.SNOOZE &&
            !shouldSkipCachedRatingSnooze(restoredShadeKeys.contains(sbn.key), cachedSnooze = true)
        val earlyShadeHide = earlyCancel || earlySnooze
        if (earlySnooze) snoozePosted(sbn.key)
        if (earlyCancel) cancelPosted(sbn.key)

        // Несмахиваемый статус сам по себе не прячем. Смахнул пользователь — копим тот же
        // сигнал, что у обычных уведомлений; когда классификатор уже скрыл бы такой канал,
        // пишем карточку в «Скрытые» и усыпляем. «Важные» этот snooze снимают.
        // Уже выученный канал усыпляем на этом же колбэке, до Room. extras — только у кандидата.
        if (isOngoingSnoozeCandidate(sbn)) {
            // До peek-snooze: после него пакет без лаунчера пропадает из PackageManager.
            ShadeAppIconCache.remember(applicationContext, sbn.packageName, sbn.notification.smallIcon)
            val peekSnoozed = peekSnoozeOngoing(sbn) || peekSnoozedKeys.remove(sbn.key)
            applicationScope.launch {
                snoozeOngoingIfLearned(sbn, rankingMap, applySnooze = true, peekSnoozed = peekSnoozed)
            }
            return
        }
        releaseColdPeek(sbn)

        // Group summary + activeNotifications — в корутине: на binder не откладываем launch
        // пути к cancel при peek-промахе (снимок шторки дороже на шумном устройстве).
        // hideCancelScope — не ждём очередь persist/JPEG на общем IO.
        hideCancelScope.launch {
            ingestPosted(sbn, rankingMap, isUnhideableNotification, alreadyCancelled = earlyShadeHide)
        }
    }

    /**
     * Posted-пайплайн: binder уже мог снять по кэш-HIDE ([alreadyCancelled]). Иначе — peek,
     * hide без extras, затем гейт → fast-path cancel. [NotificationIngestionUseCase.decide]
     * до limiter только при Unknown. Hide/Show: decide+persist под [IngestLimiter].
     * Ошибки хвоста глотаются — процесс не падает.
     */
    private suspend fun ingestPosted(
        sbn: StatusBarNotification,
        rankingMap: RankingMap,
        isUnhideableNotification: Boolean,
        alreadyCancelled: Boolean,
    ) {
        // Сводное уведомление группы не пишем, если есть дети — иначе дубли счётчиков/affinity.
        // Только summary без детей — обрабатываем как обычное. Снимок шторки через readListenerState
        // (OPPO 8.1: голый getActiveNotifications валит процесс на bitmap blob).
        if (skipPostedGroupSummaryIfSibling(sbn, alreadyCancelled)) return

        val channelId = sbn.notification.channelId
        val notificationCategory = sbn.notification.category
        val isCallOrAlarm = isCallOrAlarmCategory(notificationCategory)

        if (alreadyCancelled) {
            persistPostedTailWithoutFields(sbn, rankingMap, isUnhideableNotification, notificationCategory)
            return
        }

        if (isUnhideableNotification) {
            val isSystemPackage = SystemPackageResolver.isSystemPackage(applicationContext, sbn.packageName)
            // Оставшиеся несмахиваемые сторонние: звонок, будильник, медиа, fullScreenIntent.
            // snooze их не берёт, cancel на FLAG_ONGOING_EVENT бесполезен — не сохраняем.
            if (!isSystemPackage) return
            ingestPostedWithGate(sbn, rankingMap, isUnhideableNotification, isSystemPackage, notificationCategory)
            return
        }

        // Повторный hide-канал: кэш мог прогреться, пока корутина ждала IO-поток.
        val earlyHints = gate.contentFreeHints(sbn.packageName, channelId, notificationCategory)
        when (
            hideFastPath.peekCachedShade(
                sbn.packageName,
                channelId,
                isCallOrAlarm,
                isSmsPackage = earlyHints.isSmsPackage,
            )
        ) {
            ShadePeek.SNOOZE -> {
                // Текст возвращённого ключа сравним ниже. Здесь только не усыпляем его сразу.
                if (!shouldSkipCachedRatingSnooze(restoredShadeKeys.contains(sbn.key), cachedSnooze = true)) {
                    snoozePosted(sbn.key)
                    persistPostedTailWithoutFields(sbn, rankingMap, isUnhideableNotification, notificationCategory)
                    return
                }
            }
            ShadePeek.CANCEL -> {
                cancelPosted(sbn.key)
                persistPostedTailWithoutFields(sbn, rankingMap, isUnhideableNotification, notificationCategory)
                return
            }
            ShadePeek.NONE -> Unit
        }

        // Blacklist без текста / тихий режим — cancel до extras и PackageManager.
        // SMS здесь не снимаем: отправитель виден только по title, а не по пакету.
        val withoutContent = if (earlyHints.isSmsPackage) {
            NotificationHideFastPath.Outcome.Unknown
        } else {
            hideFastPath.resolveWithoutContent(
                packageName = sbn.packageName,
                channelId = channelId,
                hints = earlyHints,
            )
        }
        if (withoutContent is NotificationHideFastPath.Outcome.Hide) {
            cancelPosted(sbn.key)
            persistPostedTailWithoutFields(sbn, rankingMap, isUnhideableNotification, notificationCategory)
            return
        }

        val isSystemPackage = SystemPackageResolver.isSystemPackage(applicationContext, sbn.packageName)
        ingestPostedWithGate(sbn, rankingMap, isUnhideableNotification, isSystemPackage, notificationCategory)
    }

    private suspend fun ingestPostedWithGate(
        sbn: StatusBarNotification,
        rankingMap: RankingMap,
        isUnhideableNotification: Boolean,
        isSystemPackage: Boolean,
        notificationCategory: String?,
    ) {
        val fields = collectPostedFields(sbn, rankingMap, isUnhideableNotification, isSystemPackage)
        val rawExtras = sbn.notification.extras
        val keepRestored = restoredShadeKeys.keeps(
            sbn.key,
            listOf(
                rawExtras.getCharSequence(Notification.EXTRA_TITLE)?.toString() to
                    rawExtras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
                fields.title to fields.text,
            ),
        )
        if (keepRestored) Log.i(TAG, "keep restored shade key=${sbn.key}")

        // Early hide/show + кэш — cancel до полного decide, когда ответ уже известен.
        // Sensitive не прогоняем через resolve(): тот пишет SHOW для critical/белого списка,
        // и следующее обычное уведомление канала перестало бы скрываться. Скрытие по фильтру
        // считает decide; HIDE/SNOOZE в кэш пишем ниже, SHOW — нет.
        val systemRedacted = fields.rankingSensitive
        val templateIdForShade = if (systemRedacted) {
            null
        } else {
            NotificationTemplateFingerprint.from(fields.title, fields.text).templateId
        }
        val fast = if (systemRedacted) {
            NotificationHideFastPath.Outcome.Unknown
        } else {
            hideFastPath.resolve(
                sbn.packageName,
                sbn.notification.channelId,
                fields.gateResult,
                templateId = templateIdForShade,
            )
        }
        var removedFromShade = false
        if (fast is NotificationHideFastPath.Outcome.Hide) {
            val suppressSnooze = keepRestored && fast.snooze
            if (!suppressSnooze) {
                if (fast.snooze) snoozePosted(sbn.key) else cancelPosted(sbn.key)
                removedFromShade = true
            }
        }

        val precomputed = if (shouldDecideBeforeLimiter(fast)) {
            val decision = decidePosted(
                sbn, rankingMap, fields.gateResult, fields.title, fields.text, notificationCategory,
                systemRedactedSensitive = fields.rankingSensitive,
            )
            val action = if (!removedFromShade && keepRestored && decision.shadeAction == ShadeAction.SNOOZE) {
                ShadeAction.LEAVE
            } else {
                decision.shadeAction
            }
            if (!removedFromShade) {
                when (action) {
                    ShadeAction.SNOOZE -> snoozePosted(sbn.key)
                    ShadeAction.CANCEL -> cancelPosted(sbn.key)
                    ShadeAction.LEAVE -> Unit
                }
            }
            if (!systemRedacted || decision.shouldHide) {
                hideFastPath.rememberDecision(
                    packageName = sbn.packageName,
                    channelId = sbn.notification.channelId,
                    templateId = decision.features?.templateId,
                    isSmsPackage = fields.gateResult.isSmsPackage,
                    shadeAction = action,
                    channelDismissals = decision.channelDismissals,
                    templateDismissals = decision.templateDismissals,
                )
            }
            decision
        } else {
            null
        }

        persistPostedTail(
            sbn = sbn,
            rankingMap = rankingMap,
            isUnhideableNotification = isUnhideableNotification,
            isSystemPackage = isSystemPackage,
            notificationCategory = notificationCategory,
            fields = fields,
            precomputed = precomputed,
            keepRestoredShade = keepRestored,
        )
    }

    private data class PostedIngestFields(
        val title: String?,
        val text: String?,
        val gateResult: PostedNotificationGateResult,
        /** Ranking.hasSensitiveContent — система подменила текст, независимо от строки заглушки. */
        val rankingSensitive: Boolean,
    )

    private suspend fun collectPostedFields(
        sbn: StatusBarNotification,
        rankingMap: RankingMap,
        isUnhideableNotification: Boolean,
        isSystemPackage: Boolean,
    ): PostedIngestFields {
        val (title, text, rankingSensitive) = extractPostedTitleText(
            sbn,
            rankingHasSensitiveContent(rankingMap, sbn.key),
        )
        val gateResult = gate.resolve(
            packageName = sbn.packageName,
            channelId = sbn.notification.channelId,
            title = title,
            text = text,
            notificationCategory = sbn.notification.category,
            isUnhideableNotification = isUnhideableNotification,
            isSystemPackage = isSystemPackage,
        )
        return PostedIngestFields(title, text, gateResult, rankingSensitive)
    }

    /**
     * Title/text из extras; при sensitive-редакции — fallback на publicVersion.
     * Третий элемент — признак редакции до подмены на publicVersion (ranking или заглушка).
     */
    private fun extractPostedTitleText(
        sbn: StatusBarNotification,
        rankingSensitive: Boolean,
    ): Triple<String?, String?, Boolean> {
        val extras = sbn.notification.extras
        var title = extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
        var text = extras.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()
        val redacted = rankingSensitive || NotificationRedaction.isHidden(title, text)
        if (redacted) {
            val publicExtras = sbn.notification.publicVersion?.extras
            val publicTitle = publicExtras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString()
            val publicText = publicExtras?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString()
            if (!publicTitle.isNullOrBlank() && !NotificationRedaction.isHidden(publicTitle, null)) {
                title = publicTitle
            }
            if (!publicText.isNullOrBlank() && !NotificationRedaction.isHidden(null, publicText)) {
                text = publicText
            }
        }
        return Triple(title, text, redacted)
    }

    private suspend fun decidePosted(
        sbn: StatusBarNotification,
        rankingMap: RankingMap,
        gateResult: PostedNotificationGateResult,
        title: String?,
        text: String?,
        notificationCategory: String?,
        systemRedactedSensitive: Boolean,
    ): NotificationIngestionUseCase.Decision = ingestionUseCase.decide(
        notificationKey = sbn.key,
        packageName = sbn.packageName,
        channelId = sbn.notification.channelId,
        postedAt = sbn.postTime,
        title = title,
        text = text,
        isSystemNotification = gateResult.isSystemNotification,
        channelImportance = resolveChannel(rankingMap, sbn.key)?.importance,
        rawRulePriority = gateResult.rawRulePriority,
        isCriticalPackage = gateResult.isCriticalPackage,
        isCallOrAlarmCategory = gateResult.isCallOrAlarmCategory,
        notificationCategory = notificationCategory,
        isEmergencyPackage = gateResult.isEmergencyPackage,
        isBlacklisted = gateResult.isBlacklisted,
        attachmentPath = null,
        ruleId = gateResult.matchedRuleId,
        isSmsPackage = gateResult.isSmsPackage,
        smsProcessingEnabled = processingStateStore.smsProcessingEnabled.value,
        systemRedactedSensitive = systemRedactedSensitive,
    )

    /** Снять из шторки и пометить key pending — до upsert, из-за гонки с onNotificationRemoved. */
    private fun cancelPosted(notificationKey: String) {
        if (!listenerCallsAllowed()) return
        pendingListenerCancelStore.markPending(notificationKey)
        val cancelled = try {
            runListenerCommand("cancelNotification") { cancelNotification(notificationKey) }
        } catch (t: RuntimeException) {
            pendingListenerCancelStore.clearPending(notificationKey)
            throw t
        }
        if (!cancelled) pendingListenerCancelStore.clearPending(notificationKey)
    }

    /** Усыпить рейтинговое «Скрытые» и пометить key pending — до upsert, из-за гонки с onNotificationRemoved. */
    private fun snoozePosted(notificationKey: String) {
        if (!listenerCallsAllowed()) return
        pendingListenerCancelStore.markPending(notificationKey)
        val snoozed = try {
            runListenerCommand("snoozeNotification") {
                snoozeNotification(notificationKey, RATING_SNOOZE_DURATION_MS)
            }
        } catch (t: RuntimeException) {
            pendingListenerCancelStore.clearPending(notificationKey)
            throw t
        }
        if (!snoozed) pendingListenerCancelStore.clearPending(notificationKey)
    }

    /**
     * Смена суток: рейтинговый snooze вчерашних карточек становится обычным снятием.
     * Если cancel по усыплённому ключу не сработал, будим на 1 мс и снимаем на следующем posted.
     */
    private suspend fun promoteExpiredRatingSnoozes() {
        if (!listenerCallsAllowed()) return
        val keys = notificationRepository.ratingSnoozedKeysPostedBefore(
            startOfLocalDayMillis(timeProvider.nowMillis()),
        )
        for (key in keys) {
            runListenerCommand("cancelNotification") { cancelNotification(key) }
            val stillSnoozed = readListenerState("getSnoozedNotifications") { getSnoozedNotifications() }
                ?.any { it.key == key } == true
            if (stillSnoozed) {
                cancelOnNextPost.add(key)
                runListenerCommand("snoozeNotification") {
                    snoozeNotification(key, ONGOING_UNSNOOZE_DURATION_MS)
                }
            } else {
                notificationRepository.clearRatingSnoozedByKey(key)
            }
        }
    }

    /**
     * Вызов API шторки. SecurityException «unknown notification listener» глушится:
     * из корутины [applicationScope] она иначе уходит в Crashlytics как non-fatal.
     * @return false, если вызов не сделан или шторка его отклонила.
     */
    private fun runListenerCommand(what: String, block: () -> Unit): Boolean {
        if (!listenerCallsAllowed()) return false
        return try {
            block()
            true
        } catch (t: RuntimeException) {
            if (!isUnknownNotificationListener(t)) throw t
            onUnknownListener(what)
            false
        }
    }

    /**
     * Чтение шторки (active/snoozed/ranking). Любой [RuntimeException] глотаем:
     * - SecurityException «unknown notification listener» — биндинг снят (HyperOS/Android 15);
     * - «Could not read bitmap blob» — битый Icon в extras при cleanUpNotificationList
     *   на Android 8.1 (OPPO и др.); AOSP ловит только IllegalArgumentException.
     * Без снимка считаем, что siblings нет / кандидата нет — безопасный фоллбэк.
     */
    private fun <T> readListenerState(what: String, block: () -> T): T? {
        if (!listenerCallsAllowed()) return null
        return try {
            block()
        } catch (t: RuntimeException) {
            if (isUnknownNotificationListener(t)) {
                onUnknownListener(what)
            } else {
                Log.w(TAG, "$what unavailable", t)
            }
            null
        }
    }

    private fun listenerCallsAllowed(): Boolean =
        !destroyed && listenerBind != ListenerBind.Disconnected

    private fun onUnknownListener(what: String) {
        Log.w(TAG, "notification listener unbound during $what")
        listenerBind = ListenerBind.Disconnected
        scheduleListenerRebind()
    }

    private fun scheduleListenerRebind() {
        if (destroyed) return
        if (!rebindScheduled.compareAndSet(false, true)) return
        mainHandler.postDelayed(rebindRunnable, LISTENER_REBIND_DELAY_MS)
    }

    private fun rebindListenerIfNeeded() {
        if (destroyed || listenerBind == ListenerBind.Connected) return
        val component = ComponentName(this, HushboxNotificationListenerService::class.java)
        if (!isListenerAccessGranted(component)) return
        if (!rebindGate.allow(SystemClock.elapsedRealtime())) return
        Log.i(TAG, "requestRebind notification listener")
        try {
            NotificationListenerService.requestRebind(component)
        } catch (t: RuntimeException) {
            Log.w(TAG, "requestRebind failed", t)
        }
    }

    private fun isListenerAccessGranted(component: ComponentName): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            getSystemService(NotificationManager::class.java)
                ?.isNotificationListenerAccessGranted(component) == true
        } else {
            // Поле Settings.Secure скрыто в SDK; на API 26 другого способа нет.
            val enabled = Settings.Secure.getString(
                contentResolver,
                "enabled_notification_listeners",
            )
            enabled?.contains(component.flattenToString()) == true
        }
    } catch (t: RuntimeException) {
        Log.w(TAG, "listener access check failed", t)
        false
    }

    /** Peek-cancel был, но строку писать не будем — снять pending и отложенный REMOVED. */
    private fun abandonPeekCancel(notificationKey: String) {
        pendingListenerCancelStore.clearPending(notificationKey)
        pendingListenerCancelStore.takeDeferredRemoval(notificationKey)
    }

    /**
     * @return true — summary с детьми, ingest не продолжаем (pending от peek-cancel сбрасываем).
     */
    private fun skipPostedGroupSummaryIfSibling(
        sbn: StatusBarNotification,
        alreadyCancelled: Boolean,
    ): Boolean {
        if (!isGroupSummary(sbn.notification.flags)) return false
        val current = sbn.toActiveNotificationInfo()
        val active = readListenerState("activeNotifications") { activeNotifications }
        val hasSibling = current.groupKey != null && active?.any { other ->
            if (other.key == current.key || other.packageName != current.packageName) return@any false
            isSiblingGroupChild(
                current = current,
                otherKey = other.key,
                otherPackageName = other.packageName,
                otherGroupKey = other.notification.group,
                otherIsGroupSummary = isGroupSummary(other.notification.flags),
            )
        } == true
        val decision = groupSummaryIngestDecision(
            isGroupSummary = true,
            hasSibling = hasSibling,
            alreadyCancelled = alreadyCancelled,
        )
        if (!decision.skipIngest) return false
        if (decision.abandonPeekCancel) abandonPeekCancel(sbn.key)
        return true
    }

    /** Хвост peek/content-free hide: extras и гейт ещё не брали. */
    private suspend fun persistPostedTailWithoutFields(
        sbn: StatusBarNotification,
        rankingMap: RankingMap,
        isUnhideableNotification: Boolean,
        notificationCategory: String?,
    ) = persistPostedTail(
        sbn = sbn,
        rankingMap = rankingMap,
        isUnhideableNotification = isUnhideableNotification,
        isSystemPackage = null,
        notificationCategory = notificationCategory,
        fields = null,
        precomputed = null,
    )

    /**
     * Хвост после cancel (или Show): persist и вложение под [IngestLimiter].
     * [fields] == null — extras/гейт ещё не брали (peek-HIDE); собираем внутри permit.
     * [precomputed] — уже посчитанный decide для Unknown; иначе decide внутри permit.
     */
    private suspend fun persistPostedTail(
        sbn: StatusBarNotification,
        rankingMap: RankingMap,
        isUnhideableNotification: Boolean,
        isSystemPackage: Boolean?,
        notificationCategory: String?,
        fields: PostedIngestFields?,
        precomputed: NotificationIngestionUseCase.Decision?,
        keepRestoredShade: Boolean = false,
    ) {
        ingestLimiter.withPermit {
            try {
                val resolved = fields ?: collectPostedFields(
                    sbn,
                    rankingMap,
                    isUnhideableNotification,
                    isSystemPackage ?: SystemPackageResolver.isSystemPackage(
                        applicationContext,
                        sbn.packageName,
                    ),
                )
                val decision = precomputed ?: decidePosted(
                    sbn, rankingMap, resolved.gateResult, resolved.title, resolved.text, notificationCategory,
                    systemRedactedSensitive = resolved.rankingSensitive,
                )
                val toPersist = if (keepRestoredShade) decision.leavingRestoredShade() else decision
                ingestionUseCase.persist(toPersist)

                // Декод JPEG/URI — после decide/cancel: не блокирует скрытие шторки.
                if (shouldExtractAttachment(
                        resolved.gateResult.isSystemNotification,
                        resolved.title,
                        resolved.text,
                        rankingSensitive = resolved.rankingSensitive,
                    )
                ) {
                    val attachmentPath = NotificationAttachmentExtractor.extract(
                        applicationContext,
                        sbn.notification,
                        sbn.key,
                    )
                    if (attachmentPath != null) {
                        notificationRepository.updateAttachmentPathForKey(sbn.key, attachmentPath)
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "ingestPosted failed after decide/cancel key=${sbn.key}", t)
                crashReporter.recordException(t)
            } finally {
                // Сначала снимаем pending: дальнейшие onNotificationRemoved идут обычным путём.
                pendingListenerCancelStore.clearPending(sbn.key)
                pendingListenerCancelStore.takeDeferredRemoval(sbn.key)?.let { deferred ->
                    try {
                        notificationEventRecorder.recordEventForKey(
                            notificationKey = sbn.key,
                            eventType = deferred.eventType,
                            timestamp = deferred.timestamp,
                            reasonCode = deferred.reasonCode,
                        )
                    } catch (t: Throwable) {
                        Log.e(TAG, "failed to flush deferred removal key=${sbn.key}", t)
                        crashReporter.recordException(t)
                    }
                }
            }
        }
    }

    /**
     * Уже висящие ongoing (подключили VPN до старта listener-а) не приходят в onNotificationPosted,
     * пока приложение их не обновит. Проход по [activeNotifications] усыпляет их сразу.
     */
    private suspend fun snoozeVisibleOngoing() {
        if (!storageReady || !criticalCacheReady || destroyed) return
        if (shouldSkipWhilePaused(processingStateStore.enabled.value)) return
        val active = readListenerState("activeNotifications") { activeNotifications }
        val rankingMap = readListenerState("currentRanking") { currentRanking }
        val activeList = active?.toList().orEmpty()
        for (sbn in activeList) {
            if (isOwnNotification(sbn.packageName, packageName)) continue
            if (isGroupSummary(sbn.notification.flags)) {
                val current = sbn.toActiveNotificationInfo()
                val hasSibling = current.groupKey != null && activeList.any { other ->
                    if (other.key == current.key) return@any false
                    isSiblingGroupChild(
                        current = current,
                        otherKey = other.key,
                        otherPackageName = other.packageName,
                        otherGroupKey = other.notification.group,
                        otherIsGroupSummary = isGroupSummary(other.notification.flags),
                    )
                }
                if (hasSibling) continue
            }
            snoozeOngoingIfLearned(sbn, rankingMap, applySnooze = true)
        }
        // Уже усыплённые не приходят в activeNotifications — карточку всё равно пишем,
        // срок snooze при этом не сдвигаем.
        val alreadySnoozed = readListenerState("getSnoozedNotifications") { getSnoozedNotifications() }
            ?: return
        for (sbn in alreadySnoozed) {
            if (isOwnNotification(sbn.packageName, packageName)) continue
            snoozeOngoingIfLearned(sbn, rankingMap, applySnooze = false)
        }
    }

    /**
     * Кандидат уже набрал столько смахиваний, что обычное уведомление этого канала классификатор
     * отправил бы в «Скрытые». Тогда прячем статус из шторки. Пока смахиваний не было — не трогаем,
     * даже если важность канала сама по себе дала бы LOW.
     * Исключение: коррекция «Важные» держит статус в шторке, а повторный свайп снова усыпляет его
     * и возвращает карточку в «Скрытые», даже если обучение после «Важных» уже не даёт LOW.
     */
    private suspend fun snoozeOngoingIfLearned(
        sbn: StatusBarNotification,
        rankingMap: RankingMap?,
        applySnooze: Boolean,
        peekSnoozed: Boolean = false,
    ) {
        if (!criticalCacheReady || destroyed || shouldSkipWhilePaused(processingStateStore.enabled.value)) {
            if (peekSnoozed && !destroyed) releasePeekSnooze(sbn)
            return
        }
        if (!isOngoingSnoozeCandidate(sbn)) {
            if (peekSnoozed) releasePeekSnooze(sbn)
            return
        }
        val channelId = sbn.notification.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        val affinity = classifierDataRepository.getAffinity(sbn.packageName, channelId)
        val dismissals = affinity?.dismissals ?: 0.0
        val existing = notificationRepository.findLatestByKey(sbn.key)
        val swipedAgain = swipeHidesOngoingKeys.contains(sbn.key)
        val corrected = existing?.correctedPriority
        // «Важные» и повторный свайп решаются без классификатора. Упрощённый вектор ниже —
        // не полный decide() по тексту: тот начинает прятать системные ongoing, которые этот порог раньше не трогал.
        if (!ongoingNeedsClassifier(corrected, swipedAgain, dismissals)) {
            when (
                ongoingShadeDecision(
                    correctedPriority = corrected,
                    userSwipedWhileImportant = swipedAgain,
                    dismissals = dismissals,
                    classifierWouldHide = false,
                )
            ) {
                OngoingShadeDecision.SnoozeForced -> {
                    val markUnread = swipeHidesOngoingKeys.remove(sbn.key)
                    keptVisibleOngoingKeys.remove(sbn.key)
                    ongoingSnoozeCache.remember(sbn.packageName, sbn.notification.channelId)
                    // Уже усыплённый и уже «Скрытый» — не двигаем postedAt на каждом переподключении.
                    if (applySnooze || markUnread || corrected != Priority.LOW) {
                        writeOngoingHiddenCard(sbn, rankingMap, existing, markUnread || corrected != Priority.LOW)
                    }
                    if (!applySnooze || peekSnoozed) return
                    Log.i(TAG, "snooze ongoing key=${sbn.key}")
                    runListenerCommand("snoozeNotification") {
                        snoozeNotification(sbn.key, ONGOING_SNOOZE_DURATION_MS)
                    }
                }
                OngoingShadeDecision.Leave -> {
                    ongoingSnoozeCache.forget(sbn.packageName, sbn.notification.channelId)
                    if (shouldKeepOngoingVisible(corrected)) {
                        keptVisibleOngoingKeys.add(sbn.key)
                    } else {
                        keptVisibleOngoingKeys.remove(sbn.key)
                    }
                    if (peekSnoozed) releasePeekSnooze(sbn)
                }
                OngoingShadeDecision.SnoozeLearned -> Unit
            }
            return
        }
        keptVisibleOngoingKeys.remove(sbn.key)
        // Уже усыплённый и уже записанный — не двигаем postedAt на каждом переподключении listener-а.
        if (!applySnooze && existing != null) {
            ongoingSnoozeCache.remember(sbn.packageName, sbn.notification.channelId)
            return
        }
        val features = simplifiedOngoingFeatures(sbn, rankingMap, channelId)
        val classified = NotificationClassifier.decidePostedNotification(
            features = features,
            weights = classifierDataRepository.getWeights(),
            affinity = affinity,
            rulePriority = null,
            pairWeights = classifierDataRepository.getPairWeights(sbn.packageName, channelId),
        )
        if (
            ongoingShadeDecision(
                correctedPriority = corrected,
                userSwipedWhileImportant = false,
                dismissals = dismissals,
                classifierWouldHide = classified.shouldHide,
            ) != OngoingShadeDecision.SnoozeLearned
        ) {
            ongoingSnoozeCache.forget(sbn.packageName, sbn.notification.channelId)
            if (peekSnoozed) releasePeekSnooze(sbn)
            return
        }
        ongoingSnoozeCache.remember(sbn.packageName, sbn.notification.channelId)
        ShadeAppIconCache.remember(applicationContext, sbn.packageName, sbn.notification.smallIcon)
        val (extractedTitle, extractedText, _) = extractPostedTitleText(
            sbn,
            rankingMap?.let { rankingHasSensitiveContent(it, sbn.key) } ?: false,
        )
        val content = ongoingCardContent(
            extractedTitle = extractedTitle,
            extractedText = extractedText,
            existingTitle = existing?.title,
            existingText = existing?.text,
            packageName = sbn.packageName,
            appLabel = ShadeAppIconCache.label(sbn.packageName),
        )
        if (content != null) {
            val (title, text) = content
            val now = timeProvider.nowMillis()
            try {
                ingestionUseCase.persist(
                    ongoingDecision(
                        sbn = sbn,
                        title = title,
                        text = text,
                        features = features,
                        score = classified.score,
                        priority = classified.priority,
                        shouldHide = classified.shouldHide,
                    ),
                )
                val created = notificationRepository.findLatestByKey(sbn.key)
                if (created != null && shouldUnreadOngoingArrival(existing, created.isRead, now)) {
                    notificationRepository.markUnread(created.id)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "persist snoozed ongoing failed key=${sbn.key}", t)
                crashReporter.recordException(t)
            }
        }
        if (!applySnooze || peekSnoozed) return
        Log.i(TAG, "snooze ongoing key=${sbn.key}")
        runListenerCommand("snoozeNotification") {
            snoozeNotification(sbn.key, ONGOING_SNOOZE_DURATION_MS)
        }
    }

    /**
     * Уже выученный канал: snooze на потоке колбэка, до Room. Extras читаем только при попадании
     * в кэш — обычные уведомления этот путь не задевает. Звонок, будильник, медиа и full-screen
     * не усыпляем, даже если канал когда-то прятали.
     */
    private fun peekSnoozeOngoing(sbn: StatusBarNotification): Boolean {
        if (destroyed || isOwnNotification(sbn.packageName, packageName)) return false
        val notification = sbn.notification
        val channelId = notification.channelId
        if (!ongoingSnoozeCache.isProcessingEnabled()) return false
        if (!ongoingSnoozeCache.contains(sbn.packageName, channelId)) return false
        val emergency = criticalCacheReady &&
            criticalPackageRepository.cachedLookup(sbn.packageName) == CriticalAppType.EMERGENCY
        if (emergency) {
            ongoingSnoozeCache.forget(sbn.packageName, channelId)
            return false
        }
        val templateClassName = notification.extras?.getString(NOTIFICATION_EXTRA_TEMPLATE)
        if (
            !shouldPeekSnoozeOngoing(
                cachedChannel = true,
                processingEnabled = true,
                isUnhideableNotification = isUnhideable(notification.flags),
                isCall = isCallNotification(notification.category, templateClassName),
                isAlarm = isAlarmNotification(notification.category),
                isMedia = isMediaNotification(
                    category = notification.category,
                    hasMediaSession = notification.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true,
                    templateClassName = templateClassName,
                ),
                isEmergencyPackage = false,
                hasFullScreenIntent = notification.fullScreenIntent != null,
            )
        ) {
            return false
        }
        Log.i(TAG, "peek snooze ongoing key=${sbn.key}")
        return runListenerCommand("snoozeNotification") {
            snoozeNotification(sbn.key, ONGOING_SNOOZE_DURATION_MS)
        }
    }

    /** Холодный peek усыпил ключ, а повторный разбор его не подтвердил — вернуть в шторку. */
    private fun releaseColdPeek(sbn: StatusBarNotification) {
        if (!peekSnoozedKeys.remove(sbn.key)) return
        releasePeekSnooze(sbn)
    }

    private fun releasePeekSnooze(sbn: StatusBarNotification) {
        Log.i(TAG, "release peek snooze key=${sbn.key}")
        runListenerCommand("snoozeNotification") {
            snoozeNotification(sbn.key, ONGOING_UNSNOOZE_DURATION_MS)
        }
    }

    /**
     * Карточка снова в «Скрытых», без второй строки: обновление текста (скорость VPN) не должно
     * сбросить коррекцию. [markUnread] — свайп или смена приоритета. Давнее прочитанное появление
     * того же статуса зажигается отдельно, короткое обновление уже прочитанной карточки — нет.
     */
    private suspend fun writeOngoingHiddenCard(
        sbn: StatusBarNotification,
        rankingMap: RankingMap?,
        existing: NotificationEntity?,
        markUnread: Boolean,
    ) {
        val now = timeProvider.nowMillis()
        ShadeAppIconCache.remember(applicationContext, sbn.packageName, sbn.notification.smallIcon)
        val (extractedTitle, extractedText, _) = extractPostedTitleText(
            sbn,
            rankingMap?.let { rankingHasSensitiveContent(it, sbn.key) } ?: false,
        )
        val content = ongoingCardContent(
            extractedTitle = extractedTitle,
            extractedText = extractedText,
            existingTitle = existing?.title,
            existingText = existing?.text,
            packageName = sbn.packageName,
            appLabel = ShadeAppIconCache.label(sbn.packageName),
        )
        if (existing != null) {
            if (markUnread) {
                notificationRepository.reopenOngoingAsHidden(existing.id, now)
            } else if (shouldUnreadOngoingArrival(existing, storedIsRead = true, now)) {
                notificationRepository.markUnread(existing.id)
            }
            if (content != null) {
                notificationRepository.refreshOngoingContent(existing.id, content.first, content.second, now)
            }
            return
        }
        if (content == null) return
        val (title, text) = content
        val channelId = sbn.notification.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        try {
            ingestionUseCase.persist(
                ongoingDecision(
                    sbn = sbn,
                    title = title,
                    text = text,
                    features = simplifiedOngoingFeatures(sbn, rankingMap, channelId),
                    score = null,
                    priority = Priority.LOW,
                    shouldHide = true,
                ),
            )
            val created = notificationRepository.findLatestByKey(sbn.key) ?: return
            notificationRepository.reopenOngoingAsHidden(created.id, now)
        } catch (t: Throwable) {
            Log.e(TAG, "persist forced-hidden ongoing failed key=${sbn.key}", t)
            crashReporter.recordException(t)
        }
    }

    private fun simplifiedOngoingFeatures(
        sbn: StatusBarNotification,
        rankingMap: RankingMap?,
        channelId: String,
    ): NotificationFeatureEntity = NotificationFeatureEntity(
        notificationId = 0,
        appCategory = AppCategoryResolver.resolve(applicationContext, sbn.packageName),
        channelId = channelId,
        channelImportance = rankingMap?.let { resolveChannel(it, sbn.key)?.importance },
        hasSensitiveKeyword = false,
        hourOfDay = 0,
    )

    private fun ongoingDecision(
        sbn: StatusBarNotification,
        title: String?,
        text: String?,
        features: NotificationFeatureEntity,
        score: Double?,
        priority: Priority?,
        shouldHide: Boolean,
    ): NotificationIngestionUseCase.Decision = NotificationIngestionUseCase.Decision(
        notificationKey = sbn.key,
        packageName = sbn.packageName,
        // Время скрытия, а не исходный postTime: иначе VPN со вчера не попадёт
        // во вкладку «Скрытые» (она показывает только текущие сутки).
        postedAt = timeProvider.nowMillis(),
        title = title,
        text = text,
        isSystemNotification = false,
        isWhitelisted = false,
        isBlacklisted = false,
        attachmentPath = null,
        ruleId = null,
        features = features,
        score = score,
        priority = priority,
        quietModeMuted = false,
        shouldHide = shouldHide,
    )

    /** Смахнутый ongoing, который держала коррекция «Важные», сразу возвращаем в «Скрытые» и усыпляем, если он уже снова в шторке. */
    private suspend fun returnOngoingToHiddenIfImportant(sbn: StatusBarNotification, timestamp: Long) {
        val existing = notificationRepository.findLatestByKey(sbn.key)
        val swiped = swipeHidesOngoingKeys.contains(sbn.key)
        if (existing == null || (!swiped && existing.correctedPriority != Priority.IMPORTANT)) return
        swipeHidesOngoingKeys.add(sbn.key)
        keptVisibleOngoingKeys.remove(sbn.key)
        notificationRepository.reopenOngoingAsHidden(existing.id, timestamp)
        snoozeActiveOngoing(sbn.key)
    }

    private fun snoozeActiveOngoing(key: String) {
        val posted = readListenerState("activeNotifications") { activeNotifications }
            ?.firstOrNull { it.key == key }
            ?.takeIf { isOngoingSnoozeCandidate(it) }
            ?: return
        ShadeAppIconCache.remember(applicationContext, posted.packageName, posted.notification.smallIcon)
        Log.i(TAG, "snooze ongoing key=$key")
        runListenerCommand("snoozeNotification") {
            snoozeNotification(key, ONGOING_SNOOZE_DURATION_MS)
        }
    }

    /** Обычное уведомление снимаем. Ongoing snooze-кандидат cancel не берёт — усыпляем. */
    private fun hidePostedFromShade(key: String) {
        val posted = readListenerState("activeNotifications") { activeNotifications }
            ?.firstOrNull { it.key == key }
        if (posted != null && isOngoingSnoozeCandidate(posted)) {
            ShadeAppIconCache.remember(applicationContext, posted.packageName, posted.notification.smallIcon)
            ongoingSnoozeCache.remember(posted.packageName, posted.notification.channelId)
            runListenerCommand("snoozeNotification") {
                snoozeNotification(key, ONGOING_SNOOZE_DURATION_MS)
            }
        } else {
            runListenerCommand("cancelNotification") { cancelNotification(key) }
        }
    }

    /**
     * Отдельного unsnooze у [NotificationListenerService] нет. Короткий повторный snooze
     * переписывает срок, и система почти сразу шлёт обычный onNotificationPosted.
     * Текст обычного уведомления запоминаем до этого posted: кэш канала иначе усыпит его снова.
     * Ключ, которого нет среди усыплённых, не трогаем: иначе «в важные» мигнёт чужое уведомление.
     */
    private fun releaseOngoingSnooze(key: String) {
        val posted = readListenerState("getSnoozedNotifications") { getSnoozedNotifications() }
            ?.firstOrNull { it.key == key }
            ?: return
        if (!isOngoingSnoozeCandidate(posted)) {
            val extras = posted.notification.extras
            restoredShadeKeys.remember(
                key,
                extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                extras.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            )
        }
        ongoingSnoozeCache.forget(posted.packageName, posted.notification.channelId)
        runListenerCommand("snoozeNotification") {
            snoozeNotification(key, ONGOING_UNSNOOZE_DURATION_MS)
        }
    }

    /** После перезапуска процесса возвращённые «Важные» снова не усыпляем, пока текст тот же. */
    private suspend fun hydrateRestoredShadeKeys() {
        val rows = notificationRepository.importantCorrectionShadeRows()
        for (row in rows) {
            restoredShadeKeys.rememberIfAbsent(row.notificationKey, row.title, row.text)
        }
    }

    /** Смахнутый ongoing без строки в базе всё равно должен сдвинуть affinity канала. */
    private suspend fun noteOngoingUserSignal(
        sbn: StatusBarNotification,
        eventType: NotificationEventType,
        timestamp: Long,
    ) {
        if (!isClassifierTrainingEvent(eventType)) return
        val channelId = sbn.notification.channelId ?: AppAffinityEntity.UNKNOWN_CHANNEL_ID
        if (eventType == NotificationEventType.DISMISSED) {
            classifierDataRepository.incrementAffinityDismiss(sbn.packageName, channelId, timestamp)
        } else {
            classifierDataRepository.incrementAffinityOpen(sbn.packageName, channelId, timestamp)
        }
    }

    private fun isOngoingSnoozeCandidate(sbn: StatusBarNotification): Boolean {
        if (!criticalCacheReady) return false
        val notification = sbn.notification
        // Флаги без extras. Обычное уведомление не распаковываем на пути к cancel.
        if (!isUnhideable(notification.flags)) return false
        val templateClassName = notification.extras?.getString(NOTIFICATION_EXTRA_TEMPLATE)
        return isOngoingSnoozeCandidate(
            isUnhideableNotification = isUnhideable(notification.flags),
            isCall = isCallNotification(notification.category, templateClassName),
            isAlarm = isAlarmNotification(notification.category),
            isMedia = isMediaNotification(
                category = notification.category,
                hasMediaSession = notification.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true,
                templateClassName = templateClassName,
            ),
            isEmergencyPackage = criticalPackageRepository.cachedLookup(sbn.packageName) == CriticalAppType.EMERGENCY,
            hasFullScreenIntent = notification.fullScreenIntent != null,
        )
    }

    override fun onNotificationRemoved(
        sbn: StatusBarNotification,
        rankingMap: RankingMap,
        reason: Int,
    ) {
        if (!storageReady) {
            if (!destroyed) enqueueUntilReady(PendingListenerEvent.Removed(sbn, rankingMap, reason))
            return
        }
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
        val eventType = removalReasonToEventType(reason)
        val timestamp = timeProvider.nowMillis()
        val ongoingCandidate = isOngoingSnoozeCandidate(sbn)
        // До корутины: повторный пост (VPN обновляет скорость сразу после свайпа) должен увидеть флаг.
        if (
            ongoingCandidate &&
            eventType == NotificationEventType.DISMISSED &&
            keptVisibleOngoingKeys.remove(sbn.key)
        ) {
            swipeHidesOngoingKeys.add(sbn.key)
            // Повторный пост приходит сразу после свайпа — канал уже должен быть в peek-кэше.
            ongoingSnoozeCache.remember(sbn.packageName, sbn.notification.channelId)
        }
        applicationScope.launch {
            // Ранний cancelNotification до upsert: REMOVED может прийти, пока строки ещё нет —
            // откладываем запись события до flush в ingestPosted после persist.
            if (pendingListenerCancelStore.deferRemovalIfPending(sbn.key, eventType, timestamp, reason)) {
                return@launch
            }
            val (title, text, redacted) = extractPostedTitleText(
                sbn,
                rankingHasSensitiveContent(rankingMap, sbn.key),
            )
            val recorded = notificationRepository.recordEventForKey(
                notificationKey = sbn.key,
                eventType = eventType,
                timestamp = timestamp,
                reasonCode = reason,
                contentMatch = removalContentMatchOrNull(
                    isGroupSummary = isGroupSummary(sbn.notification.flags),
                    systemRedacted = redacted,
                    packageName = sbn.packageName,
                    title = title,
                    text = text,
                ),
            )
            if (recorded == null) {
                if (ongoingCandidate) noteOngoingUserSignal(sbn, eventType, timestamp)
                return@launch
            }
            if (ongoingCandidate && eventType == NotificationEventType.DISMISSED) {
                returnOngoingToHiddenIfImportant(sbn, timestamp)
            }
            if (!isClassifierTrainingEvent(eventType)) return@launch
            val features = classifierDataRepository.getFeatures(recorded.notificationId)
            classifierFeedback.applyForEvent(
                recorded.notificationId,
                recorded.packageName,
                features,
                eventType,
                timestamp,
            )
        }
    }

    private enum class ListenerBind { Pending, Connected, Disconnected }

    private sealed interface PendingListenerEvent {
        data class Posted(val sbn: StatusBarNotification, val rankingMap: RankingMap) : PendingListenerEvent
        data class Removed(
            val sbn: StatusBarNotification,
            val rankingMap: RankingMap,
            val reason: Int,
        ) : PendingListenerEvent
        data class InterruptionFilter(val interruptionFilter: Int) : PendingListenerEvent
    }

    companion object {
        private const val TAG = "HushboxNls"
        /** Потолок очереди на время Keystore/Room, чтобы зависший bind не копил шторку без границ. */
        private const val MAX_PENDING_EVENTS = 64
    }
}

/**
 * Без `reason` Android не даёт различить «пользователь открыл» (`REASON_CLICK`) и «пользователь
 * смахнул» (`REASON_CANCEL`) — а без этого различения implicit-обучение в Фазе 3 нереализуемо.
 * `REASON_GROUP_SUMMARY_CANCELED` приравнивается к `REASON_CANCEL` — сводное уведомление группы
 * система убирает по свайпу того же summary-элемента, это тот же пользовательский свайп, просто
 * применённый ко всей группе разом. `REASON_CANCEL_ALL` — кнопка «Закрыть»/крестик в шторке,
 * снимающая все уведомления разом; по смыслу это массовый dismiss. Остальные reason-коды
 * (приложение само убрало уведомление, канал забанен и т.п.) не несут сигнала о намерении
 * пользователя — пишем как раньше обобщённый `REMOVED`.
 */
/**
 * Запасной поиск карточки при снятии. Сводка группы своего события не даёт.
 * Спрятанный системой текст тоже: заглушка совпала бы у разных уведомлений, а приём таких
 * постов их не склеивает.
 */
internal fun removalContentMatchOrNull(
    isGroupSummary: Boolean,
    systemRedacted: Boolean,
    packageName: String,
    title: String?,
    text: String?,
): RemovalContentMatch? {
    if (isGroupSummary || systemRedacted) return null
    val match = RemovalContentMatch(packageName, title, text)
    return match.takeIf { it.isUsable() }
}

internal fun removalReasonToEventType(reason: Int): NotificationEventType = when (reason) {
    NotificationListenerService.REASON_CLICK -> NotificationEventType.OPENED
    NotificationListenerService.REASON_CANCEL,
    NotificationListenerService.REASON_CANCEL_ALL,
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
 * Сутки, на которые [NotificationListenerService.snoozeNotification] прячет несмахиваемый статус.
 * Дольше ставить нельзя в обход часов: слишком большой срок переполняет сумму с текущим временем,
 * и шторка показывает уведомление сразу. Пока срок не вышел, повторный notify того же ключа в
 * шторку не попадает; когда срок выйдет, придёт обычный onNotificationPosted и статус усыпляется снова.
 */
internal const val ONGOING_SNOOZE_DURATION_MS = 24L * 60 * 60 * 1000

/** Начало текущих локальных суток в epoch millis. */
internal fun startOfLocalDayMillis(nowMillis: Long): Long {
    val zone = java.time.ZoneId.systemDefault()
    return java.time.Instant.ofEpochMilli(nowMillis)
        .atZone(zone)
        .toLocalDate()
        .atStartOfDay(zone)
        .toInstant()
        .toEpochMilli()
}

/**
 * Повторный snooze на 1 мс: API listener-а не умеет снимать snooze, но умеет заменить срок.
 * Система почти сразу возвращает уведомление обычным onNotificationPosted.
 */
internal const val ONGOING_UNSNOOZE_DURATION_MS = 1L

/** Ручная коррекция «Важные» отменяет snooze постоянного статуса, пока пользователь снова его не смахнёт. */
internal fun shouldKeepOngoingVisible(correctedPriority: Priority?): Boolean =
    correctedPriority == Priority.IMPORTANT

/** Что сделать с постоянным статусом, который [NotificationListenerService.cancelNotification] не снимает. */
internal enum class OngoingShadeDecision {
    /** Оставить в шторке. */
    Leave,

    /** Усыпить: канал уже смахивали, и классификатор скрыл бы обычное уведомление. */
    SnoozeLearned,

    /** Усыпить: пользователь явно вернул статус в «Скрытые» (повторный свайп или коррекция LOW). */
    SnoozeForced,
}

/**
 * «Важные» держат статус в шторке. Повторный свайп и коррекция LOW прячут его снова,
 * даже если обучение после «Важных» уже не даёт LOW. Иначе — прежний порог смахиваний.
 */
internal fun ongoingShadeDecision(
    correctedPriority: Priority?,
    userSwipedWhileImportant: Boolean,
    dismissals: Double,
    classifierWouldHide: Boolean,
): OngoingShadeDecision {
    if (userSwipedWhileImportant || correctedPriority == Priority.LOW) {
        return OngoingShadeDecision.SnoozeForced
    }
    if (shouldKeepOngoingVisible(correctedPriority)) return OngoingShadeDecision.Leave
    if (!ongoingLearnedHide(dismissals, classifierWouldHide)) return OngoingShadeDecision.Leave
    return OngoingShadeDecision.SnoozeLearned
}

/**
 * Пауза, после которой повторный пост уже спрятанного постоянного статуса считается новым
 * появлением в «Скрытых», а не обновлением текста. Короче этого окна прочитанная карточка
 * остаётся прочитанной: скорость VPN и похожие счётчики не зажигают точку заново.
 */
internal const val ONGOING_SAME_ARRIVAL_WINDOW_MS = 15L * 60 * 1000

/** Уже лежит в «Скрытых»: ручная коррекция важнее снимка классификатора. */
internal fun ongoingCardAlreadyHidden(corrected: Priority?, classified: Priority?): Boolean =
    (corrected ?: classified) == Priority.LOW

/**
 * Прочитанный постоянный статус снова пишется в «Скрытые».
 * `existing == null` и строка всё равно прочитана — upsert склеил новый ключ с другой карточкой
 * того же текста; её прочитанность этому появлению не принадлежит.
 * Уже скрытая и недавно прочитанная строка не сбрасывается: это обновление того же появления.
 */
internal fun shouldUnreadOngoingArrival(
    existing: NotificationEntity?,
    storedIsRead: Boolean,
    now: Long,
): Boolean {
    if (existing == null) return storedIsRead
    if (!existing.isRead) return false
    if (!ongoingCardAlreadyHidden(existing.correctedPriority, existing.classifiedPriority)) return false
    return now - existing.postedAt > ONGOING_SAME_ARRIVAL_WINDOW_MS
}

/** Классификатор нужен только пока нет явной коррекции и свайпа, но смахивания канала уже были. */
internal fun ongoingNeedsClassifier(
    correctedPriority: Priority?,
    userSwipedWhileImportant: Boolean,
    dismissals: Double,
): Boolean = !userSwipedWhileImportant &&
    correctedPriority != Priority.LOW &&
    correctedPriority != Priority.IMPORTANT &&
    dismissals > 0.0

/**
 * Ключ extras с именем класса стиля (`android.app.Notification$CallStyle` и т.п.).
 * [Notification.EXTRA_TEMPLATE] в SDK скрыт, строка стабильна с API 21.
 */
internal const val NOTIFICATION_EXTRA_TEMPLATE = "android.template"

/**
 * Android документирует, что [NotificationListenerService.cancelNotification] не действует на
 * уведомления с FLAG_ONGOING_EVENT/FLAG_NO_CLEAR (USB-debugging, VPN-статус, foreground-service
 * и т.п.) — вызов молча ничего не делает. Такие статусы усыпляет [HushboxNotificationListenerService],
 * когда пользователь уже смахивал этот канал и классификатор скрыл бы обычное уведомление
 * с той же историей. Карточка при этом пишется в «Скрытые» и «Историю». До порога статус
 * остаётся в шторке и в базу не пишется. Исключения (звонок, будильник, медиа, WEA,
 * fullScreenIntent) идут прежним путём.
 */
internal fun isUnhideable(flags: Int): Boolean =
    (flags and android.app.Notification.FLAG_ONGOING_EVENT) != 0 ||
        (flags and android.app.Notification.FLAG_NO_CLEAR) != 0

/**
 * Несмахиваемый статус можно прятать после обучения. Не входят звонок (включая экстренный),
 * будильник, медиасессия, экстренное оповещение оператора и уведомление с полноэкранным интентом.
 * Свой пакет отсекается раньше, в [isOwnNotification]. Само усыпление — только когда
 * [ongoingLearnedHide] подтвердил порог смахиваний.
 */
internal fun isOngoingSnoozeCandidate(
    isUnhideableNotification: Boolean,
    isCall: Boolean,
    isAlarm: Boolean,
    isMedia: Boolean,
    isEmergencyPackage: Boolean,
    hasFullScreenIntent: Boolean,
): Boolean = isUnhideableNotification &&
    !isCall &&
    !isAlarm &&
    !isMedia &&
    !isEmergencyPackage &&
    !hasFullScreenIntent

/**
 * Мгновенный snooze постоянного статуса до Room: канал уже усыпляли, перехват включён,
 * и этот пост не звонок, не будильник, не медиа и не full-screen.
 */
internal fun shouldPeekSnoozeOngoing(
    cachedChannel: Boolean,
    processingEnabled: Boolean,
    isUnhideableNotification: Boolean,
    isCall: Boolean,
    isAlarm: Boolean,
    isMedia: Boolean,
    isEmergencyPackage: Boolean,
    hasFullScreenIntent: Boolean,
): Boolean = cachedChannel &&
    processingEnabled &&
    isOngoingSnoozeCandidate(
        isUnhideableNotification = isUnhideableNotification,
        isCall = isCall,
        isAlarm = isAlarm,
        isMedia = isMedia,
        isEmergencyPackage = isEmergencyPackage,
        hasFullScreenIntent = hasFullScreenIntent,
    )

/**
 * Тот же порог, что у обычного уведомления: классификатор уже поставил бы LOW (`shouldHide`).
 * Ноль смахиваний не считается — важность канала сама по себе постоянный статус не прячет.
 */
internal fun ongoingLearnedHide(userDismissals: Double, classifierWouldHide: Boolean): Boolean =
    userDismissals > 0.0 && classifierWouldHide

/** [Notification.CATEGORY_CALL] или стиль CallStyle — активный вызов, в том числе в экстренную службу. */
internal fun isCallNotification(category: String?, templateClassName: String?): Boolean =
    category == Notification.CATEGORY_CALL || templateClassName?.endsWith("CallStyle") == true

internal fun isAlarmNotification(category: String?): Boolean =
    category == Notification.CATEGORY_ALARM

/** Транспорт, медиасессия или MediaStyle — кнопки плеера в шторке. */
internal fun isMediaNotification(
    category: String?,
    hasMediaSession: Boolean,
    templateClassName: String?,
): Boolean = category == Notification.CATEGORY_TRANSPORT ||
    hasMediaSession ||
    templateClassName?.contains("MediaStyle") == true ||
    templateClassName?.endsWith("DecoratedMediaCustomViewStyle") == true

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
 * `!isCriticalPackage` исключает предустановленные OEM-приложения календаря/SMS/телефона/банкинга/аутентификаторов:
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

/** Системный "Не беспокоить" считается включённым при любом Interruption Filter, кроме "разрешать
 *  всё" — см. [HushboxNotificationListenerService.onInterruptionFilterChanged]/[QuietModeStateStore.syncSystemDnd]. */
internal fun isSystemDndOn(interruptionFilter: Int): Boolean =
    interruptionFilter != NotificationListenerService.INTERRUPTION_FILTER_ALL

/** Тело [HushboxNotificationListenerService.onInterruptionFilterChanged], вынесенное в отдельную
 *  функцию ради юнит-теста (сам сервис создаётся системой, а не Hilt-графом под Robolectric). */
internal fun applySystemDndSync(quietModeStateStore: QuietModeStateStore, interruptionFilter: Int) {
    if (!quietModeStateStore.syncSystemDnd.value) return
    if (isSystemDndOn(interruptionFilter)) quietModeStateStore.enableManual() else quietModeStateStore.disableManual()
}

/**
 * Картинка из extras не извлекается для системных уведомлений (им не нужна карточка с превью)
 * и когда Android скрыл title/text как sensitive (Ranking.hasSensitiveContent) — иначе OTP/скрин чата осядет в
 * `files/attachments/`, хотя текст уже стёрт.
 */
internal fun shouldExtractAttachment(
    isSystemNotification: Boolean,
    title: String?,
    text: String?,
    rankingSensitive: Boolean = false,
): Boolean =
    !isSystemNotification && !rankingSensitive && !NotificationRedaction.isHidden(title, text)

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

/** Тот же предикат, что в [hasSiblingGroupChildren] — по полям, без промежуточного списка. */
internal fun isSiblingGroupChild(
    current: GroupNotificationInfo,
    otherKey: String,
    otherPackageName: String,
    otherGroupKey: String?,
    otherIsGroupSummary: Boolean,
): Boolean =
    current.groupKey != null &&
        otherKey != current.key &&
        otherPackageName == current.packageName &&
        otherGroupKey == current.groupKey &&
        !otherIsGroupSummary

/**
 * true, если среди активных уведомлений есть настоящий (не-summary) дочерний элемент той же
 * группы того же приложения — тогда summary из [current] избыточен и его можно проигнорировать
 * (см. [isGroupSummary] в onNotificationPosted). Если детей нет, summary — единственное
 * представление события и должен быть обработан как обычное уведомление.
 */
internal fun hasSiblingGroupChildren(
    current: GroupNotificationInfo,
    active: List<GroupNotificationInfo>,
): Boolean = active.any { other ->
    isSiblingGroupChild(
        current = current,
        otherKey = other.key,
        otherPackageName = other.packageName,
        otherGroupKey = other.groupKey,
        otherIsGroupSummary = other.isGroupSummary,
    )
}

/** Решение после проверки siblings: пропустить ingest и/или сбросить peek-pending. */
internal data class GroupSummaryIngestDecision(
    val skipIngest: Boolean,
    val abandonPeekCancel: Boolean,
)

internal fun groupSummaryIngestDecision(
    isGroupSummary: Boolean,
    hasSibling: Boolean,
    alreadyCancelled: Boolean,
): GroupSummaryIngestDecision {
    if (!isGroupSummary || !hasSibling) {
        return GroupSummaryIngestDecision(skipIngest = false, abandonPeekCancel = false)
    }
    return GroupSummaryIngestDecision(skipIngest = true, abandonPeekCancel = alreadyCancelled)
}

