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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * NotificationCardListScaffold ("Add to favorites"): пункт меню виден независимо от isFavorite
 * (не превращается в "Remove from favorites"), но повторное нажатие по уже избранному
 * уведомлению не должно вызывать onAddToFavorites второй раз — вместо этого должен показаться
 * снэкбар "Notification is already in favorites".
 */
@RunWith(RobolectricTestRunner::class)
class NotificationCardListAddToFavoritesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun item(isFavorite: Boolean) = NotificationListItem(
        notification = NotificationEntity(
            id = 1,
            notificationKey = "key-1",
            packageName = "com.example.app",
            title = "Title",
            text = "Text",
            postedAt = 0,
            isFavorite = isFavorite,
        ),
        priority = Priority.LOW,
        affinityScore = null,
        reasons = emptyList(),
        isPinned = false,
        appCategory = null,
        channelImportance = null,
        removalReasonLabel = null,
        channelId = null,
    )

    @Test
    fun `add to favorites is offered for an already favorite item and shows already-favorite snackbar without re-adding`() {
        val snackbarHostState = SnackbarHostState()
        var addToFavoritesCalls = 0

        composeRule.setContent {
            Column {
                HushboxSnackbarHost(snackbarHostState)
                NotificationCardList(
                    cards = listOf(item(isFavorite = true)),
                    emptyStateText = "empty",
                    snackbarHostState = snackbarHostState,
                    onReclassify = { _, _ -> PriorityCorrectionSnapshot(item(true).notification, classifierSnapshot = null) },
                    onDelete = { DeletedNotificationSnapshot(it.notification, features = null) },
                    onAddToFavorites = { addToFavoritesCalls++ },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Add to favorites").performClick()
        composeRule.waitForIdle()

        assertEquals(0, addToFavoritesCalls)
        composeRule.onNodeWithText("Notification is already in favorites").assertExists()
    }

    @Test
    fun `add to favorites on a non-favorite item calls onAddToFavorites and shows added snackbar`() {
        val snackbarHostState = SnackbarHostState()
        var addedItem: NotificationListItem? = null
        val nonFavorite = item(isFavorite = false)

        composeRule.setContent {
            Column {
                HushboxSnackbarHost(snackbarHostState)
                NotificationCardList(
                    cards = listOf(nonFavorite),
                    emptyStateText = "empty",
                    snackbarHostState = snackbarHostState,
                    onReclassify = { _, _ -> PriorityCorrectionSnapshot(nonFavorite.notification, classifierSnapshot = null) },
                    onDelete = { DeletedNotificationSnapshot(it.notification, features = null) },
                    onAddToFavorites = { addedItem = it },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Add to favorites").performClick()
        composeRule.waitForIdle()

        assertEquals(nonFavorite, addedItem)
        composeRule.onNodeWithText("Added to favorites").assertExists()
    }
}
