package com.hushbox.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import com.hushbox.app.R
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.notification.Priority
import com.hushbox.app.ui.nav.HushboxDestination
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.testing.HiltAndroidTest
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * Сквозной путь тапа по шторке, пока MainScreen уже скомпонован (onNewIntent): NavDisplay
 * кэширует NavEntry, и без snapshot-сигнала список «Скрытых» не скроллится. Ловит регресс
 * до установки на телефон — в отличие от изолированного [ScrollUpToUnreadAboveFocusEffectTest].
 */
@HiltAndroidTest
@Config(qualifiers = "w360dp-h800dp")
class MainScreenShadeOpenScrollTest : HiltComposeScreenTest() {

    @Inject
    lateinit var lastScreenStore: LastScreenStore

    @Inject
    lateinit var repository: NotificationRepository

    @Test
    fun `late launch target on already open Hidden tab scrolls to the newest unread`() {
        lastScreenStore.setLastTabPriority(Priority.LOW)
        insertHiddenList()
        val launchTarget = mutableStateOf<LaunchTarget?>(null)

        composeRule.setContent {
            HushboxTheme {
                MainScreen(
                    launchTarget = launchTarget.value,
                    onLaunchTargetConsumed = { launchTarget.value = null },
                )
            }
        }
        waitForNewestHidden()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(SCROLL_DOWN_INDEX)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(NEWEST_TITLE).assertIsNotDisplayed()

        launchTarget.value = LaunchTarget(HushboxDestination.Main, priority = Priority.LOW, id = 1)
        composeRule.waitForIdle()

        composeRule.onNode(hasText(string(R.string.tab_low)) and hasClickAction()).assertIsSelected()
        composeRule.onNodeWithText(NEWEST_TITLE).assertIsDisplayed()
    }

    @Test
    fun `late launch target from another tab opens Hidden and scrolls to the newest unread`() {
        lastScreenStore.setLastTabPriority(Priority.IMPORTANT)
        insertHiddenList()
        val launchTarget = mutableStateOf<LaunchTarget?>(null)

        composeRule.setContent {
            HushboxTheme {
                MainScreen(
                    launchTarget = launchTarget.value,
                    onLaunchTargetConsumed = { launchTarget.value = null },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNode(hasText(string(R.string.tab_low)) and hasClickAction()).performClick()
        waitForNewestHidden()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(SCROLL_DOWN_INDEX)
        composeRule.waitForIdle()
        composeRule.onNode(hasText(string(R.string.tab_important)) and hasClickAction()).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(NEWEST_TITLE).assertIsNotDisplayed()

        launchTarget.value = LaunchTarget(HushboxDestination.Main, priority = Priority.LOW, id = 2)
        composeRule.waitForIdle()

        composeRule.onNode(hasText(string(R.string.tab_low)) and hasClickAction()).assertIsSelected()
        composeRule.onNodeWithText(NEWEST_TITLE).assertIsDisplayed()
    }

    private fun insertHiddenList() {
        val now = System.currentTimeMillis()
        runBlocking {
            repeat(HIDDEN_COUNT) { index ->
                repository.upsert(
                    NotificationEntity(
                        notificationKey = "shade-hidden-$index",
                        packageName = "com.example.app",
                        title = if (index == 0) NEWEST_TITLE else "Older hidden $index",
                        text = "Text",
                        postedAt = now - index * 1_000L,
                        isRead = index != 0,
                        correctedPriority = Priority.LOW,
                    ),
                )
            }
        }
    }

    private fun waitForNewestHidden() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText(NEWEST_TITLE).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(NEWEST_TITLE).assertIsDisplayed()
    }

    companion object {
        private const val NEWEST_TITLE = "Newest hidden unread"
        private const val HIDDEN_COUNT = 30
        private const val SCROLL_DOWN_INDEX = 20
    }
}
