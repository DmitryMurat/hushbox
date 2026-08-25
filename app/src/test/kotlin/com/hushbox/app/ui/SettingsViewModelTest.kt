package com.hushbox.app.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.DEFAULT_RETENTION_DAYS
import com.hushbox.app.notification.HushboxStatusNotifier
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
        val repository: NotificationRepository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            ClassifierFeedbackUseCase(database.notificationDao(), database.notificationEventDao(), database.notificationFeatureDao(), ClassifierDataRepositoryImpl(database.notificationFeatureDao(), database.appAffinityDao(), database.classifierWeightsDao(), database.classifierWeightsPairDao())),
        )
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        // Робелектрик может переиспользовать один и тот же файл SharedPreferences между тестовыми
        // методами — без явной очистки значение "enabled" протекало бы из предыдущего теста.
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("hushbox_retention", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        processingStateStore = ProcessingStateStore(context)
        retentionStore = RetentionStore(context)
        statusNotifierScope = CoroutineScope(SupervisorJob())
        val classifierDataRepository = com.hushbox.app.data.repository.ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
        )
        val appWhitelistRuleRepository = com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        val criticalPackageRepository = com.hushbox.app.data.repository.CriticalPackageRepositoryImpl(database.criticalPackageDao())
        val quietModeStateStore = com.hushbox.app.notification.QuietModeStateStore(context)
        val statusNotifier = HushboxStatusNotifier(
            context,
            repository,
            classifierDataRepository,
            appWhitelistRuleRepository,
            criticalPackageRepository,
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
    fun `showReadNotifications defaults to false before any value was ever saved`() = runTest(mainDispatcher) {
        assertEquals(false, viewModel.showReadNotifications.first())
    }

    @Test
    fun `setShowReadNotifications true flips showReadNotifications to true`() = runTest(mainDispatcher) {
        viewModel.setShowReadNotifications(true)

        val updated = viewModel.showReadNotifications.first { it }
        assertEquals(true, updated)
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
