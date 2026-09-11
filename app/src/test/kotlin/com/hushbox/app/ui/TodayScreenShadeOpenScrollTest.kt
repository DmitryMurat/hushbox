package com.hushbox.app.ui
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.contentTemplatePromoter

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.R
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.NotificationEntity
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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Тап по шторке должен открыть вкладку «Скрытые» и прокрутить список к верхнему непрочитанному.
 * Покрывает проводку [TodayScreen] (`openToken` → [ScrollUpToUnreadAboveFocusEffect], consume
 * после yield) — тот слой, где регресс «список остался проскролленным» доходил до телефона.
 */
@Config(qualifiers = "w360dp-h800dp")
@RunWith(RobolectricTestRunner::class)
class TodayScreenShadeOpenScrollTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var viewModel: NotificationFeedViewModel
    private val now = System.currentTimeMillis()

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
        insertHiddenList()
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        database.close()
    }

    @Test
    fun `opening Hidden from shade while already on Hidden scrolls to the newest unread`() {
        var openToken by mutableStateOf<Any?>(null)
        composeRule.setContent {
            TodayScreen(
                viewModel = viewModel,
                initialPriority = Priority.LOW,
                openToken = openToken,
                onOpenConsumed = { if (openToken == it) openToken = null },
                onMenuClick = {},
            )
        }
        waitForNewestHidden()
        scrollHiddenListDown()
        composeRule.onNodeWithText(NEWEST_TITLE).assertIsNotDisplayed()

        openToken = 1
        composeRule.waitForIdle()

        composeRule.onNodeWithText(NEWEST_TITLE).assertIsDisplayed()
        composeRule.onNode(hasText(hiddenTabLabel()) and hasClickAction()).assertIsSelected()
    }

    @Test
    fun `opening Hidden from shade while on another tab switches and scrolls to the newest unread`() {
        var openToken by mutableStateOf<Any?>(null)
        var initialPriority by mutableStateOf<Priority?>(Priority.IMPORTANT)
        composeRule.setContent {
            TodayScreen(
                viewModel = viewModel,
                initialPriority = initialPriority,
                openToken = openToken,
                onOpenConsumed = { if (openToken == it) openToken = null },
                onMenuClick = {},
            )
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasText(hiddenTabLabel()) and hasClickAction()).performClick()
        waitForNewestHidden()
        scrollHiddenListDown()
        composeRule.onNode(hasText(importantTabLabel()) and hasClickAction()).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(NEWEST_TITLE).assertIsNotDisplayed()

        initialPriority = Priority.LOW
        openToken = 2
        composeRule.waitForIdle()

        composeRule.onNode(hasText(hiddenTabLabel()) and hasClickAction()).assertIsSelected()
        composeRule.onNodeWithText(NEWEST_TITLE).assertIsDisplayed()
    }

    @Test
    fun `a second shade tap scrolls again after the user scrolled back down`() {
        var openToken by mutableStateOf<Any?>(null)
        composeRule.setContent {
            TodayScreen(
                viewModel = viewModel,
                initialPriority = Priority.LOW,
                openToken = openToken,
                onOpenConsumed = { if (openToken == it) openToken = null },
                onMenuClick = {},
            )
        }
        waitForNewestHidden()
        scrollHiddenListDown()
        openToken = 1
        composeRule.waitForIdle()
        composeRule.onNodeWithText(NEWEST_TITLE).assertIsDisplayed()

        scrollHiddenListDown()
        composeRule.onNodeWithText(NEWEST_TITLE).assertIsNotDisplayed()

        openToken = 2
        composeRule.waitForIdle()

        composeRule.onNodeWithText(NEWEST_TITLE).assertIsDisplayed()
    }

    @Test
    fun `shade tap after a new unread arrives above a scrolled Hidden list brings it on screen`() {
        var openToken by mutableStateOf<Any?>(null)
        composeRule.setContent {
            TodayScreen(
                viewModel = viewModel,
                initialPriority = Priority.LOW,
                openToken = openToken,
                onOpenConsumed = { if (openToken == it) openToken = null },
                onMenuClick = {},
            )
        }
        waitForNewestHidden()
        scrollHiddenListDown()

        runBlocking {
            database.notificationDao().insert(
                NotificationEntity(
                    notificationKey = "hidden-brand-new",
                    packageName = "com.example.app",
                    title = BRAND_NEW_TITLE,
                    text = "Text",
                    postedAt = now + 5_000L,
                    isRead = false,
                    correctedPriority = Priority.LOW,
                ),
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(BRAND_NEW_TITLE).assertDoesNotExist()

        openToken = 3
        composeRule.waitForIdle()

        composeRule.onNodeWithText(BRAND_NEW_TITLE).assertIsDisplayed()
    }

    private fun insertHiddenList() {
        runBlocking {
            repeat(HIDDEN_COUNT) { index ->
                database.notificationDao().insert(hiddenEntity(index = index, isRead = index != 0))
            }
        }
    }

    private fun hiddenEntity(index: Int, isRead: Boolean) = NotificationEntity(
        notificationKey = "hidden-$index",
        packageName = "com.example.app",
        title = if (index == 0) NEWEST_TITLE else "Older hidden $index",
        text = "Text",
        postedAt = now - index * 1_000L,
        isRead = isRead,
        correctedPriority = Priority.LOW,
    )

    private fun waitForNewestHidden() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(NEWEST_TITLE).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(NEWEST_TITLE).assertIsDisplayed()
    }

    private fun scrollHiddenListDown() {
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(SCROLL_DOWN_INDEX)
        composeRule.waitForIdle()
    }

    private fun hiddenTabLabel() =
        ApplicationProvider.getApplicationContext<android.content.Context>().getString(R.string.tab_low)

    private fun importantTabLabel() =
        ApplicationProvider.getApplicationContext<android.content.Context>().getString(R.string.tab_important)

    companion object {
        private const val NEWEST_TITLE = "Newest hidden unread"
        private const val BRAND_NEW_TITLE = "Brand new hidden unread"
        private const val HIDDEN_COUNT = 30
        private const val SCROLL_DOWN_INDEX = 20
    }
}
