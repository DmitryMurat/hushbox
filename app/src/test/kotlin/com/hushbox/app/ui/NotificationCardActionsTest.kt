package com.hushbox.app.ui

import android.app.Notification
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
 * Кнопка "Открыть" и actions источника на карточке (P0/P1) — проверяет именно риск, который
 * не покрыт NotificationActionCacheTest: обработку PendingIntent.CanceledException на реальном
 * клике, а не просто данные в кэше. Тестируется сам NotificationCard напрямую (сделан internal),
 * без ViewModel/кэша — они уже покрыты отдельно в NotificationFeedViewModelTest.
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

    private fun setCard(contentIntent: PendingIntent? = null, sourceActions: List<Notification.Action> = emptyList()) {
        composeRule.setContent {
            NotificationCard(
                item = sampleItem(),
                onClick = {},
                onReclassifyClick = {},
                onRevertClick = {},
                onDeleteClick = {},
                onCreateRuleClick = {},
                contentIntent = contentIntent,
                sourceActions = sourceActions,
            )
        }
    }

    @Test
    fun `open button is not shown without a cached content intent`() {
        setCard(contentIntent = null)

        composeRule.onNodeWithText("Open").assertDoesNotExist()
    }

    @Test
    fun `open button appears and a valid content intent can be sent without crashing`() {
        setCard(contentIntent = somePendingIntent())

        composeRule.onNodeWithText("Open").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun `clicking open with a canceled content intent does not crash and falls back silently`() {
        val intent = somePendingIntent()
        intent.cancel()
        setCard(contentIntent = intent)

        composeRule.onNodeWithText("Open").performClick()
        composeRule.waitForIdle()
        // getLaunchIntentForPackage("com.example.app") resolves to null in the Robolectric test
        // package (no such app installed) — a thrown CanceledException here would fail the test,
        // that's the actual regression this test guards against.
    }

    @Test
    fun `a source action button renders its own title and is clickable`() {
        val action = Notification.Action.Builder(0, "Archive", somePendingIntent()).build()
        setCard(sourceActions = listOf(action))

        composeRule.onNodeWithText("Archive").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun `a canceled source action does not crash and has no fallback`() {
        val intent = somePendingIntent()
        intent.cancel()
        val action = Notification.Action.Builder(0, "Archive", intent).build()
        setCard(sourceActions = listOf(action))

        composeRule.onNodeWithText("Archive").performClick()
        composeRule.waitForIdle()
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
