package com.hushbox.app.ui
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.contentTemplatePromoter

import androidx.paging.testing.asSnapshot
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
 * Экран «Избранное» — выделен из [NotificationFeedViewModelTest] вместе с [FavoritesViewModel].
 * Действия над карточкой покрыты отдельно в [com.hushbox.app.notification.NotificationCardActionsUseCaseTest].
 * Сходимость постраничного списка (`favoriteItems`) проверяется здесь через
 * `androidx.paging.testing.asSnapshot()` — раньше это делал сквозной UI-тест в [FavoritesScreenTest]
 * через `collectAsLazyPagingItems()`, но он был недетерминированно флейковым (см. комментарий к
 * [HistoryScreenTest] про `AndroidUiDispatcher` — та же причина).
 */
@RunWith(RobolectricTestRunner::class)
class FavoritesViewModelTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepositoryImpl
    private lateinit var viewModel: FavoritesViewModel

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
        viewModel = FavoritesViewModel(repository, cardActions, enricher)
    }

    @After
    fun tearDown() {
        mainDispatcher.scheduler.advanceUntilIdle()
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `hasFavorites is false when nothing was ever favorited`() = runTest(mainDispatcher) {
        val result = viewModel.hasFavorites.first { it != null }

        assertEquals(false, result)
    }

    @Test
    fun `hasFavorites becomes true once a notification is favorited`() = runTest(mainDispatcher) {
        val id = repository.upsert(sampleNotification(key = "key-1"))
        repository.setFavorite(id, true)

        val result = viewModel.hasFavorites.first { it == true }

        assertEquals(true, result)
    }

    @Test
    fun `favoriteItems contains the notification once it is marked as favorite`() = runTest(mainDispatcher) {
        val id = repository.upsert(sampleNotification(key = "key-1"))
        repository.setFavorite(id, true)

        val items = viewModel.favoriteItems.asSnapshot()

        assertTrue(items.any { it.notification.notificationKey == "key-1" })
    }

    @Test
    fun `availableHistoryPackages lists distinct packages across notifications`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "key-1", packageName = "com.example.app"))
        repository.upsert(sampleNotification(key = "key-2", packageName = "com.example.other"))

        val packages = viewModel.availableHistoryPackages.first { it.size == 2 }

        assertTrue(packages.containsAll(listOf("com.example.app", "com.example.other")))
    }

    private fun sampleNotification(key: String, packageName: String = "com.example.app") = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title $key",
        text = "Text",
        postedAt = 1_000,
    )
}
