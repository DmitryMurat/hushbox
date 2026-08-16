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
 * Иконка статуса белого/чёрного списка под иконкой приложения (см. TabNotificationScreen.kt) —
 * показывается только когда явно включена (`showListStatusIcon`, актуально для экрана «История»)
 * и соответствует флагам [NotificationEntity.isWhitelisted]/[NotificationEntity.isBlacklisted].
 */
@RunWith(RobolectricTestRunner::class)
class NotificationCardListStatusIconTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleItem(isWhitelisted: Boolean, isBlacklisted: Boolean) = NotificationListItem(
        notification = NotificationEntity(
            id = 1,
            notificationKey = "key-1",
            packageName = "com.example.app",
            title = "Title",
            text = "Text",
            postedAt = 0,
            isWhitelisted = isWhitelisted,
            isBlacklisted = isBlacklisted,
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

    private fun setCard(isWhitelisted: Boolean, isBlacklisted: Boolean, showListStatusIcon: Boolean) {
        composeRule.setContent {
            NotificationCard(
                item = sampleItem(isWhitelisted = isWhitelisted, isBlacklisted = isBlacklisted),
                onClick = {},
                onReclassifyClick = {},
                onRevertClick = {},
                onDeleteClick = {},
                showListStatusIcon = showListStatusIcon,
            )
        }
    }

    @Test
    fun `whitelisted notification shows check circle icon when enabled`() {
        setCard(isWhitelisted = true, isBlacklisted = false, showListStatusIcon = true)

        composeRule.onNodeWithContentDescription("Whitelisted").assertExists()
        composeRule.onNodeWithContentDescription("Blacklisted").assertDoesNotExist()
    }

    @Test
    fun `blacklisted notification shows cancel icon when enabled`() {
        setCard(isWhitelisted = false, isBlacklisted = true, showListStatusIcon = true)

        composeRule.onNodeWithContentDescription("Blacklisted").assertExists()
        composeRule.onNodeWithContentDescription("Whitelisted").assertDoesNotExist()
    }

    @Test
    fun `notification without list status shows neither icon`() {
        setCard(isWhitelisted = false, isBlacklisted = false, showListStatusIcon = true)

        composeRule.onNodeWithContentDescription("Whitelisted").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Blacklisted").assertDoesNotExist()
    }

    @Test
    fun `icon is hidden when showListStatusIcon is disabled`() {
        setCard(isWhitelisted = true, isBlacklisted = false, showListStatusIcon = false)

        composeRule.onNodeWithContentDescription("Whitelisted").assertDoesNotExist()
    }

    @Test
    fun `whitelist takes priority when both flags are set`() {
        setCard(isWhitelisted = true, isBlacklisted = true, showListStatusIcon = true)

        composeRule.onNodeWithContentDescription("Whitelisted").assertExists()
        composeRule.onNodeWithContentDescription("Blacklisted").assertDoesNotExist()
    }
}
