package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.notification.Priority
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Длинный текст карточки обрезается до пяти строк; шеврон в правом нижнем углу раскрывает
 * его целиком и повторным тапом возвращает обрезку, не открывая карточку.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationCardTextExpandTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun item(text: String) = NotificationListItem(
        notification = NotificationEntity(
            id = 1,
            notificationKey = "key-1",
            packageName = "com.example.app",
            title = "Title",
            text = text,
            postedAt = 0,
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

    @Test
    fun `short text has no expand chevron`() {
        composeRule.setContent {
            NotificationCard(
                item = item("One short line"),
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Show full text").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Collapse text").assertDoesNotExist()
    }

    @Test
    fun `chevron expands and collapses text longer than five lines without opening the card`() {
        var clicks = 0
        val text = (1..6).joinToString(separator = "\n") { line -> "Line $line of a long notification" }
        composeRule.setContent {
            NotificationCard(
                item = item(text),
                onClick = { clicks++ },
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Show full text").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(0, clicks)
        composeRule.onNodeWithContentDescription("Collapse text").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(0, clicks)
        composeRule.onNodeWithContentDescription("Show full text").assertIsDisplayed()
    }
}
