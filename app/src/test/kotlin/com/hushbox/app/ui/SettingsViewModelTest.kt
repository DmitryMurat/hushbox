package com.hushbox.app.ui

import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.resetHushboxRetentionStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.quietModeStateStore
import com.hushbox.app.data.local.retentionStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.DEFAULT_RETENTION_DAYS
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.HideDecisionCache
import com.hushbox.app.notification.HideDecisionCacheInvalidator
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.widget.NoOpWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {

    private lateinit var database: AppDatabase
    private lateinit var processingStateStore: ProcessingStateStore
    private lateinit var retentionStore: RetentionStore
    private lateinit var viewModel: SettingsViewModel
    private lateinit var statusNotifierScope: CoroutineScope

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
        val repository: NotificationRepository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierDataRepository,
        )
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Робелектрик может переиспользовать один и тот же файл SharedPreferences между тестовыми
        // методами — без явной очистки значение "enabled" протекало бы из предыдущего теста.
        context.resetHushboxSettingsStorage()
        context.resetHushboxRetentionStorage()
        processingStateStore = context.processingStateStore()
        retentionStore = context.retentionStore()
        statusNotifierScope = CoroutineScope(SupervisorJob())
        val appWhitelistRuleRepository = com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        val criticalPackageRepository = com.hushbox.app.data.repository.CriticalPackageRepositoryImpl(database.criticalPackageDao())
        val quietModeStateStore = context.quietModeStateStore()
        val statusNotifier = HushboxStatusNotifier(
            context,
            repository,
            com.hushbox.app.notification.NotificationEnricher(
                classifierDataRepository,
                criticalPackageRepository,
                appWhitelistRuleRepository,
                processingStateStore,
                context,
                CoroutineScope(mainDispatcher),
            ),
            processingStateStore,
            quietModeStateStore,
            NoOpWidgetUpdater,
            statusNotifierScope,
        )
        viewModel = SettingsViewModel(
            processingStateStore,
            quietModeStateStore,
            retentionStore,
            repository,
            statusNotifier,
            HideDecisionCacheInvalidator.forTests(HideDecisionCache()),
        )
    }

    @After
    fun tearDown() {
        statusNotifierScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `processRuleNotifications defaults to true before any value was ever saved`() = runTest(mainDispatcher) {
        assertEquals(true, viewModel.processRuleNotifications.first())
    }

    @Test
    fun `processingEnabled defaults to true before any value was ever saved`() = runTest(mainDispatcher) {
        assertEquals(true, viewModel.processingEnabled.first())
    }

    @Test
    fun `setProcessingEnabled false flips processingEnabled to false`() = runTest(mainDispatcher) {
        viewModel.setProcessingEnabled(false)

        val updated = viewModel.processingEnabled.first { !it }
        assertEquals(false, updated)
    }

    @Test
    fun `retentionDays defaults to DEFAULT_RETENTION_DAYS before any value was ever saved`() = runTest(mainDispatcher) {
        assertEquals(DEFAULT_RETENTION_DAYS, viewModel.retentionDays.first())
    }

    @Test
    fun `setRetentionDays updates retentionDays`() = runTest(mainDispatcher) {
        viewModel.setRetentionDays(7)

        val updated = viewModel.retentionDays.first { it == 7 }
        assertEquals(7, updated)
    }
}
