package com.hushbox.app.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import kotlinx.coroutines.launch
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HushboxSnackbarHostTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `shows action button and triggers it when actionLabel is set`() {
        val hostState = SnackbarHostState()
        var actionPerformed = false

        composeRule.setContent {
            val scope = rememberCoroutineScope()
            HushboxSnackbarHost(hostState)
            androidx.compose.material3.Button(onClick = {
                scope.launch {
                    if (hostState.showSnackbar(message = "Saved", actionLabel = "Undo") ==
                        androidx.compose.material3.SnackbarResult.ActionPerformed
                    ) {
                        actionPerformed = true
                    }
                }
            }) { androidx.compose.material3.Text("show") }
        }

        composeRule.onNodeWithText("show").performClick()
        composeRule.onNodeWithText("Saved").assertIsDisplayed()
        composeRule.onNodeWithText("Undo").assertIsDisplayed()
        composeRule.onNodeWithText("Undo").performClick()

        assertTrue(actionPerformed)
    }

    @Test
    fun `does not show an action button when actionLabel is null`() {
        val hostState = SnackbarHostState()

        composeRule.setContent {
            val scope = rememberCoroutineScope()
            HushboxSnackbarHost(hostState)
            androidx.compose.material3.Button(onClick = {
                scope.launch { hostState.showSnackbar(message = "Saved") }
            }) { androidx.compose.material3.Text("show") }
        }

        composeRule.onNodeWithText("show").performClick()
        composeRule.onNodeWithText("Saved").assertIsDisplayed()
        composeRule.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test
    fun `a swipe past the threshold dismisses the snackbar`() {
        val hostState = SnackbarHostState()
        var dismissedByResultValue = false

        composeRule.setContent {
            val scope = rememberCoroutineScope()
            HushboxSnackbarHost(hostState)
            androidx.compose.material3.Button(onClick = {
                scope.launch {
                    dismissedByResultValue = hostState.showSnackbar(message = "Saved") ==
                        androidx.compose.material3.SnackbarResult.Dismissed
                }
            }) { androidx.compose.material3.Text("show") }
        }

        composeRule.onNodeWithText("show").performClick()
        composeRule.onNodeWithText("Saved").assertIsDisplayed()

        // Свайпаем сам Snackbar (SWIPE_DISMISS_SNACKBAR_TEST_TAG) — на его тексте draggable-модификатора
        // нет, а сам Snackbar шире порога, так что относительный swipe за пределы узла его не достигнет.
        composeRule.onNodeWithTag(SWIPE_DISMISS_SNACKBAR_TEST_TAG).performTouchInput {
            swipe(start = center, end = center.copy(x = center.x - 1_000f), durationMillis = 200)
        }

        composeRule.onNodeWithText("Saved").assertDoesNotExist()
        assertTrue(dismissedByResultValue)
    }

    @Test
    fun `a short swipe below the threshold keeps the snackbar visible`() {
        val hostState = SnackbarHostState()

        composeRule.setContent {
            val scope = rememberCoroutineScope()
            HushboxSnackbarHost(hostState)
            androidx.compose.material3.Button(onClick = {
                scope.launch { hostState.showSnackbar(message = "Saved") }
            }) { androidx.compose.material3.Text("show") }
        }

        composeRule.onNodeWithText("show").performClick()
        composeRule.onNodeWithText("Saved").assertIsDisplayed()

        // Свайп короче порога и без флика — на месте (см. SWIPE_DISMISS_THRESHOLD_DP в UndoSnackbar.kt).
        composeRule.onNodeWithTag(SWIPE_DISMISS_SNACKBAR_TEST_TAG).performTouchInput {
            swipe(start = center, end = center.copy(x = center.x - 10f), durationMillis = 500)
        }

        composeRule.onNodeWithText("Saved").assertIsDisplayed()
        assertFalse(hostState.currentSnackbarData == null)
    }
}
