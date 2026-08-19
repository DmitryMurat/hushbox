package com.hushbox.app.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.notification.Priority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Пункт меню "Open app" (P0) — карточка сама по себе действий не показывает (см. PLAN.md).
 * Точный contentIntent исходного уведомления убран целиком (Android 14+ Background Activity
 * Launch policy молча блокирует send() для чужого PendingIntent, без CanceledException — фоллбэк
 * не срабатывал), поэтому пункт меню всегда делает generic-запуск через getLaunchIntentForPackage.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationCardActionsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleItem(priority: Priority = Priority.IMPORTANT, matchesRule: Boolean = false) = NotificationListItem(
        notification = NotificationEntity(
            id = 1,
            notificationKey = "key-1",
            packageName = "com.example.app",
            title = "Title",
            text = "Text",
            postedAt = 0,
        ),
        priority = priority,
        affinityScore = null,
        reasons = emptyList(),
        isPinned = false,
        appCategory = null,
        channelImportance = null,
        removalReasonLabel = null,
        channelId = null,
        matchesRule = matchesRule,
    )

    private fun setCard(
        favoritesScreen: Boolean = false,
        priority: Priority = Priority.IMPORTANT,
        matchesRule: Boolean = false,
        showReclassifyAction: Boolean = true,
        onSnoozeClick: () -> Unit = {},
        onReclassifyClick: (Priority) -> Unit = {},
    ) {
        composeRule.setContent {
            NotificationCard(
                item = sampleItem(priority, matchesRule),
                onClick = {},
                onReclassifyClick = onReclassifyClick,
                onDeleteClick = {},
                favoritesScreen = favoritesScreen,
                showReclassifyAction = showReclassifyAction,
                onSnoozeClick = onSnoozeClick,
            )
        }
    }

    private fun openMenuAndClickOpenApp() {
        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Open app").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun `open app menu item does not crash without an installed target package`() {
        setCard()

        openMenuAndClickOpenApp()
        // getLaunchIntentForPackage("com.example.app") resolves to null in the Robolectric test
        // package (no such app installed) — this test guards against a crash on that path.
    }

    @Test
    fun `copy text menu item copies title and body to the clipboard`() {
        setCard()

        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Copy text").performClick()
        composeRule.waitForIdle()

        val context = ApplicationProvider.getApplicationContext<Context>()
        val clipboardManager = context.getSystemService(ClipboardManager::class.java)
        assertEquals("Title\nText", clipboardManager.primaryClip?.getItemAt(0)?.text.toString())
    }

    @Test
    fun `snooze menu item invokes onSnoozeClick`() {
        var clicked = false
        setCard(onSnoozeClick = { clicked = true })

        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Set reminder").performClick()
        composeRule.waitForIdle()

        assertTrue(clicked)
    }

    @Test
    fun `snooze menu item is hidden on the favorites screen`() {
        setCard(favoritesScreen = true)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Set reminder").assertDoesNotExist()
    }

    @Test
    fun `snooze menu item is hidden for system notifications`() {
        setCard(priority = Priority.SYSTEM)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Set reminder").assertDoesNotExist()
    }

    @Test
    fun `mark important menu item invokes onReclassifyClick with IMPORTANT`() {
        var target: Priority? = null
        setCard(priority = Priority.LOW, onReclassifyClick = { target = it })

        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Move to important").performClick()
        composeRule.waitForIdle()

        assertEquals(Priority.IMPORTANT, target)
    }

    @Test
    fun `mark important menu item is hidden when already important`() {
        setCard(priority = Priority.IMPORTANT)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to important").assertDoesNotExist()
    }

    @Test
    fun `mark important menu item is hidden for critical notifications`() {
        setCard(priority = Priority.CRITICAL)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to important").assertDoesNotExist()
    }

    @Test
    fun `mark important menu item is hidden on the favorites screen`() {
        setCard(priority = Priority.LOW, favoritesScreen = true)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to important").assertDoesNotExist()
    }

    @Test
    fun `mark important menu item is hidden when showReclassifyAction is false`() {
        setCard(priority = Priority.LOW, showReclassifyAction = false)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to important").assertDoesNotExist()
    }

    @Test
    fun `mark important menu item is hidden when the notification matches an allowlist rule`() {
        setCard(priority = Priority.LOW, matchesRule = true)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to important").assertDoesNotExist()
    }
}
