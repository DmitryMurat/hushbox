package com.hushbox.app.ui
import com.hushbox.app.data.local.contentTemplatePromoter

import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepository
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.DateChangeSignal
import com.hushbox.app.notification.NotificationCancellationBus
import com.hushbox.app.notification.NotificationCardActionsUseCase
import com.hushbox.app.notification.NoOpStatusNotifierRefresher
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.NotificationEventRecorder
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.di.SnoozeAlarmScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private suspend fun StateFlow<LoadState<List<NotificationListItem>>>.firstList(
    predicate: (List<NotificationListItem>) -> Boolean,
): List<NotificationListItem> =
    (first { it is LoadState.Loaded && predicate(it.value) } as LoadState.Loaded).value

/**
 * Регрессия для бага: affinity на экране отладки не пересчитывался после дисмисса уведомления
 * (особенно свайпа с экрана блокировки), потому что читался разовым запросом, подмешиваемым
 * только при переэмиссии Flow уведомлений, а дисмисс не трогает таблицу `notifications`.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationFeedViewModelTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var eventRepository: NotificationEventRepository
    private lateinit var classifierDataRepository: ClassifierDataRepository
    private lateinit var classifierFeedback: ClassifierFeedbackUseCase
    private lateinit var eventRecorder: NotificationEventRecorder
    private lateinit var cardActions: NotificationCardActionsUseCase
    private lateinit var criticalPackageRepository: CriticalPackageRepository
    private lateinit var appWhitelistRuleRepository: AppWhitelistRuleRepository
    private lateinit var viewModel: NotificationFeedViewModel
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var cancellationBus: NotificationCancellationBus

    // viewModelScope runs on Dispatchers.Main, so it must share its scheduler with runTest's
    // virtual time — otherwise runTest's auto-advance never drives the ViewModel's coroutines
    // and .first { ... } on its StateFlows hangs for real wall-clock time until the test timeout.
    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            // Room's default invalidation-tracker executor is a real background thread that can
            // outlive the test's Robolectric sandbox; forcing it synchronous avoids that race.
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        classifierDataRepository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
        database.notificationEventDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            database.contentAffinityDao(),
        )
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierDataRepository,
        )
        classifierFeedback = ClassifierFeedbackUseCase(repository, NotificationEventRepositoryImpl(database.notificationEventDao()), classifierDataRepository, database.contentTemplatePromoter(), database)
        eventRecorder = NotificationEventRecorder(repository, classifierDataRepository, classifierFeedback)
        eventRepository = NotificationEventRepositoryImpl(database.notificationEventDao())
        criticalPackageRepository = CriticalPackageRepositoryImpl(database.criticalPackageDao())
        appWhitelistRuleRepository = AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Робелектрик может переиспользовать один и тот же файл SharedPreferences между тестовыми
        // методами — без явной очистки значение "enabled" протекало бы из предыдущего теста.
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        processingStateStore = ProcessingStateStore(context)
        cancellationBus = NotificationCancellationBus()
        val snoozeAlarmScheduler = SnoozeAlarmScheduler(context, repository, CoroutineScope(SupervisorJob()))
        cardActions = NotificationCardActionsUseCase(repository, classifierDataRepository, classifierFeedback, cancellationBus, snoozeAlarmScheduler, com.hushbox.app.widget.NoOpWidgetUpdater, NoOpStatusNotifierRefresher)
        viewModel = NotificationFeedViewModel(
            repository,
            classifierDataRepository,
            eventRepository,
            cardActions,
            NotificationEnricher(classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, context, CoroutineScope(mainDispatcher)),
            DateChangeSignal(),
            context,
        )
    }

    @After
    fun tearDown() {
        // viewModelScope переживает тест (stateIn с WhileSubscribed держит коллектор живым), и без
        // явной отмены его корутины падают асинхронно уже во время выполнения последующих тестов —
        // Robolectric-тесты этого модуля выполняются в одной JVM.
        viewModel.viewModelScope.cancel()
        // cancel() only marks the jobs; their suspended collectors resume (and finish unwinding)
        // only once something drives mainDispatcher's scheduler. Without this, that resumption is
        // never delivered and can surface later as an uncaught exception in an unrelated test.
        mainDispatcher.scheduler.advanceUntilIdle()
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `affinity update without a notifications table write is reflected in the list`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        val initial = viewModel.notifications.firstList { it.isNotEmpty() }
        assertEquals(null, initial.single().affinityScore)

        // Simulates the dismiss path (NotificationEventRecorder.recordEventForKey, called from
        // HushboxNotificationListenerService in production): only app_affinity is written, the
        // notifications row itself is left untouched.
        eventRecorder.recordEventForKey("key-1", NotificationEventType.DISMISSED, timestamp = 1_000)

        val updated = viewModel.notifications.firstList { it.single().affinityScore != null }
        assertEquals(0.0, updated.single().affinityScore)
    }

    @Test
    fun `multiple affinity updates for the same package keep refreshing the score`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        viewModel.notifications.firstList { it.isNotEmpty() }

        eventRecorder.recordEventForKey("key-1", NotificationEventType.DISMISSED, timestamp = 1_000)
        viewModel.notifications.firstList { it.singleOrNull()?.affinityScore == 0.0 }

        repository.upsert(sampleNotification(key = "key-2", packageName = "com.example.app"))
        viewModel.notifications.firstList { it.size == 2 }
        eventRecorder.recordEventForKey("key-2", NotificationEventType.OPENED, timestamp = 2_000)

        // Ровно 0.5 не гарантировано: opens/dismissals decay-ятся друг относительно друга по
        // прошедшему времени между событиями (см. AffinityDecay), поэтому сравнение с допуском.
        val updated = viewModel.notifications.firstList { list -> list.all { kotlin.math.abs(it.affinityScore!! - 0.5) < 0.0001 } }
        val affinities = updated.associate { it.notification.notificationKey to it.affinityScore }
        assertEquals(0.5, affinities.getValue("key-1")!!, 0.0001)
        assertEquals(0.5, affinities.getValue("key-2")!!, 0.0001)
    }

    @Test
    fun `notifications from a previous calendar day are filtered out of the main list`() = runTest(mainDispatcher) {
        val now = System.currentTimeMillis()
        repository.upsert(sampleNotification(key = "recent", packageName = "com.example.app", postedAt = now))
        repository.upsert(
            sampleNotification(
                key = "stale",
                packageName = "com.example.app",
                postedAt = now - 25 * 60 * 60 * 1000L,
            ),
        )

        val list = viewModel.notifications.firstList { it.isNotEmpty() }
        assertEquals(listOf("recent"), list.map { it.notification.notificationKey })
    }

    /**
     * Регрессия для бага: после перехода 23:59 → 00:00 главный экран («Сегодня»/шторка) оставался
     * на вчерашних данных, пока не происходила хоть одна реальная запись в таблицу notifications —
     * Room переисполняет observeToday() только по InvalidationTracker, а смена системной даты сама
     * по себе ничего не пишет в БД (см. MidnightRolloverScheduler → DateChangeReceiver →
     * DateChangeSignal). Здесь проверяется
     * именно эта проводка: эмиссия DateChangeSignal без единой записи в БД обязана заново
     * подписаться на repository.observeToday() (flatMapLatest), а не просто отдать закэшированный
     * список.
     */
    @Test
    fun `date change signal re-queries today's list without a notifications table write`() = runTest(mainDispatcher) {
        val countingRepository = CountingTodayRepository(repository)
        val signal = DateChangeSignal()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dateChangeViewModel = NotificationFeedViewModel(
            countingRepository,
            classifierDataRepository,
            eventRepository,
            cardActions,
            NotificationEnricher(classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, context, CoroutineScope(mainDispatcher)),
            signal,
            context,
        )

        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        dateChangeViewModel.notifications.firstList { it.isNotEmpty() }
        assertEquals(1, countingRepository.observeTodayCallCount)

        // То же самое, что делает DateChangeReceiver при ACTION_DATE_CHANGED/ACTION_TIME_CHANGED —
        // никакой записи в notifications рядом нет.
        signal.notifyDateChanged()
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(2, countingRepository.observeTodayCallCount)

        dateChangeViewModel.viewModelScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `debugNotifications keeps the rolling 24-hour window even when the main list is limited to today`() = runTest(mainDispatcher) {
        // Регрессия: главный экран («Сегодня») и «Отладка» раньше делили один и тот же источник
        // (recentWithContext, скользящее окно 24ч) — переход главного экрана на календарные сутки
        // не должен был задеть «Отладку» (см. todayWithContext vs recentWithContext).
        // Момент чуть раньше полуночи — попадает в 24-часовое окно «Отладки», но заведомо не
        // сегодня по календарю.
        val zoneId = java.time.ZoneId.systemDefault()
        val yesterdayEnd = java.time.LocalDate.now(zoneId).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1
        repository.upsert(
            sampleNotification(key = "yesterday-late", packageName = "com.example.app", postedAt = yesterdayEnd),
        )

        val debugList = viewModel.debugNotifications.firstList { it.isNotEmpty() }
        assertEquals(listOf("yesterday-late"), debugList.map { it.notification.notificationKey })

        val mainList = viewModel.notifications.firstList { true }
        assertEquals(emptyList<String>(), mainList.map { it.notification.notificationKey })
    }

    @Test
    fun `markAllRead only affects notifications with the given priority`() = runTest(mainDispatcher) {
        // correctedPriority — самый прямой способ форсировать CRITICAL в тесте: isCriticalPackage
        // (в отличие от него) применяется только когда для уведомления уже сохранены features, а
        // здесь features не сохраняются намеренно — тест проверяет только фильтрацию markAllRead.
        repository.upsert(
            sampleNotification(key = "critical-1", packageName = "com.example.critical")
                .copy(correctedPriority = Priority.CRITICAL),
        )
        repository.upsert(sampleNotification(key = "important-1", packageName = "com.example.important"))

        viewModel.notifications.firstList { it.size == 2 }

        viewModel.markAllRead(Priority.IMPORTANT)

        val updated = viewModel.notifications.firstList { list ->
            list.single { it.notification.notificationKey == "important-1" }.notification.isRead
        }
        val critical = updated.single { it.notification.notificationKey == "critical-1" }
        assertEquals(false, critical.notification.isRead)
    }

    @Test
    fun `markAllRead on IMPORTANT tab applies affinity feedback to each new item`() = runTest(mainDispatcher) {
        val id1 = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id1,
                appCategory = null,
                channelId = "messages",
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        val id2 = repository.upsert(sampleNotification(key = "key-2", packageName = "com.example.app2"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id2,
                appCategory = null,
                channelId = "alerts",
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        viewModel.notifications.firstList { it.size == 2 }

        viewModel.markAllRead(Priority.IMPORTANT)
        mainDispatcher.scheduler.advanceUntilIdle()

        val affinity1 = classifierDataRepository.getAffinity("com.example.app", "messages")
        val affinity2 = classifierDataRepository.getAffinity("com.example.app2", "alerts")
        assertEquals(0.3, affinity1?.opens ?: -1.0, 0.0001)
        assertEquals(0.3, affinity2?.opens ?: -1.0, 0.0001)
    }

    @Test
    fun `markAllRead does not re-apply feedback to already-read items`() = runTest(mainDispatcher) {
        val id1 = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id1,
                appCategory = null,
                channelId = "messages",
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        val firstItem = viewModel.notifications.firstList { it.isNotEmpty() }.single()
        viewModel.markRead(firstItem)
        mainDispatcher.scheduler.advanceUntilIdle()

        // Второе, ещё не прочитанное уведомление той же вкладки — чтобы markAllRead было что
        // обрабатывать помимо уже прочитанного, и проверить, что оно не задело первое повторно.
        val id2 = repository.upsert(sampleNotification(key = "key-2", packageName = "com.example.app2"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id2,
                appCategory = null,
                channelId = "alerts",
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        viewModel.notifications.firstList { it.size == 2 }

        viewModel.markAllRead(Priority.IMPORTANT)
        mainDispatcher.scheduler.advanceUntilIdle()

        val affinity1 = classifierDataRepository.getAffinity("com.example.app", "messages")
        assertEquals(0.3, affinity1?.opens ?: -1.0, 0.0001)
    }

    @Test
    fun `markAllRead on LOW tab moves affinity but not classifier weights`() = runTest(mainDispatcher) {
        appWhitelistRuleRepository.upsertRule(
            com.hushbox.app.data.local.AppRuleEntity(kind = com.hushbox.app.data.local.RuleKind.WHITELIST, 
                packageName = "com.example.app",
                channelId = com.hushbox.app.data.local.AppRuleEntity.ALL_CHANNELS_ID,
                priority = Priority.LOW,
                enabled = true,
                createdAt = 0,
            ),
        )
        appWhitelistRuleRepository.upsertRule(
            com.hushbox.app.data.local.AppRuleEntity(kind = com.hushbox.app.data.local.RuleKind.WHITELIST, 
                packageName = "com.example.app2",
                channelId = com.hushbox.app.data.local.AppRuleEntity.ALL_CHANNELS_ID,
                priority = Priority.LOW,
                enabled = true,
                createdAt = 0,
            ),
        )
        val id1 = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id1,
                appCategory = null,
                channelId = "messages",
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        val id2 = repository.upsert(sampleNotification(key = "key-2", packageName = "com.example.app2"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id2,
                appCategory = null,
                channelId = "alerts",
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        val items = viewModel.notifications.firstList { it.size == 2 }
        assertEquals(true, items.all { it.priority == Priority.LOW })
        val weightsBeforeRead = classifierDataRepository.getWeights()

        viewModel.markAllRead(Priority.LOW)
        mainDispatcher.scheduler.advanceUntilIdle()

        val affinity1 = classifierDataRepository.getAffinity("com.example.app", "messages")
        val affinity2 = classifierDataRepository.getAffinity("com.example.app2", "alerts")
        assertEquals(0.3, affinity1?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.0, affinity1?.opens ?: -1.0, 0.0001)
        assertEquals(0.3, affinity2?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.0, affinity2?.opens ?: -1.0, 0.0001)
        assertEquals(weightsBeforeRead, classifierDataRepository.getWeights())
    }

    @Test
    fun `markAllRead on CRITICAL tab marks read without touching affinity or weights`() = runTest(mainDispatcher) {
        val id = repository.upsert(
            sampleNotification(key = "key-1", packageName = "com.example.critical")
                .copy(correctedPriority = Priority.CRITICAL),
        )
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id,
                appCategory = null,
                channelId = "alerts",
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        val weightsBeforeRead = classifierDataRepository.getWeights()
        viewModel.notifications.firstList { it.isNotEmpty() }

        viewModel.markAllRead(Priority.CRITICAL)
        mainDispatcher.scheduler.advanceUntilIdle()

        val updated = viewModel.notifications.firstList { it.single().notification.isRead }
        assertEquals(true, updated.single().notification.isRead)
        assertEquals(null, classifierDataRepository.getAffinity("com.example.critical", "alerts"))
        assertEquals(weightsBeforeRead, classifierDataRepository.getWeights())
    }

    @Test
    fun `marking as hidden requests cancellation of the already-posted notification`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        val item = viewModel.notifications.firstList { it.isNotEmpty() }.single()

        val received = async(mainDispatcher) { cancellationBus.cancellations.first() }
        mainDispatcher.scheduler.advanceUntilIdle()

        viewModel.correctPriority(item, Priority.LOW)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals("key-1", received.await())
    }

    @Test
    fun `marking as important does not request cancellation`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        val item = viewModel.notifications.firstList { it.isNotEmpty() }.single()

        var received: String? = null
        val collector = launch(mainDispatcher) { cancellationBus.cancellations.collect { received = it } }
        mainDispatcher.scheduler.advanceUntilIdle()

        viewModel.correctPriority(item, Priority.IMPORTANT)
        mainDispatcher.scheduler.advanceUntilIdle()
        collector.cancel()

        assertEquals(null, received)
    }

    @Test
    fun `an enabled all-channels rule forces IMPORTANT and sets matchesRule on the list item while processRuleNotifications is on by default`() = runTest(mainDispatcher) {
        appWhitelistRuleRepository.upsertRule(
            com.hushbox.app.data.local.AppRuleEntity(kind = com.hushbox.app.data.local.RuleKind.WHITELIST, 
                packageName = "com.example.app",
                channelId = com.hushbox.app.data.local.AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 0,
            ),
        )
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id,
                appCategory = null,
                channelId = "promo",
                channelImportance = android.app.NotificationManager.IMPORTANCE_MIN,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        repository.updateScore(id, 0.0)

        val list = viewModel.notifications.firstList { it.isNotEmpty() }

        val item = list.single()
        assertEquals(Priority.IMPORTANT, item.priority)
        assertEquals(true, item.matchesRule)
    }

    @Test
    fun `an enabled rule is gated while processRuleNotifications is off`() = runTest(mainDispatcher) {
        processingStateStore.setProcessRuleNotifications(false)
        appWhitelistRuleRepository.upsertRule(
            com.hushbox.app.data.local.AppRuleEntity(kind = com.hushbox.app.data.local.RuleKind.WHITELIST, 
                packageName = "com.example.app",
                channelId = com.hushbox.app.data.local.AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 0,
            ),
        )
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id,
                appCategory = null,
                channelId = "promo",
                channelImportance = android.app.NotificationManager.IMPORTANCE_MIN,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        repository.updateScore(id, 0.0)

        val list = viewModel.notifications.firstList { it.isNotEmpty() }

        val item = list.single()
        assertEquals(false, item.matchesRule)
    }

    @Test
    fun `a LOW rule applies even while processRuleNotifications is off, unlike an IMPORTANT rule`() = runTest(mainDispatcher) {
        // LOW — прямой потомок старого ungated pinnedPriority (Фаза 4), а не эскалация вроде
        // IMPORTANT, поэтому не должен зависеть от тумблера "Обработка правил" (см. gateRulePriority).
        processingStateStore.setProcessRuleNotifications(false)
        appWhitelistRuleRepository.upsertRule(
            com.hushbox.app.data.local.AppRuleEntity(kind = com.hushbox.app.data.local.RuleKind.WHITELIST, 
                packageName = "com.example.app",
                channelId = com.hushbox.app.data.local.AppRuleEntity.ALL_CHANNELS_ID,
                priority = Priority.LOW,
                enabled = true,
                createdAt = 0,
            ),
        )
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id,
                appCategory = null,
                channelId = "promo",
                channelImportance = android.app.NotificationManager.IMPORTANCE_HIGH,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        repository.updateScore(id, 1.0)

        val list = viewModel.notifications.firstList { it.isNotEmpty() }

        val item = list.single()
        assertEquals(Priority.LOW, item.priority)
        assertEquals(true, item.matchesRule)
    }

    @Test
    fun `notifications always excludes whitelisted and blacklisted items, regardless of any matching rule`() = runTest(mainDispatcher) {
        val plainId = repository.upsert(sampleNotification(key = "key-plain", packageName = "com.example.plain"))
        repository.upsert(sampleNotification(key = "key-whitelisted", packageName = "com.example.white").copy(isWhitelisted = true))
        repository.upsert(sampleNotification(key = "key-blacklisted", packageName = "com.example.black").copy(isBlacklisted = true))

        val list = viewModel.notifications.firstList { it.isNotEmpty() }

        assertEquals(listOf(plainId), list.map { it.notification.id })
    }

    @Test
    fun `notifications does not compute debug-only fields, debugNotifications does`() = runTest(mainDispatcher) {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id,
                appCategory = null,
                channelId = "messages",
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )

        val mainItem = viewModel.notifications.firstList { it.isNotEmpty() }.single()
        assertEquals(null, mainItem.currentScore)
        assertEquals(null, mainItem.affinityConfidence)
        assertEquals(emptyList<String>(), mainItem.reasons)

        val debugItem = viewModel.debugNotifications.firstList { it.isNotEmpty() }.single()
        assertTrue(debugItem.currentScore != null)
        assertTrue(debugItem.affinityConfidence != null)
        assertTrue(debugItem.reasons.isNotEmpty())
    }

    @Test
    fun `markRead on a first-read IMPORTANT item applies a weak positive affinity signal`() = runTest(mainDispatcher) {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id,
                appCategory = null,
                channelId = "messages",
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        val item = viewModel.notifications.firstList { it.isNotEmpty() }.single()
        assertEquals(Priority.IMPORTANT, item.priority)

        viewModel.markRead(item)
        mainDispatcher.scheduler.advanceUntilIdle()

        val affinity = classifierDataRepository.getAffinity("com.example.app", "messages")
        assertEquals(0.3, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.dismissals ?: -1.0, 0.0001)
    }

    @Test
    fun `markRead on an already-read item does not apply feedback a second time`() = runTest(mainDispatcher) {
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id,
                appCategory = null,
                channelId = "messages",
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        val firstItem = viewModel.notifications.firstList { it.isNotEmpty() }.single()

        viewModel.markRead(firstItem)
        mainDispatcher.scheduler.advanceUntilIdle()
        val reReadItem = viewModel.notifications.firstList { it.single().notification.isRead }.single()
        viewModel.markRead(reReadItem)
        mainDispatcher.scheduler.advanceUntilIdle()

        val affinity = classifierDataRepository.getAffinity("com.example.app", "messages")
        assertEquals(0.3, affinity?.opens ?: -1.0, 0.0001)
    }

    @Test
    fun `markRead on a LOW item applies a weak negative affinity signal without moving classifier weights`() = runTest(mainDispatcher) {
        // Правило вместо correctPriority: correctPriority сам выставляет isRead=1 как побочный
        // эффект (коррекция подразумевает, что уведомление уже увидели), из-за чего markRead
        // после неё не сработал бы — это отдельный, уже покрытый случай (см. часть 1 плана). Здесь
        // же нужен именно LOW-элемент, который ещё не прочитан.
        appWhitelistRuleRepository.upsertRule(
            com.hushbox.app.data.local.AppRuleEntity(kind = com.hushbox.app.data.local.RuleKind.WHITELIST, 
                packageName = "com.example.app",
                channelId = com.hushbox.app.data.local.AppRuleEntity.ALL_CHANNELS_ID,
                priority = Priority.LOW,
                enabled = true,
                createdAt = 0,
            ),
        )
        val id = repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        classifierDataRepository.saveFeatures(
            com.hushbox.app.data.local.NotificationFeatureEntity(
                notificationId = id,
                appCategory = null,
                channelId = "messages",
                channelImportance = null,
                hasSensitiveKeyword = false,
                hourOfDay = 10,
            ),
        )
        val item = viewModel.notifications.firstList { it.isNotEmpty() }.single()
        assertEquals(Priority.LOW, item.priority)
        assertEquals(false, item.notification.isRead)
        val weightsBeforeRead = classifierDataRepository.getWeights()

        viewModel.markRead(item)
        mainDispatcher.scheduler.advanceUntilIdle()

        val affinity = classifierDataRepository.getAffinity("com.example.app", "messages")
        assertEquals(0.3, affinity?.dismissals ?: -1.0, 0.0001)
        assertEquals(0.0, affinity?.opens ?: -1.0, 0.0001)
        assertEquals(weightsBeforeRead, classifierDataRepository.getWeights())
    }


    // BuildConfig.DEBUG == true в testDebugUnitTest, поэтому NotificationRawDumper.exportHistory
    // реально пишет файл — гоняем экспорт через настоящую реализацию, а не мок (в проекте нет
    // mock-фреймворка, только реальные объекты/фейки, см. остальные тесты этого файла).
    @Test
    fun `exportHistoryDump exports current notifications and transitions to EXPORTED`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        viewModel.notifications.firstList { it.isNotEmpty() }

        val exportDir = java.io.File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "export-${System.nanoTime()}").apply { mkdirs() }
        val exportViewModel = viewModelWithExportDir(exportDir)

        exportViewModel.exportHistoryDump()
        assertEquals(AsyncOpState.IN_PROGRESS, exportViewModel.historyExportState.value)
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(AsyncOpState.SUCCESS, exportViewModel.historyExportState.value)
        val dumpFile = java.io.File(exportDir, "notification_history_dump.xml")
        assertTrue(dumpFile.exists())
        assertTrue(dumpFile.readText().contains("com.example.app"))

        exportViewModel.viewModelScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `exportHistoryDump transitions to ERROR when the export itself fails`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        viewModel.notifications.firstList { it.isNotEmpty() }

        // getExternalFilesDir(null) == null -> NotificationRawDumper.exportHistory бросает
        // IllegalStateException("External files dir unavailable") -> ViewModel ловит его и
        // переводит состояние в ERROR (кроме CancellationException — см. exportHistoryDump).
        val exportViewModel = viewModelWithExportDir(null)

        exportViewModel.exportHistoryDump()
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(AsyncOpState.ERROR, exportViewModel.historyExportState.value)

        exportViewModel.viewModelScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `exportHistoryDump is a no-op while already EXPORTING`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        viewModel.notifications.firstList { it.isNotEmpty() }

        val exportDir = java.io.File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "export-${System.nanoTime()}").apply { mkdirs() }
        val trackingContext = ExternalFilesDirTrackingContext(ApplicationProvider.getApplicationContext(), exportDir)
        val exportViewModel = NotificationFeedViewModel(
            repository,
            classifierDataRepository,
            eventRepository,
            cardActions,
            NotificationEnricher(classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, trackingContext, CoroutineScope(mainDispatcher)),
            DateChangeSignal(),
            trackingContext,
        )

        // Второй вызов — пока первый ещё EXPORTING (диспетчер ещё не продвинут) — не должен
        // запускать второй экспорт: getExternalFilesDir() вызывается ровно один раз.
        exportViewModel.exportHistoryDump()
        exportViewModel.exportHistoryDump()
        mainDispatcher.scheduler.advanceUntilIdle()

        assertEquals(AsyncOpState.SUCCESS, exportViewModel.historyExportState.value)
        assertEquals(1, trackingContext.getExternalFilesDirCallCount)

        exportViewModel.viewModelScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `resetHistoryExportState returns to IDLE from EXPORTING`() = runTest(mainDispatcher) {
        val exportDir = java.io.File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "export-${System.nanoTime()}").apply { mkdirs() }
        val exportViewModel = viewModelWithExportDir(exportDir)

        exportViewModel.exportHistoryDump()
        assertEquals(AsyncOpState.IN_PROGRESS, exportViewModel.historyExportState.value)

        exportViewModel.resetHistoryExportState()

        assertEquals(AsyncOpState.IDLE, exportViewModel.historyExportState.value)

        mainDispatcher.scheduler.advanceUntilIdle()
        exportViewModel.viewModelScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `resetHistoryExportState returns to IDLE from EXPORTED`() = runTest(mainDispatcher) {
        val exportDir = java.io.File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "export-${System.nanoTime()}").apply { mkdirs() }
        val exportViewModel = viewModelWithExportDir(exportDir)

        exportViewModel.exportHistoryDump()
        mainDispatcher.scheduler.advanceUntilIdle()
        assertEquals(AsyncOpState.SUCCESS, exportViewModel.historyExportState.value)

        exportViewModel.resetHistoryExportState()

        assertEquals(AsyncOpState.IDLE, exportViewModel.historyExportState.value)
        exportViewModel.viewModelScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `resetHistoryExportState returns to IDLE from ERROR`() = runTest(mainDispatcher) {
        val exportViewModel = viewModelWithExportDir(null)

        exportViewModel.exportHistoryDump()
        mainDispatcher.scheduler.advanceUntilIdle()
        assertEquals(AsyncOpState.ERROR, exportViewModel.historyExportState.value)

        exportViewModel.resetHistoryExportState()

        assertEquals(AsyncOpState.IDLE, exportViewModel.historyExportState.value)
        exportViewModel.viewModelScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    /** ViewModel с тем же repository/бинами, что и основной [viewModel] в setUp(), но с appContext,
     * чей `getExternalFilesDir(null)` подменён на [exportDir] (или на `null`, чтобы форсировать
     * ошибку в [NotificationRawDumper.exportHistory]) — единственный способ детерминированно
     * управлять целевой директорией экспорта без mock-фреймворка. */
    private fun viewModelWithExportDir(exportDir: java.io.File?): NotificationFeedViewModel {
        val trackingContext = ExternalFilesDirTrackingContext(ApplicationProvider.getApplicationContext(), exportDir)
        return NotificationFeedViewModel(
            repository,
            classifierDataRepository,
            eventRepository,
            cardActions,
            NotificationEnricher(classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, trackingContext, CoroutineScope(mainDispatcher)),
            DateChangeSignal(),
            trackingContext,
        )
    }

    // title включает key — иначе NotificationDao.upsert() схлопывает разные тестовые уведомления
    // в одну строку по findRecentDuplicateByContent (совпадение packageName+title+text в пределах
    // DUPLICATE_CONTENT_WINDOW_MS), и тесты, ожидающие несколько отдельных строк, зависают.
    private fun sampleNotification(key: String, packageName: String, postedAt: Long = System.currentTimeMillis()) = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title $key",
        text = "Text",
        postedAt = postedAt,
    )
}

/** Оборачивает реальный Context, подменяя только `getExternalFilesDir(null)` — так тесты
 * exportHistoryDump могут детерминированно направлять [NotificationRawDumper] в тестовую
 * директорию или форсировать ошибку "внешнее хранилище недоступно" передав `null`, а заодно
 * посчитать, сколько раз [com.hushbox.app.debug.NotificationRawDumper] реально пытался писать
 * файл (для проверки, что повторный exportHistoryDump() во время EXPORTING — no-op). */
private class ExternalFilesDirTrackingContext(
    base: android.content.Context,
    private val filesDir: java.io.File?,
) : android.content.ContextWrapper(base) {
    var getExternalFilesDirCallCount = 0
        private set

    override fun getExternalFilesDir(type: String?): java.io.File? {
        getExternalFilesDirCallCount++
        return filesDir
    }
}

/** Оборачивает реальный [NotificationRepository], считая только обращения к [observeToday] — так
 *  тест на [DateChangeSignal] может проверить сам факт переподписки (flatMapLatest пересобрал
 *  Flow), не завися от конкретных данных в БД, которые смена системной даты сама по себе не
 *  меняет. */
private class CountingTodayRepository(
    private val delegate: NotificationRepository,
) : NotificationRepository by delegate {
    var observeTodayCallCount = 0
        private set

    override fun observeToday(): Flow<List<NotificationWithFeatures>> {
        observeTodayCallCount++
        return delegate.observeToday()
    }
}
