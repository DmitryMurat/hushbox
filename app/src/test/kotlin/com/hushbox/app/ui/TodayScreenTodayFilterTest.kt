package com.hushbox.app.ui
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.contentTemplatePromoter

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

/**
 * Экран «Сегодня» ([TodayScreen]) должен показывать только уведомления текущих календарных суток
 * (см. [NotificationFeedViewModel.notifications] / [NotificationRepository.observeToday]) — в
 * отличие от прежнего скользящего окна 24 часа. Проверяется на уровне реального Compose-дерева,
 * а не только на уровне ViewModel (см. NotificationFeedViewModelTest), чтобы убедиться, что и сам
 * экран действительно рендерит пустое состояние, а не карточку вчерашнего уведомления.
 */
@RunWith(RobolectricTestRunner::class)
class TodayScreenTodayFilterTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var viewModel: NotificationFeedViewModel
    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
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
        viewModel = NotificationFeedViewModel(
            repository,
            cardActions,
            NotificationEnricher(classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, context, CoroutineScope(mainDispatcher)),
            DateChangeSignal(),
        )

        // Уведомление вчерашнего дня, но заведомо в пределах прежнего скользящего окна 24 часа
        // (посажено на минуту раньше сегодняшней полуночи) — так тест ловит именно регрессию к
        // старому поведению "последние сутки", а не тривиальную давнюю дату.
        val zoneId = ZoneId.systemDefault()
        val startOfToday = LocalDate.now(zoneId).atStartOfDay(zoneId).toInstant().toEpochMilli()
        runBlocking {
            database.notificationDao().insert(
                NotificationEntity(
                    notificationKey = "key-yesterday",
                    packageName = "com.example.app",
                    title = "Yesterday title",
                    text = "Yesterday text",
                    postedAt = startOfToday - 60_000L,
                    correctedPriority = Priority.IMPORTANT,
                ),
            )
        }
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `a notification from just before midnight is not shown on the Today screen`() {
        composeRule.setContent {
            TodayScreen(viewModel = viewModel, initialPriority = Priority.IMPORTANT, onMenuClick = {})
        }
        mainDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Yesterday title").assertDoesNotExist()
        // Соседние вкладки остаются скомпонованными (beyondViewportPageCount = 1 в TodayScreen),
        // поэтому текст пустого состояния встречается сразу на нескольких (не обязательно видимых
        // на экране) страницах пейджера — проверяем только сам факт наличия в дереве.
        composeRule.onAllNodesWithText("No notifications yet").onFirst().assertExists()
    }
}
