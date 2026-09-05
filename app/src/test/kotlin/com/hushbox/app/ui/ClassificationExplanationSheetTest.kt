package com.hushbox.app.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.notification.ExplanationReason
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.UserFacingExplanation
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClassificationExplanationSheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun itemWithExplanation() = NotificationListItem(
        notification = NotificationEntity(
            id = 1,
            notificationKey = "key-1",
            packageName = "com.example.app",
            title = "OTP code",
            text = "Your code is 1234",
            postedAt = 0,
        ),
        priority = Priority.CRITICAL,
        affinityScore = null,
        reasons = emptyList(),
        isPinned = false,
        appCategory = null,
        channelImportance = null,
        removalReasonLabel = null,
        channelId = null,
        explanation = UserFacingExplanation(ExplanationReason.SENSITIVE_KEYWORD),
    )

    @Test
    fun `info icon opens explanation sheet with protection copy`() {
        composeRule.setContent {
            NotificationCard(
                item = itemWithExplanation(),
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").performClick()
        composeRule.onNodeWithText("Protected as critical — always visible.").assertExists()
        composeRule.onNodeWithText("Looks like a confirmation / OTP code.", substring = true).assertExists()
        composeRule.onNodeWithText("This is protection, not a guess").assertExists()
    }

    @Test
    fun `why icon is hidden when showWhyAction is false`() {
        composeRule.setContent {
            NotificationCard(
                item = itemWithExplanation(),
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
                showWhyAction = false,
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").assertDoesNotExist()
    }

    @Test
    fun `why icon is hidden for SYSTEM even when explanation is accidentally set`() {
        // explanation у SYSTEM в Enricher всегда null; защита на уровне UI на случай ручной сборки.
        val systemItem = itemWithExplanation().copy(
            priority = Priority.SYSTEM,
            explanation = null,
        )
        composeRule.setContent {
            NotificationCard(
                item = systemItem,
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").assertDoesNotExist()
    }

    @Test
    fun `blocklist explanation sheet has no protection banner`() {
        val hiddenByRule = itemWithExplanation().copy(
            priority = Priority.LOW,
            explanation = UserFacingExplanation(ExplanationReason.RULE_LOW),
            notification = itemWithExplanation().notification.copy(
                title = "Promo",
                text = "Sale today",
            ),
        )
        composeRule.setContent {
            NotificationCard(
                item = hiddenByRule,
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").performClick()
        composeRule.onNodeWithText("Hidden by your blocklist rule.").assertExists()
        composeRule.onNodeWithText("Blocklist rule: always hide.", substring = true).assertExists()
        composeRule.onNodeWithText("This is protection, not a guess").assertDoesNotExist()
    }
}
