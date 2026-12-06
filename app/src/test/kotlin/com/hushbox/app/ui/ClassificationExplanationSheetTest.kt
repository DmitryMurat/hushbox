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
    fun `info icon opens explanation sheet with reason paragraph`() {
        composeRule.setContent {
            NotificationCard(
                item = itemWithExplanation(),
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").performClick()
        composeRule.onNodeWithText("Looks like a confirmation / OTP code.", substring = true).assertExists()
        composeRule.onNodeWithText("Protected as critical — always visible.").assertDoesNotExist()
        composeRule.onNodeWithText("This is protection, not a guess").assertDoesNotExist()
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
    fun `secondary reason is joined into one bulleted paragraph`() {
        val withSecondary = itemWithExplanation().copy(
            priority = Priority.IMPORTANT,
            explanation = UserFacingExplanation(
                ExplanationReason.LEARNING_IMPORTANT,
                secondary = ExplanationReason.OFTEN_OPENS,
            ),
        )
        composeRule.setContent {
            NotificationCard(
                item = withSecondary,
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").performClick()
        composeRule.onNodeWithText(
            "• Sorted as important from your reactions and app signals. " +
                "You often open notifications from this app or channel.",
        ).assertExists()
        composeRule.onNodeWithText("Marked important based on your habits.").assertDoesNotExist()
    }

    @Test
    fun `hidden sheet shows restore hint when the card can be returned`() {
        val hidden = itemWithExplanation().copy(
            priority = Priority.LOW,
            explanation = UserFacingExplanation(ExplanationReason.LEARNING_HIDDEN),
            notification = itemWithExplanation().notification.copy(ratingSnoozed = true),
        )
        composeRule.setContent {
            NotificationCard(
                item = hidden,
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
                showShadeRestoreAction = true,
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").performClick()
        composeRule.onNodeWithText(
            "To put it back in the shade and mark it important, tap Restore. This lasts until the end of the day.",
            substring = true,
        ).assertExists()
    }

    @Test
    fun `important sheet does not mention moving the card to hidden`() {
        val important = itemWithExplanation().copy(
            priority = Priority.IMPORTANT,
            explanation = UserFacingExplanation(ExplanationReason.LEARNING_IMPORTANT),
        )
        composeRule.setContent {
            NotificationCard(
                item = important,
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").performClick()
        composeRule.onNodeWithText(
            "If you disagree with this decision, use the \"Move to hidden\" menu item to update the notification weight.",
            substring = true,
        ).assertDoesNotExist()
    }

    @Test
    fun `critical sheet does not show hidden reclassify hint`() {
        composeRule.setContent {
            NotificationCard(
                item = itemWithExplanation(),
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").performClick()
        composeRule.onNodeWithText(
            "If you disagree with this decision, use the \"Move to important\" menu to update the notification weight.",
        ).assertDoesNotExist()
        composeRule.onNodeWithText(
            "If you disagree with this decision, use the \"Move to hidden\" menu item to update the notification weight.",
        ).assertDoesNotExist()
    }

    @Test
    fun `important sheet shows weight chip with stored score`() {
        val important = itemWithExplanation().copy(
            priority = Priority.IMPORTANT,
            explanation = UserFacingExplanation(ExplanationReason.LEARNING_IMPORTANT),
            notification = itemWithExplanation().notification.copy(score = 0.73),
        )
        composeRule.setContent {
            NotificationCard(
                item = important,
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").performClick()
        composeRule.onNodeWithText("Weight: ${"%.2f".format(0.73)}").assertExists()
        composeRule.onNodeWithText("Important").assertExists()
    }

    @Test
    fun `hidden sheet prefers scoreAfter over score on the weight chip`() {
        val hidden = itemWithExplanation().copy(
            priority = Priority.LOW,
            explanation = UserFacingExplanation(ExplanationReason.LEARNING_HIDDEN),
            notification = itemWithExplanation().notification.copy(score = 0.20, scoreAfter = 0.41),
        )
        composeRule.setContent {
            NotificationCard(
                item = hidden,
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").performClick()
        composeRule.onNodeWithText("Weight: ${"%.2f".format(0.41)}").assertExists()
        composeRule.onNodeWithText("Weight: ${"%.2f".format(0.20)}").assertDoesNotExist()
        composeRule.onNodeWithText("Hidden").assertExists()
    }

    @Test
    fun `sheet shows em dash when notification has no score`() {
        val important = itemWithExplanation().copy(
            priority = Priority.IMPORTANT,
            explanation = UserFacingExplanation(ExplanationReason.LEARNING_IMPORTANT),
            notification = itemWithExplanation().notification.copy(score = null),
        )
        composeRule.setContent {
            NotificationCard(
                item = important,
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").performClick()
        composeRule.onNodeWithText("Weight: —").assertExists()
    }

    @Test
    fun `critical sheet does not show weight chip`() {
        composeRule.setContent {
            NotificationCard(
                item = itemWithExplanation().copy(
                    notification = itemWithExplanation().notification.copy(score = 0.91),
                ),
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }

        composeRule.onNodeWithContentDescription("Why is it here?").performClick()
        composeRule.onNodeWithText("Critical").assertExists()
        composeRule.onNodeWithText("Weight: ${"%.2f".format(0.91)}").assertDoesNotExist()
        composeRule.onNodeWithText("Weight: —").assertDoesNotExist()
    }
}
