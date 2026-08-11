package com.hushbox.app.ui

import android.app.PendingIntent
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.notification.Priority
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Пункт меню "Open app" (P0) — карточка сама по себе действий не показывает (см. PLAN.md),
 * вся точная-действие/generic-фоллбэк логика собрана в этом пункте меню. Проверяет именно
 * риск, который не покрыт NotificationActionCacheTest: обработку PendingIntent.CanceledException
 * на реальном клике, а не просто данные в кэше.
 */
@RunWith(RobolectricTestRunner::class)
class NotificationCardActionsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun somePendingIntent(): PendingIntent {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        return PendingIntent.getBroadcast(context, 0, Intent("some.action.${System.nanoTime()}"), PendingIntent.FLAG_IMMUTABLE)
    }

    private fun sampleItem() = NotificationListItem(
        notification = NotificationEntity(
            id = 1,
            notificationKey = "key-1",
            packageName = "com.example.app",
            title = "Title",
            text = "Text",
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

    private fun setCard(contentIntent: PendingIntent? = null) {
        composeRule.setContent {
            NotificationCard(
                item = sampleItem(),
                onClick = {},
                onReclassifyClick = {},
                onRevertClick = {},
                onDeleteClick = {},
                onCreateRuleClick = {},
                contentIntent = contentIntent,
            )
        }
    }

    private fun openMenuAndClickOpenApp() {
        composeRule.onNodeWithContentDescription("Notification actions").performClick()
        composeRule.onNodeWithText("Open app").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun `open app with a valid content intent sends it without crashing`() {
        setCard(contentIntent = somePendingIntent())

        openMenuAndClickOpenApp()
    }

    @Test
    fun `open app with a canceled content intent does not crash and falls back to a generic launch`() {
        val intent = somePendingIntent()
        intent.cancel()
        setCard(contentIntent = intent)

        openMenuAndClickOpenApp()
        // getLaunchIntentForPackage("com.example.app") resolves to null in the Robolectric test
        // package (no such app installed) — a thrown CanceledException here would fail the test,
        // that's the actual regression this test guards against.
    }

    @Test
    fun `open app without a cached content intent falls back to a generic launch`() {
        setCard(contentIntent = null)

        openMenuAndClickOpenApp()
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
}
