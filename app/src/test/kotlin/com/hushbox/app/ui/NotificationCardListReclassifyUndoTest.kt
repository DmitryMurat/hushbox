package com.hushbox.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.notification.DeletedNotificationSnapshot
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.PriorityCorrectionSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * NotificationCardListScaffold (реклассификация + снэкбар "Undo") собирает снимок из
 * [PriorityCorrectionSnapshot], который вернул onReclassify, и передаёт РОВНО ЕГО ЖЕ в
 * onRevertCorrection при нажатии "Undo" — не пересобирает состояние заново. Так снэкбар может
 * откатить коррекцию точным восстановлением снимка (веса пары пакет+канал/affinity), а не
 * компенсирующим шагом SGD в обратную сторону — см. ClassifierFeedbackUseCase.revertCorrection.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationCardListReclassifyUndoTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun listItem(priority: Priority) = NotificationListItem(
        notification = NotificationEntity(
            id = 1,
            notificationKey = "key-1",
            packageName = "com.example.app",
            title = "Title",
            text = "Text",
            postedAt = 0,
            ratingSnoozed = true,
        ),
        priority = priority,
        affinityScore = null,
        reasons = emptyList(),
        isPinned = false,
        appCategory = null,
        channelImportance = null,
        removalReasonLabel = null,
        channelId = null,
    )

    @Test
    fun `undo in the snackbar passes the exact snapshot returned by onReclassify to onRevertCorrection`() {
        val item = listItem(Priority.LOW)
        val snackbarHostState = SnackbarHostState()
        val expectedSnapshot = PriorityCorrectionSnapshot(item.notification, classifierSnapshot = null)
        var reclassifyArgs: Pair<NotificationListItem, Priority>? = null
        var revertedSnapshot: PriorityCorrectionSnapshot? = null

        composeRule.setContent {
            Column {
                HushboxSnackbarHost(snackbarHostState)
                NotificationCardList(
                    cards = listOf(item),
                    emptyStateText = "empty",
                    snackbarHostState = snackbarHostState,
                    onReclassify = { clickedItem, priority ->
                        reclassifyArgs = clickedItem to priority
                        expectedSnapshot
                    },
                    onRevertCorrection = { snapshot -> revertedSnapshot = snapshot },
                    onDelete = { DeletedNotificationSnapshot(it.notification, features = null) },
                    showShadeRestoreAction = true,
                )
            }
        }

        composeRule.onNodeWithContentDescription("Restore notification").performClick()
        composeRule.waitForIdle()

        assertEquals(item to Priority.IMPORTANT, reclassifyArgs)
        composeRule.onNodeWithText("Moved to important").assertExists()

        composeRule.onNodeWithText("Undo").performClick()
        composeRule.waitForIdle()

        // Тот же объект снимка, что вернул onReclassify, а не заново собранный из текущего item —
        // именно это и отличает откат по снимку от старой компенсирующей логики.
        assertSame(expectedSnapshot, revertedSnapshot)
    }

    @Test
    fun `move to hidden is not offered in the card menu`() {
        val item = listItem(Priority.IMPORTANT)
        composeRule.setContent {
            NotificationCardList(
                cards = listOf(item),
                emptyStateText = "empty",
                onReclassify = { _, _ -> error("not used") },
                onDelete = { DeletedNotificationSnapshot(it.notification, features = null) },
            )
        }

        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Move to hidden").assertDoesNotExist()
    }
}
