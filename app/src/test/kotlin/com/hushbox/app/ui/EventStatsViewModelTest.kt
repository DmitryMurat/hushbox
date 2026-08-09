package com.hushbox.app.ui

import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.AppRuleRepository
import com.hushbox.app.data.repository.AppRuleRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.EventStats
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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
class EventStatsViewModelTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var criticalPackageRepository: CriticalPackageRepository
    private lateinit var appRuleRepository: AppRuleRepository
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var viewModel: EventStatsViewModel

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
            ClassifierFeedbackUseCase(database.appAffinityDao(), database.classifierWeightsDao()),
        )
        criticalPackageRepository = CriticalPackageRepositoryImpl(database.criticalPackageDao())
        appRuleRepository = AppRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        processingStateStore = ProcessingStateStore(context)
        viewModel = EventStatsViewModel(
            repository,
            NotificationEnricher(repository, criticalPackageRepository, appRuleRepository, processingStateStore, context),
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
    fun `starts with empty stats before any data loads`() = runTest(mainDispatcher) {
        assertEquals(EventStats.EMPTY, viewModel.stats.value)
    }

    @Test
    fun `notifications older than 30 days are excluded from stats`() = runTest(mainDispatcher) {
        val now = System.currentTimeMillis()
        repository.upsert(sampleNotification(key = "recent", packageName = "com.example.app", postedAt = now))
        repository.upsert(
            sampleNotification(key = "stale", packageName = "com.example.app", postedAt = now - THIRTY_DAYS_MS - 60_000),
        )

        val stats = viewModel.stats.first { it.priorityCounts.total > 0 }
        assertEquals(1, stats.priorityCounts.total)
        assertEquals(listOf(com.hushbox.app.notification.AppCount("com.example.app", 1)), stats.topApps)
    }

    @Test
    fun `notifications without title or text are excluded, matching the main feed's filter`() = runTest(mainDispatcher) {
        repository.upsert(sampleNotification(key = "blank", packageName = "com.example.app").copy(title = null, text = null))
        repository.upsert(sampleNotification(key = "visible", packageName = "com.example.app"))

        val stats = viewModel.stats.first { it.priorityCounts.total > 0 }
        assertEquals(1, stats.priorityCounts.total)
    }

    @Test
    fun `manual priority correction is reflected in priority counts`() = runTest(mainDispatcher) {
        repository.upsert(
            sampleNotification(key = "corrected", packageName = "com.example.app").copy(correctedPriority = Priority.CRITICAL),
        )

        val stats = viewModel.stats.first { it.priorityCounts.total > 0 }
        assertEquals(1, stats.priorityCounts.critical)
        assertEquals(0, stats.priorityCounts.important)
    }

    private fun sampleNotification(key: String, packageName: String, postedAt: Long = System.currentTimeMillis()) = NotificationEntity(
        notificationKey = key,
        packageName = packageName,
        title = "Title $key",
        text = "Text",
        postedAt = postedAt,
    )
}
