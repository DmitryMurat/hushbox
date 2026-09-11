package com.hushbox.app.ui
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.contentTemplatePromoter

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
import org.junit.After
import androidx.compose.material3.Button
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowLooper

/**
 * Проверяет ветвление на клике "Отложить уведомление" (см. TodayScreen.onSnooze):
 * без разрешения "Будильники и напоминания" открывается [ExactAlarmPermissionDialog] вместо
 * [SnoozeDialog]. Использует [TodayScreen] (а не [HistoryScreen]/[FavoritesScreen]) — он
 * принимает и viewModel, и список уведомлений параметрами, без `hiltViewModel()`/пейджинга,
 * поэтому не требует ни Hilt-графа, ни обхода известной флейковости `LazyPagingItems` под
 * Robolectric (см. комментарий в HistoryScreenTest).
 *
 * qualifiers = "w360dp-h800dp" — Robolectric-дефолт экрана (320x470dp) слишком мал для шага
 * времени SnoozeDialog (TimePicker в натуральную величину, без сжатия), кнопки обрезаются по
 * границе Surface и клик по ним не срабатывает (см. аналогичный @Config в SnoozeDialogTest).
 *
 * Dispatchers.setMain не используется: snackbar/undo и UI-клики должны жить на одном Robolectric
 * main looper (см. [HushboxSnackbarHostTest]). Для undo-снэкбара нельзя вызывать composeRule.waitUntil
 * / waitForIdle до клика по "Undo" — иначе истекает 5-секундный таймаут [runUndoSnackbar].
 * Ожидание появления кнопки "Undo" — через [clickUndoWithoutExpiringSnackbar]: performClick без
 * implicit wait (runWithoutImplicitWait), иначе истекает 5-секундный таймаут [runUndoSnackbar].
 */
@Config(qualifiers = "w360dp-h800dp")
@RunWith(RobolectricTestRunner::class)
class TodayScreenSnoozeGateTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var repository: NotificationRepository
    private lateinit var viewModel: NotificationFeedViewModel
    private var notificationId: Long = -1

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
            NotificationEnricher(classifierDataRepository, criticalPackageRepository, appWhitelistRuleRepository, processingStateStore, context, CoroutineScope(SupervisorJob())),
            DateChangeSignal(),
        )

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
        database.close()
    }

    private fun getSnoozedUntil(): Long? = runBlocking(Dispatchers.IO) {
        repository.findById(notificationId)?.snoozedUntil
    }

    private fun waitForNotificationCard() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithContentDescription("Notification actions").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @OptIn(ExperimentalTestApi::class)
    private fun clickUndoWithoutExpiringSnackbar(setupClick: () -> Unit) {
        composeRule.runWithoutImplicitWait {
            setupClick()
            ShadowLooper.idleMainLooper()
            composeRule.waitUntilAtLeastOneExists(hasText("Undo"), timeoutMillis = 5_000)
            composeRule.onNodeWithText("Undo").performClick()
        }
        composeRule.waitForIdle()
    }

    private fun setContentAndOpenSnoozeDialog() {
        composeRule.setContent {
            TodayScreen(viewModel = viewModel, initialPriority = Priority.IMPORTANT, onMenuClick = {})
        }
        waitForNotificationCard()
        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Set reminder").performClick()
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
    fun `removing a reminder shows an undo snackbar that restores the snooze when tapped`() {
        runBlocking {
            repository.setSnoozedUntil(notificationId, 4_102_444_800_000L) // 2100-01-01
        }

        composeRule.setContent {
            TodayScreen(viewModel = viewModel, initialPriority = Priority.IMPORTANT, onMenuClick = {})
        }
        waitForNotificationCard()
        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Set reminder").performClick()
        composeRule.waitForIdle()

        clickUndoWithoutExpiringSnackbar { composeRule.onNodeWithText("Delete").performClick() }

        assertEquals(4_102_444_800_000L, getSnoozedUntil())
    }

    @Config(sdk = [android.os.Build.VERSION_CODES.S])
    @Test
    fun `setting a reminder shows an undo snackbar that cancels it when tapped`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)

        setContentAndOpenSnoozeDialog()

        composeRule.onNodeWithText("Next").performClick()
        composeRule.waitForIdle()
        clickUndoWithoutExpiringSnackbar { composeRule.onNodeWithText("Set").performClick() }

        assertEquals(null, getSnoozedUntil())
    }

    @Test
    fun `runUndoSnackbar delivers ActionPerformed to undo callback in this test harness`() {
        val hostState = SnackbarHostState()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        var undoCalled = false

        composeRule.setContent {
            val scope = rememberCoroutineScope()
            HushboxSnackbarHost(hostState)
            Button(onClick = {
                scope.launch {
                    runUndoSnackbar(hostState, context, "Reminder set", "Undo") { undoCalled = true }
                }
            }) { Text("show") }
        }

        composeRule.onNodeWithText("show").performClick()
        composeRule.onNodeWithText("Undo").performClick()
        composeRule.waitForIdle()

        assertTrue(undoCalled)
    }
}
