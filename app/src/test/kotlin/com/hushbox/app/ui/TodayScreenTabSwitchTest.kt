package com.hushbox.app.ui
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.contentTemplatePromoter

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.R
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import com.hushbox.app.di.SnoozeAlarmScheduler
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.DateChangeSignal
import com.hushbox.app.notification.NotificationCancellationBus
import com.hushbox.app.notification.NotificationCardActionsUseCase
import com.hushbox.app.notification.NoOpStatusNotifierRefresher
import com.hushbox.app.notification.NotificationEnricher
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Тап по вкладке в NavigationBar не должен срываться на соседнюю: в [MainScreenEntries]
 * [TodayScreen.initialPriority] живёт как [MainViewModel.lastTabPriority], а [onTabSelected]
 * пишет туда же. Пока анимация [animateScrollToPage] проходит промежуточные страницы,
 * [pagerState.currentPage] обновляется и через этот цикл дёргает `scrollToPage` на −1 от цели.
 */
@Config(qualifiers = "w360dp-h800dp")
@RunWith(RobolectricTestRunner::class)
class TodayScreenTabSwitchTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var viewModel: NotificationFeedViewModel

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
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
        val repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            classifierDataRepository,
        )
        val classifierFeedback = ClassifierFeedbackUseCase(
            repository,
            NotificationEventRepositoryImpl(database.notificationEventDao()),
            classifierDataRepository,
            database.contentTemplatePromoter(),
            CriticalPackageRepositoryImpl(database.criticalPackageDao()),
            ApplicationProvider.getApplicationContext<android.content.Context>().processingStateStore(),
            database,
        )
        val eventRepository = NotificationEventRepositoryImpl(database.notificationEventDao())
        val criticalPackageRepository = CriticalPackageRepositoryImpl(database.criticalPackageDao())
        val appWhitelistRuleRepository = AppWhitelistRuleRepositoryImpl(
            database.appRuleDao(),
            database.notificationDao(),
            database.notificationFeatureDao(),
        )
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.resetHushboxSettingsStorage()
        val processingStateStore = context.processingStateStore()
        val snoozeAlarmScheduler = SnoozeAlarmScheduler(context, repository, processingStateStore, CoroutineScope(SupervisorJob()))
        val cardActions = NotificationCardActionsUseCase(
            repository,
            classifierDataRepository,
            classifierFeedback,
            NotificationCancellationBus(),
            snoozeAlarmScheduler,
            com.hushbox.app.widget.NoOpWidgetUpdater,
            NoOpStatusNotifierRefresher,
        )
        viewModel = NotificationFeedViewModel(
            repository,
            cardActions,
            NotificationEnricher(
                classifierDataRepository,
                criticalPackageRepository,
                appWhitelistRuleRepository,
                processingStateStore,
                context,
                CoroutineScope(SupervisorJob()),
            ),
            DateChangeSignal(),
        )
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        database.close()
    }

    @Test
    fun `tapping System while Critical is selected lands on System not Hidden`() {
        var lastTab by mutableStateOf<Priority?>(Priority.CRITICAL)
        composeRule.setContent {
            TodayScreen(
                viewModel = viewModel,
                initialPriority = lastTab,
                onTabSelected = { lastTab = it },
                onMenuClick = {},
            )
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasText(tabLabel(R.string.tab_critical)) and hasClickAction()).assertIsSelected()
        composeRule.onNode(hasText(tabLabel(R.string.tab_system)) and hasClickAction()).performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasText(tabLabel(R.string.tab_system)) and hasClickAction()).assertIsSelected()
        composeRule.onNode(hasText(tabLabel(R.string.tab_low)) and hasClickAction()).assertIsNotSelected()
    }

    @Test
    fun `tapping Critical while System is selected lands on Critical`() {
        var lastTab by mutableStateOf<Priority?>(Priority.SYSTEM)
        composeRule.setContent {
            TodayScreen(
                viewModel = viewModel,
                initialPriority = lastTab,
                onTabSelected = { lastTab = it },
                onMenuClick = {},
            )
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasText(tabLabel(R.string.tab_system)) and hasClickAction()).assertIsSelected()
        composeRule.onNode(hasText(tabLabel(R.string.tab_critical)) and hasClickAction()).performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasText(tabLabel(R.string.tab_critical)) and hasClickAction()).assertIsSelected()
    }

    private fun tabLabel(id: Int) =
        ApplicationProvider.getApplicationContext<android.content.Context>().getString(id)
}
