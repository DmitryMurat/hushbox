package com.hushbox.app.ui

import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.repository.AppBlacklistRuleRepository
import com.hushbox.app.data.repository.AppBlacklistRuleRepositoryImpl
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
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val THIRTY_DAYS_MS = 30L * 24 * 60 * 60 * 1000

@RunWith(RobolectricTestRunner::class)
class StatisticsViewModelTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var eventRepository: NotificationEventRepository
    private lateinit var classifierDataRepository: ClassifierDataRepository
    private lateinit var criticalPackageRepository: CriticalPackageRepository
    private lateinit var appWhitelistRuleRepository: AppWhitelistRuleRepository
    private lateinit var appBlacklistRuleRepository: AppBlacklistRuleRepository
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var retentionStore: RetentionStore
    private lateinit var viewModel: StatisticsViewModel

    // viewModelScope работает на Dispatchers.Main — должен использовать тот же scheduler, что и
    // runTest, иначе auto-advance не продвигает корутины ViewModel и .first { } зависает.
    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            ClassifierFeedbackUseCase(database.notificationDao(), database.notificationEventDao(), database.notificationFeatureDao(), ClassifierDataRepositoryImpl(database.notificationFeatureDao(), database.appAffinityDao(), database.classifierWeightsDao(), database.classifierWeightsPairDao())),
        )
        eventRepository = NotificationEventRepositoryImpl(database.notificationEventDao())
        classifierDataRepository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
        )
        criticalPackageRepository = CriticalPackageRepositoryImpl(database.criticalPackageDao())
        appWhitelistRuleRepository = AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        appBlacklistRuleRepository = AppBlacklistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_retention", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        processingStateStore = ProcessingStateStore(context)
        retentionStore = RetentionStore(context)
        viewModel = StatisticsViewModel(
            repository,
            classifierDataRepository,
            eventRepository,
            NotificationEnricher(eventRepository, classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, context),
            retentionStore,
            appWhitelistRuleRepository,
            appBlacklistRuleRepository,
        )
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `starts in loading state before any data loads`() = runTest(mainDispatcher) {
        assertEquals(LoadState.Loading, viewModel.stats.value)
    }

    @Test
    fun `notifications older than 30 days are excluded from stats`() = runTest(mainDispatcher) {
        val now = System.currentTimeMillis()
        repository.upsert(sampleNotification(key = "recent", packageName = "com.example.app", postedAt = now))
        repository.upsert(
            sampleNotification(key = "stale", packageName = "com.example.app", postedAt = now - THIRTY_DAYS_MS - 60_000),
        )

        val stats = (viewModel.stats.first { it is LoadState.Loaded && it.value.topApps.isNotEmpty() } as LoadState.Loaded).value
        assertEquals(listOf(com.hushbox.app.notification.AppCount("com.example.app", 1)), stats.topApps)
    }

    @Test
    fun `the stats window shrinks to retentionDays when it is shorter than 30 days`() = runTest(mainDispatcher) {
        retentionStore.setRetentionDays(7)
        val now = System.currentTimeMillis()
        repository.upsert(sampleNotification(key = "within-retention", packageName = "com.example.app", postedAt = now - 6 * 24 * 60 * 60 * 1000))
        repository.upsert(
            sampleNotification(key = "beyond-retention", packageName = "com.example.app", postedAt = now - 10 * 24 * 60 * 60 * 1000),
        )

        val stats = (viewModel.stats.first { it is LoadState.Loaded && it.value.windowDays == 7 } as LoadState.Loaded).value
        assertEquals(listOf(com.hushbox.app.notification.AppCount("com.example.app", 1)), stats.topApps)
    }

    @Test
    fun `notifications without title or text are excluded, matching the main feed's filter`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "blank", packageName = "com.example.app").copy(title = null, text = null))
        repository.upsert(sampleNotification(key = "visible", packageName = "com.example.app"))

        val stats = (viewModel.stats.first { it is LoadState.Loaded && it.value.topApps.isNotEmpty() } as LoadState.Loaded).value
        assertEquals(listOf(com.hushbox.app.notification.AppCount("com.example.app", 1)), stats.topApps)
    }

    @Test
    fun `app usefulness reflects average time to click recorded through the event repository`() = runTest(mainDispatcher) {
        val postedAt = System.currentTimeMillis()
        val id = repository.upsert(sampleNotification(key = "app-1", packageName = "com.example.app", postedAt = postedAt))
        database.appAffinityDao().upsert(
            com.hushbox.app.data.local.AppAffinityEntity(
                packageName = "com.example.app",
                channelId = "chat",
                opens = 9.0,
                dismissals = 1.0,
                score = 0.9,
                updatedAt = System.currentTimeMillis(),
            ),
        )
        eventRepository.recordEvent(
            com.hushbox.app.data.local.NotificationEventEntity(
                notificationId = id,
                eventType = com.hushbox.app.data.local.NotificationEventType.OPENED,
                timestamp = postedAt + 2_000,
            ),
        )

        val stats = (
            viewModel.stats.first { it is LoadState.Loaded && it.value.appUsefulness.isNotEmpty() } as LoadState.Loaded
            ).value

        val usefulness = stats.appUsefulness.single { it.packageName == "com.example.app" }
        assertEquals(2_000L, usefulness.avgTimeToClickMs)
    }

    @Test
    fun `rule effectiveness counts posted events attributed to a blacklist rule within the selected period`() = runTest(mainDispatcher) {
        database.appRuleDao().upsert(
            com.hushbox.app.data.local.AppRuleEntity(
                kind = RuleKind.BLACKLIST,
                packageName = "com.example.spam",
                channelId = com.hushbox.app.data.local.AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 0,
            ),
        )
        val ruleId = database.appRuleDao().observeAll(RuleKind.BLACKLIST).first().single().id
        val postedAt = System.currentTimeMillis()
        val id = repository.upsert(sampleNotification(key = "spam-1", packageName = "com.example.spam", postedAt = postedAt))
        eventRepository.recordEvent(
            com.hushbox.app.data.local.NotificationEventEntity(
                notificationId = id,
                eventType = com.hushbox.app.data.local.NotificationEventType.POSTED,
                timestamp = postedAt,
                ruleId = ruleId,
            ),
        )

        val result = (
            viewModel.ruleEffectiveness.first { it is LoadState.Loaded && it.value.isNotEmpty() } as LoadState.Loaded
            ).value

        val effectiveness = result.single { it.packageName == "com.example.spam" && it.kind == RuleKind.BLACKLIST }
        assertEquals(1, effectiveness.triggerCount)
        assertEquals(com.hushbox.app.notification.TIME_SAVED_PER_HIDDEN_NOTIFICATION_MS, effectiveness.estimatedTimeSavedMs)
    }

    @Test
    fun `rule effectiveness excludes events outside the selected period`() = runTest(mainDispatcher) {
        database.appRuleDao().upsert(
            com.hushbox.app.data.local.AppRuleEntity(
                kind = RuleKind.BLACKLIST,
                packageName = "com.example.spam",
                channelId = com.hushbox.app.data.local.AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 0,
            ),
        )
        val ruleId = database.appRuleDao().observeAll(RuleKind.BLACKLIST).first().single().id
        val staleTimestamp = System.currentTimeMillis() - 10L * 24 * 60 * 60 * 1000
        val id = repository.upsert(sampleNotification(key = "old-spam", packageName = "com.example.spam", postedAt = staleTimestamp))
        eventRepository.recordEvent(
            com.hushbox.app.data.local.NotificationEventEntity(
                notificationId = id,
                eventType = com.hushbox.app.data.local.NotificationEventType.POSTED,
                timestamp = staleTimestamp,
                ruleId = ruleId,
            ),
        )
        viewModel.setRuleEffectivenessPeriod(RuleEffectivenessPeriod.WEEK)

        val result = (
            viewModel.ruleEffectiveness.first {
                it is LoadState.Loaded && it.value.any { row -> row.packageName == "com.example.spam" && row.kind == RuleKind.BLACKLIST }
            } as LoadState.Loaded
            ).value

        assertEquals(0, result.single { it.packageName == "com.example.spam" && it.kind == RuleKind.BLACKLIST }.triggerCount)
    }

    @Test
    fun `switching period while already subscribed updates the displayed counts`() = runTest(mainDispatcher) {
        database.appRuleDao().upsert(
            com.hushbox.app.data.local.AppRuleEntity(
                kind = RuleKind.BLACKLIST,
                packageName = "com.example.spam",
                channelId = com.hushbox.app.data.local.AppRuleEntity.ALL_CHANNELS_ID,
                enabled = true,
                createdAt = 0,
            ),
        )
        val ruleId = database.appRuleDao().observeAll(RuleKind.BLACKLIST).first().single().id
        val threeDaysAgo = System.currentTimeMillis() - 3L * 24 * 60 * 60 * 1000
        val id = repository.upsert(sampleNotification(key = "spam-1", packageName = "com.example.spam", postedAt = threeDaysAgo))
        eventRepository.recordEvent(
            com.hushbox.app.data.local.NotificationEventEntity(
                notificationId = id,
                eventType = com.hushbox.app.data.local.NotificationEventType.POSTED,
                timestamp = threeDaysAgo,
                ruleId = ruleId,
            ),
        )

        val collected = mutableListOf<LoadState<List<com.hushbox.app.notification.AppRuleEffectiveness>>>()
        val job = launch { viewModel.ruleEffectiveness.collect { collected.add(it) } }
        mainDispatcher.scheduler.advanceUntilIdle()

        val dayCount = (collected.last() as LoadState.Loaded).value.singleOrNull { it.packageName == "com.example.spam" }?.triggerCount ?: 0
        assertEquals(0, dayCount)

        viewModel.setRuleEffectivenessPeriod(RuleEffectivenessPeriod.WEEK)
        mainDispatcher.scheduler.advanceUntilIdle()

        val weekCount = (collected.last() as LoadState.Loaded).value.single { it.packageName == "com.example.spam" }.triggerCount
        assertEquals(1, weekCount)
        job.cancel()
    }

    private fun sampleNotification(key: String, packageName: String, postedAt: Long = System.currentTimeMillis()) = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title $key",
        text = "Text",
        postedAt = postedAt,
    )
}
