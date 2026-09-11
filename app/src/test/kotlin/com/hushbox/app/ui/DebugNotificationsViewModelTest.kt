package com.hushbox.app.ui

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.processingStateStore
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.contentTemplatePromoter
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
import com.hushbox.app.di.SnoozeAlarmScheduler
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.DateChangeSignal
import com.hushbox.app.notification.NoOpStatusNotifierRefresher
import com.hushbox.app.notification.NotificationCancellationBus
import com.hushbox.app.notification.NotificationCardActionsUseCase
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.widget.NoOpWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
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

@RunWith(RobolectricTestRunner::class)
class DebugNotificationsViewModelTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var eventRepository: NotificationEventRepository
    private lateinit var classifierDataRepository: ClassifierDataRepository
    private lateinit var criticalPackageRepository: CriticalPackageRepository
    private lateinit var appWhitelistRuleRepository: AppWhitelistRuleRepository
    private lateinit var viewModel: DebugNotificationsViewModel
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var cardActions: NotificationCardActionsUseCase
    private lateinit var context: android.content.Context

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
        classifierDataRepository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.notificationEventDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            database.contentAffinityDao(), database.senderAffinityDao(),
        )
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierDataRepository,
        )
        eventRepository = NotificationEventRepositoryImpl(database.notificationEventDao())
        criticalPackageRepository = CriticalPackageRepositoryImpl(database.criticalPackageDao())
        appWhitelistRuleRepository = AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        context = ApplicationProvider.getApplicationContext()
        context.resetHushboxSettingsStorage()
        processingStateStore = context.processingStateStore()
        cardActions = NotificationCardActionsUseCase(
            repository,
            classifierDataRepository,
            ClassifierFeedbackUseCase(
                repository,
                eventRepository,
                classifierDataRepository,
                database.contentTemplatePromoter(),
                CriticalPackageRepositoryImpl(database.criticalPackageDao()),
                processingStateStore,
                database,
            ),
            NotificationCancellationBus(),
            SnoozeAlarmScheduler(context, repository, processingStateStore, CoroutineScope(SupervisorJob())),
            NoOpWidgetUpdater,
            NoOpStatusNotifierRefresher,
        )
        viewModel = DebugNotificationsViewModel(
            repository,
            classifierDataRepository,
            eventRepository,
            NotificationEnricher(classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, context, CoroutineScope(mainDispatcher)),
            context,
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
    fun `debugNotifications keeps the rolling 24-hour window even when the main list is limited to today`() = runTest(mainDispatcher) {
        val zoneId = java.time.ZoneId.systemDefault()
        val yesterdayEnd = java.time.LocalDate.now(zoneId).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1
        repository.upsert(
            sampleNotification(key = "yesterday-late", packageName = "com.example.app", postedAt = yesterdayEnd),
        )

        val debugList = viewModel.debugNotifications.firstList { it.isNotEmpty() }
        assertEquals(listOf("yesterday-late"), debugList.map { it.notification.notificationKey })

        val feedViewModel = NotificationFeedViewModel(
            repository,
            cardActions,
            NotificationEnricher(classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, context, CoroutineScope(mainDispatcher)),
            DateChangeSignal(),
        )
        val mainList = feedViewModel.notifications.firstList { true }
        assertEquals(emptyList<String>(), mainList.map { it.notification.notificationKey })

        feedViewModel.viewModelScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    @Test
    fun `debugNotifications computes debug-only fields`() = runTest(mainDispatcher) {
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

        val debugItem = viewModel.debugNotifications.firstList { it.isNotEmpty() }.single()
        assertTrue(debugItem.currentScore != null)
        assertTrue(debugItem.affinityConfidence != null)
        assertTrue(debugItem.reasons.isNotEmpty())
    }

    // BuildConfig.DEBUG == true в testDebugUnitTest, поэтому NotificationRawDumper.exportHistory
    // реально пишет файл — гоняем экспорт через настоящую реализацию, а не мок.
    @Test
    fun `exportHistoryDump exports current notifications and transitions to EXPORTED`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))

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

        val exportDir = java.io.File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "export-${System.nanoTime()}").apply { mkdirs() }
        val trackingContext = ExternalFilesDirTrackingContext(ApplicationProvider.getApplicationContext(), exportDir)
        val exportViewModel = DebugNotificationsViewModel(
            repository,
            classifierDataRepository,
            eventRepository,
            NotificationEnricher(classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, trackingContext, CoroutineScope(mainDispatcher)),
            trackingContext,
        )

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

    private fun viewModelWithExportDir(exportDir: java.io.File?): DebugNotificationsViewModel {
        val trackingContext = ExternalFilesDirTrackingContext(ApplicationProvider.getApplicationContext(), exportDir)
        return DebugNotificationsViewModel(
            repository,
            classifierDataRepository,
            eventRepository,
            NotificationEnricher(classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, trackingContext, CoroutineScope(mainDispatcher)),
            trackingContext,
        )
    }

    private fun sampleNotification(key: String, packageName: String, postedAt: Long = System.currentTimeMillis()) = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title $key",
        text = "Text",
        postedAt = postedAt,
    )
}

/** Оборачивает реальный Context, подменяя только `getExternalFilesDir(null)`. */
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
