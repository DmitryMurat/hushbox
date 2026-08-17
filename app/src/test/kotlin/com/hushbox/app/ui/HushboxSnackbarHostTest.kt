package com.hushbox.app.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.launch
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
}
