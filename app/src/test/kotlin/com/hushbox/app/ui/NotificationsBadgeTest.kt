package com.hushbox.app.ui

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.Priority
import com.hushbox.app.test.HiltTestActivity
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Точка-индикатор непрочитанных на вкладках [NotificationsScreen]: появляется, когда во вкладке есть
 * непрочитанные уведомления, и пропадает после того, как они прочитаны (по карточке или кнопкой
 * "пометить все прочитанными"). Использует настоящий Hilt-граф, как [MainScreenNavigationTest].
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class NotificationsBadgeTest {

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<HiltTestActivity>()

    @Inject
    lateinit var repository: NotificationRepository

    @Inject
    lateinit var processingStateStore: ProcessingStateStore

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    private fun setContent() {
        composeRule.setContent {
            HushboxTheme {
                MainScreen()
            }
        }
    }

    // Уведомление без сохранённых признаков (saveFeatures не вызывался) по умолчанию получает
    // Priority.IMPORTANT — см. NotificationFeedViewModel.toListItem.
    private fun insertUnreadNotification(key: String = "key-1", title: String = "Title") = runBlocking {
        repository.upsert(
            NotificationEntity(
                notificationKey = key,
                packageName = "com.example.app",
                title = title,
                text = "Text",
                postedAt = System.currentTimeMillis(),
            ),
        )
    }

    @Test
    fun `show all toggle starts off when show read notifications setting is disabled`() {
        setContent()

        composeRule.onNodeWithContentDescription("Show all").assertExists()
    }

    @Test
    fun `show all toggle starts on when show read notifications setting is enabled`() {
        processingStateStore.setShowReadNotifications(true)
        setContent()

        composeRule.onNodeWithContentDescription("Show unread only").assertExists()
    }

    @Test
    fun `no badges are shown when there are no unread notifications`() {
        setContent()

        composeRule.onNodeWithTag(unreadBadgeTestTag(Priority.CRITICAL), useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(unreadBadgeTestTag(Priority.IMPORTANT), useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(unreadBadgeTestTag(Priority.LOW), useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(unreadBadgeTestTag(Priority.SYSTEM), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `an unread notification shows a badge only on its own tab`() {
        insertUnreadNotification()
        setContent()

        composeRule.onNodeWithTag(unreadBadgeTestTag(Priority.IMPORTANT), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag(unreadBadgeTestTag(Priority.CRITICAL), useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(unreadBadgeTestTag(Priority.LOW), useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(unreadBadgeTestTag(Priority.SYSTEM), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `reading a notification card removes the badge from its tab`() {
        insertUnreadNotification()
        setContent()

        composeRule.onNodeWithText("Important").performClick()
        composeRule.onNodeWithTag(unreadBadgeTestTag(Priority.IMPORTANT), useUnmergedTree = true).assertExists()

        composeRule.onNodeWithText("Title").performClick()

        composeRule.onNodeWithTag(unreadBadgeTestTag(Priority.IMPORTANT), useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `mark all as read clears the badge for the current tab`() {
        insertUnreadNotification(key = "key-1", title = "Title 1")
        insertUnreadNotification(key = "key-2", title = "Title 2")
        setContent()

        composeRule.onNodeWithText("Important").performClick()
        composeRule.onNodeWithTag(unreadBadgeTestTag(Priority.IMPORTANT), useUnmergedTree = true).assertExists()

        composeRule.onNodeWithContentDescription("Mark all notifications as read").performClick()

        composeRule.onNodeWithTag(unreadBadgeTestTag(Priority.IMPORTANT), useUnmergedTree = true).assertDoesNotExist()
    }
}
