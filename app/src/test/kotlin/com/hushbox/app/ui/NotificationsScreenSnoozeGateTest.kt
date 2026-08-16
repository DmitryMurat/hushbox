package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import com.hushbox.app.notification.NotificationCancellationBus
import com.hushbox.app.notification.NotificationCardActionsUseCase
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
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/**
 * Проверяет ветвление на клике "Отложить уведомление" (см. NotificationsScreen.onSnooze):
 * без разрешения "Будильники и напоминания" открывается [ExactAlarmPermissionDialog] вместо
 * [SnoozeDialog]. Использует [NotificationsScreen] (а не [HistoryScreen]/[FavoritesScreen]) — он
 * принимает и viewModel, и список уведомлений параметрами, без `hiltViewModel()`/пейджинга,
 * поэтому не требует ни Hilt-графа, ни обхода известной флейковости `LazyPagingItems` под
 * Robolectric (см. комментарий в HistoryScreenTest).
 */
@RunWith(RobolectricTestRunner::class)
class NotificationsScreenSnoozeGateTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var viewModel: NotificationFeedViewModel
    private var notificationId: Long = -1
    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        val classifierFeedback = ClassifierFeedbackUseCase(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
        )
        repository = NotificationRepositoryImpl(
            database.notificationDao(),
            database.notificationEventDao(),
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
            classifierFeedback,
        )
        val eventRepository = NotificationEventRepositoryImpl(database.notificationEventDao())
        val classifierDataRepository = ClassifierDataRepositoryImpl(
            database.notificationFeatureDao(),
            database.appAffinityDao(),
            database.classifierWeightsDao(),
            database.classifierWeightsPairDao(),
        )
        val criticalPackageRepository = CriticalPackageRepositoryImpl(database.criticalPackageDao())
        val appWhitelistRuleRepository = AppWhitelistRuleRepositoryImpl(database.appRuleDao(), database.notificationDao(), database.notificationFeatureDao())
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("hushbox_settings", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        val processingStateStore = ProcessingStateStore(context)
        val snoozeAlarmScheduler = SnoozeAlarmScheduler(context, repository, CoroutineScope(SupervisorJob()))
        val cardActions = NotificationCardActionsUseCase(repository, classifierDataRepository, classifierFeedback, NotificationCancellationBus(), snoozeAlarmScheduler)
        viewModel = NotificationFeedViewModel(
            repository,
            classifierDataRepository,
            cardActions,
            NotificationEnricher(eventRepository, classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, context),
            processingStateStore,
            context,
        )

        // correctedPriority — самый прямой способ форсировать IMPORTANT в тесте (см. тот же приём
        // в NotificationFeedViewModelTest), чтобы уведомление попало на открытую по умолчанию вкладку.
        runBlocking {
            notificationId = database.notificationDao().insert(
                NotificationEntity(
                    notificationKey = "key-1",
                    packageName = "com.example.app",
                    title = "Title",
                    text = "Text",
                    postedAt = System.currentTimeMillis(),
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

    private fun setContentAndOpenSnoozeDialog() {
        composeRule.setContent {
            NotificationsScreen(viewModel = viewModel, initialPriority = Priority.IMPORTANT, onMenuClick = {})
        }
        // notifications — StateFlow, собираемый в viewModelScope (Dispatchers.Main = mainDispatcher);
        // без явной прокачки виртуального времени тестового диспетчера список остаётся в Loading,
        // и карточка ещё не успевает отрисоваться к моменту клика по кнопке меню.
        mainDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Snooze notification").performClick()
        composeRule.waitForIdle()
    }

    @Config(sdk = [android.os.Build.VERSION_CODES.S])
    @Test
    fun `opens the date picker directly when the exact alarm permission is already granted`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)

        setContentAndOpenSnoozeDialog()

        composeRule.onNodeWithText("Next").assertIsDisplayed()
        composeRule.onNodeWithText("Permission needed").assertDoesNotExist()
    }

    @Config(sdk = [android.os.Build.VERSION_CODES.S])
    @Test
    fun `shows the permission dialog instead of the date picker when the exact alarm permission is missing`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)

        setContentAndOpenSnoozeDialog()

        composeRule.onNodeWithText("Permission needed").assertIsDisplayed()
        composeRule.onNodeWithText("Next").assertDoesNotExist()
    }

    @Test
    fun `removing a reminder shows an undo snackbar that restores the snooze when tapped`() = runBlocking {
        repository.setSnoozedUntil(notificationId, 4_102_444_800_000L) // 2100-01-01

        composeRule.setContent {
            NotificationsScreen(viewModel = viewModel, initialPriority = Priority.IMPORTANT, onMenuClick = {})
        }
        mainDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Snooze notification").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Remove reminder").performClick()
        mainDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()

        assertEquals(null, repository.findById(notificationId)?.snoozedUntil)
        composeRule.onNodeWithText("Reminder removed").assertIsDisplayed()

        composeRule.onNodeWithText("Undo").performClick()
        mainDispatcher.scheduler.advanceUntilIdle()
        composeRule.waitForIdle()

        assertEquals(4_102_444_800_000L, repository.findById(notificationId)?.snoozedUntil)
    }
}
