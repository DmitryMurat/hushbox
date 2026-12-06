package com.hushbox.app.ui

import android.content.Intent
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.notification.Priority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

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

    private fun sampleItem(
        priority: Priority = Priority.IMPORTANT,
        matchesRule: Boolean = false,
        title: String? = "Title",
        text: String? = "Text",
        systemRedactedSensitive: Boolean = false,
        ratingSnoozed: Boolean = false,
    ) = NotificationListItem(
        notification = NotificationEntity(
            id = 1,
            notificationKey = "key-1",
            packageName = "com.example.app",
            title = title,
            text = text,
            postedAt = 0,
            ratingSnoozed = ratingSnoozed,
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
        systemRedactedSensitive = systemRedactedSensitive,
    )

    @Test
    fun `system-redacted card shows Hidden by system instead of an empty title`() {
        composeRule.setContent {
            NotificationCard(
                item = sampleItem(title = "", text = "Sensitive notification content hidden", systemRedactedSensitive = true),
                onClick = {},
                onReclassifyClick = {},
                onDeleteClick = {},
            )
        }

        composeRule.onNodeWithText("Hidden by system").assertExists()
    }

    private fun setCard(
        favoritesScreen: Boolean = false,
        priority: Priority = Priority.IMPORTANT,
        matchesRule: Boolean = false,
        title: String? = "Title",
        text: String? = "Text",
        showReclassifyAction: Boolean = true,
        showShadeRestoreAction: Boolean = false,
        ratingSnoozed: Boolean = false,
        onSnoozeClick: () -> Unit = {},
        onReclassifyClick: (Priority) -> Unit = {},
    ) {
        composeRule.setContent {
            NotificationCard(
                item = sampleItem(priority, matchesRule, title, text, ratingSnoozed = ratingSnoozed),
                onClick = {},
                onReclassifyClick = onReclassifyClick,
                onDeleteClick = {},
                favoritesScreen = favoritesScreen,
                showReclassifyAction = showReclassifyAction,
                showShadeRestoreAction = showShadeRestoreAction,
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
    fun `share menu item starts a share chooser with title and body`() {
        setCard()

        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Share…").performClick()
        composeRule.waitForIdle()

        val application = ApplicationProvider.getApplicationContext<android.app.Application>()
        val chooserIntent = shadowOf(application).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooserIntent.action)
        val sendIntent = IntentCompat.getParcelableExtra(chooserIntent, Intent.EXTRA_INTENT, Intent::class.java)
        assertEquals(Intent.ACTION_SEND, sendIntent?.action)
        assertEquals("text/plain", sendIntent?.type)
        assertEquals("Title\nText", sendIntent?.getStringExtra(Intent.EXTRA_TEXT))
    }

    @Test
    fun `share menu item omits null title and body instead of the literal word null`() {
        setCard(title = null, text = null)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Share…").performClick()
        composeRule.waitForIdle()

        val application = ApplicationProvider.getApplicationContext<android.app.Application>()
        val chooserIntent = shadowOf(application).nextStartedActivity
        val sendIntent = IntentCompat.getParcelableExtra(chooserIntent, Intent.EXTRA_INTENT, Intent::class.java)
        assertEquals("\n", sendIntent?.getStringExtra(Intent.EXTRA_TEXT))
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
    fun `restore icon invokes onReclassifyClick with IMPORTANT`() {
        var target: Priority? = null
        setCard(
            priority = Priority.LOW,
            ratingSnoozed = true,
            showShadeRestoreAction = true,
            onReclassifyClick = { target = it },
        )

        composeRule.onNodeWithContentDescription("Restore notification").performClick()
        composeRule.waitForIdle()

        assertEquals(Priority.IMPORTANT, target)
    }

    @Test
    fun `reclassify menu items are gone`() {
        setCard(priority = Priority.IMPORTANT)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to important").assertDoesNotExist()
        composeRule.onNodeWithText("Move to hidden").assertDoesNotExist()
    }

    @Test
    fun `restore icon is hidden when the card was not rating-snoozed`() {
        setCard(priority = Priority.LOW, showShadeRestoreAction = true)

        composeRule.onNodeWithContentDescription("Restore notification").assertDoesNotExist()
    }

    @Test
    fun `mark important menu item is hidden for critical notifications`() {
        setCard(priority = Priority.CRITICAL)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to important").assertDoesNotExist()
        composeRule.onNodeWithText("Move to hidden").assertDoesNotExist()
    }

    @Test
    fun `mark important menu item is hidden on the favorites screen`() {
        setCard(priority = Priority.LOW, favoritesScreen = true)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to important").assertDoesNotExist()
    }

    @Test
    fun `mark hidden menu item is hidden on the favorites screen`() {
        setCard(priority = Priority.IMPORTANT, favoritesScreen = true)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to hidden").assertDoesNotExist()
    }

    @Test
    fun `mark important menu item is hidden when showReclassifyAction is false`() {
        setCard(priority = Priority.LOW, showReclassifyAction = false)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to important").assertDoesNotExist()
    }

    @Test
    fun `mark hidden menu item is hidden when showReclassifyAction is false`() {
        setCard(priority = Priority.IMPORTANT, showReclassifyAction = false)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to hidden").assertDoesNotExist()
    }

    @Test
    fun `mark important menu item is hidden when the notification matches an allowlist rule`() {
        setCard(priority = Priority.LOW, matchesRule = true)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to important").assertDoesNotExist()
    }

    @Test
    fun `mark hidden menu item is hidden when the notification matches an allowlist rule`() {
        setCard(priority = Priority.IMPORTANT, matchesRule = true)

        composeRule.onNodeWithContentDescription("Notification actions").performClick()

        composeRule.onNodeWithText("Move to hidden").assertDoesNotExist()
    }
}
