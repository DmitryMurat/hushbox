package com.hushbox.app.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Проверяет [rememberFilterScrollReset] — общую логику сброса скролла на дебаг- и
 * history-экранах, вынесенную туда после бага, когда LazyColumn с key-based items откатывал
 * позицию обратно к элементу, найденному фильтром, если скроллить раньше, чем данные готовы.
 */
@RunWith(RobolectricTestRunner::class)
class FilterScrollResetTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val query = mutableStateOf("")
    private val selectedPackage = mutableStateOf<String?>(null)
    private val itemCount = mutableStateOf(50)
    private lateinit var listState: LazyListState

    private fun setContent(awaitData: suspend () -> Unit = {}) {
        composeRule.setContent {
            listState = rememberLazyListState()
            rememberFilterScrollReset(
                listState = listState,
                query = query.value,
                selectedPackage = selectedPackage.value,
                itemCount = { itemCount.value },
                awaitData = awaitData,
            )
            LazyColumn(state = listState, modifier = Modifier.height(200.dp)) {
                items(itemCount.value) { index -> Text("item $index", modifier = Modifier.height(50.dp)) }
            }
        }
    }

    private fun scrollDown() {
        composeRule.runOnIdle { runBlocking { listState.scrollToItem(10) } }
        composeRule.waitForIdle()
        assertEquals(10, listState.firstVisibleItemIndex)
    }

    @Test
    fun `scrolls to top after query changes`() {
        setContent()
        scrollDown()

        query.value = "x"
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun `scrolls to top after selectedPackage changes`() {
        setContent()
        scrollDown()

        selectedPackage.value = "com.example.app"
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun `does not scroll and does not crash when the list is empty`() {
        itemCount.value = 0
        setContent()
        composeRule.waitForIdle()

        query.value = "x"
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun `waits for awaitData before scrolling`() {
        val gate = CompletableDeferred<Unit>()
        setContent(awaitData = { gate.await() })
        scrollDown()

        query.value = "x"
        composeRule.waitForIdle()
        assertEquals(10, listState.firstVisibleItemIndex)

        gate.complete(Unit)
        composeRule.waitForIdle()
        assertEquals(0, listState.firstVisibleItemIndex)
    }
}
