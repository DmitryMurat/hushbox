package com.hushbox.app.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.notification.Priority
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Индикатор непрочитанного (см. TabNotificationScreen.kt) переехал из точки в углу карточки в
 * значок перед заголовком — проверяем именно его видимость по [NotificationEntity.isRead], а не
 * расположение (расположение задаётся версткой Compose, не логикой).
 */
@RunWith(RobolectricTestRunner::class)
class NotificationCardUnreadIndicatorTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleItem(isRead: Boolean) = NotificationListItem(
        notification = NotificationEntity(
            id = 1,
            notificationKey = "key-1",
            packageName = "com.example.app",
            title = "Title",
            text = "Text",
            postedAt = 0,
            isRead = isRead,
        ),
        priority = Priority.IMPORTANT,
        affinityScore = null,
        reasons = emptyList(),
        isPinned = false,
        appCategory = null,
        channelImportance = null,
        removalReasonLabel = null,
        channelId = null,
    )

    private fun setCard(isRead: Boolean, showUnreadIndicator: Boolean = true) {
        composeRule.setContent {
            NotificationCard(
                item = sampleItem(isRead = isRead),
                onClick = {},
                onReclassifyClick = {},
                onRevertClick = {},
                onDeleteClick = {},
                showUnreadIndicator = showUnreadIndicator,
            )
        }
    }

    @Test
    fun `unread notification shows the unread indicator`() {
        setCard(isRead = false)

        composeRule.onNodeWithContentDescription("Unread").assertExists()
    }

    @Test
    fun `read notification hides the unread indicator`() {
        setCard(isRead = true)

        composeRule.onNodeWithContentDescription("Unread").assertDoesNotExist()
    }

    @Test
    fun `unread notification hides the indicator when showUnreadIndicator is false`() {
        setCard(isRead = false, showUnreadIndicator = false)

        composeRule.onNodeWithContentDescription("Unread").assertDoesNotExist()
    }
}
