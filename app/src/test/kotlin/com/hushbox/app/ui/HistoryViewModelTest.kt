package com.hushbox.app.ui
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.contentTemplatePromoter

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.NotificationCancellationBus
import com.hushbox.app.notification.NotificationCardActionsUseCase
import com.hushbox.app.notification.NoOpStatusNotifierRefresher
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.di.SnoozeAlarmScheduler
import androidx.paging.testing.asSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

/**
 * Экран «История оповещений» — выделен из [NotificationFeedViewModelTest] вместе с
 * [HistoryViewModel]. Действия над карточкой покрыты отдельно в
 * [com.hushbox.app.notification.NotificationCardActionsUseCaseTest]. Сходимость постраничного
 * списка (`historyItems`) проверяется здесь через `androidx.paging.testing.asSnapshot()` — раньше
 * это делал сквозной UI-тест в [HistoryScreenTest] через `collectAsLazyPagingItems()`, но он был
 * недетерминированно флейковым (см. комментарий к [HistoryScreenTest] про `AndroidUiDispatcher`).
 */
@RunWith(RobolectricTestRunner::class)
class HistoryViewModelTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepositoryImpl
    private lateinit var viewModel: HistoryViewModel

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
        val classifierDataRepository = ClassifierDataRepositoryImpl(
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
        val classifierFeedback = ClassifierFeedbackUseCase(repository, NotificationEventRepositoryImpl(database.notificationEventDao()), classifierDataRepository, database.contentTemplatePromoter(), CriticalPackageRepositoryImpl(database.criticalPackageDao()), ApplicationProvider.getApplicationContext<android.content.Context>().processingStateStore(), database)
        val eventRepository = NotificationEventRepositoryImpl(database.notificationEventDao())
        val criticalPackageRepository = CriticalPackageRepositoryImpl(database.criticalPackageDao())
        val appWhitelistRuleRepository = AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.resetHushboxSettingsStorage()
        val processingStateStore = context.processingStateStore()
        val snoozeAlarmScheduler = SnoozeAlarmScheduler(context, repository, processingStateStore, CoroutineScope(SupervisorJob()))
        val cardActions = NotificationCardActionsUseCase(repository, classifierDataRepository, classifierFeedback, NotificationCancellationBus(), snoozeAlarmScheduler, com.hushbox.app.widget.NoOpWidgetUpdater, NoOpStatusNotifierRefresher)
        val enricher = NotificationEnricher(classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, context, CoroutineScope(mainDispatcher))
        viewModel = HistoryViewModel(repository, cardActions, enricher, processingStateStore)
    }

    @After
    fun tearDown() {
        mainDispatcher.scheduler.advanceUntilIdle()
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `hasHistory is null before any query resolves`() = runTest(mainDispatcher) {
        assertEquals(null, viewModel.hasHistory.value)
    }

    @Test
    fun `hasHistory becomes true once a notification exists`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "key-1"))

        val result = viewModel.hasHistory.first { it != null }

        assertEquals(true, result)
    }

    @Test
    fun `hasHistory stays false when history is empty`() = runTest(mainDispatcher) {
        val result = viewModel.hasHistory.first { it != null }

        assertEquals(false, result)
    }

    @Test
    fun `availableHistoryPackages lists distinct packages across notifications`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        repository.upsert(sampleNotification(key = "key-2", packageName = "com.example.other"))

        val packages = viewModel.availableHistoryPackages.first { it.size == 2 }

        assertTrue(packages.containsAll(listOf("com.example.app", "com.example.other")))
    }

    /**
     * Сходимость [HistoryViewModel.historyItems] проверяется здесь, а не через Compose
     * (`HistoryScreenTest`), потому что `collectAsLazyPagingItems()` из paging-compose 3.5.1
     * применяет диффы страниц через собственный `AndroidUiDispatcher.Main`, а не через
     * `Dispatchers.Main`/тестовый диспетчер — на полном прогоне тестов это стабильно давало
     * недетерминированную сходимость в Compose-дереве (см. комментарий к [HistoryScreenTest]).
     * `asSnapshot()` из `androidx.paging.testing` собирает `Pager` напрямую из `Flow`, без Compose
     * в цепочке, поэтому сходится детерминированно на `TestCoroutineScheduler`.
     */
    @Test
    fun `historyItems contains the notification once it exists in the repository`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "key-1"))

        val items = viewModel.historyItems.asSnapshot()

        assertTrue(items.any { it.notification.notificationKey == "key-1" })
    }

    private fun sampleNotification(key: String, packageName: String = "com.example.app") = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title $key",
        text = "Text",
        postedAt = 1_000,
    )
}
