package com.hushbox.app.ui

import androidx.compose.material3.SnackbarHostState
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Регресс на баг: getRecommendedTimeoutMillis (API 29) вызывался без проверки SDK_INT при
 * minSdk=26 — на реальных устройствах c API 26-28 это падало с NewApi-крашем (см.
 * snackbarTimeoutMillis в UndoSnackbar.kt). Таймаут общий для showUndoSnackbar и showTimedSnackbar.
 */
@RunWith(RobolectricTestRunner::class)
class UndoSnackbarTest {

    @Config(sdk = [26])
    @Test
    fun `does not crash below API 29`() = runTest {
        var undoCalled = false
        runUndoSnackbar(
            snackbarHostState = SnackbarHostState(),
            context = ApplicationProvider.getApplicationContext(),
            message = "message",
            actionLabel = "Undo",
            undo = { undoCalled = true },
        )
        assertFalse(undoCalled)
    }

    @Config(sdk = [29])
    @Test
    fun `does not crash on API 29 and above`() = runTest {
        var undoCalled = false
        runUndoSnackbar(
            snackbarHostState = SnackbarHostState(),
            context = ApplicationProvider.getApplicationContext(),
            message = "message",
            actionLabel = "Undo",
            undo = { undoCalled = true },
        )
        assertFalse(undoCalled)
    }

    @Config(sdk = [29])
    @Test
    fun `runTimedSnackbar does not hang and does not crash on API 29 and above`() = runTest {
        runTimedSnackbar(
            snackbarHostState = SnackbarHostState(),
            context = ApplicationProvider.getApplicationContext(),
            message = "message",
        )
    }
}
