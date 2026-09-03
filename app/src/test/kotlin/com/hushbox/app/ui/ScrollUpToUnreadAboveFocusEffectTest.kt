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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private data class FakeItem(val id: Int, val unread: Boolean)

/**
 * Проверяет [ScrollUpToUnreadAboveFocusEffect] — при появлении вкладки в поле зрения список
 * подскролливается наверх только если среди элементов выше текущего фокуса есть непрочитанные,
 * и никогда не скроллится вниз.
 */
@RunWith(RobolectricTestRunner::class)
class ScrollUpToUnreadAboveFocusEffectTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val isCurrentPage = mutableStateOf(false)
    private val fakeItems = mutableStateOf(List(50) { FakeItem(it, unread = false) })
    private val revisitTrigger = mutableStateOf<Any?>(null)
    private lateinit var listState: LazyListState

    private fun setContent() {
        composeRule.setContent {
            listState = rememberLazyListState()
            ScrollUpToUnreadAboveFocusEffect(
                listState = listState,
                isCurrentPage = isCurrentPage.value,
                items = { fakeItems.value },
                isUnread = { it.unread },
                revisitTrigger = revisitTrigger.value,
            )
            LazyColumn(state = listState, modifier = Modifier.height(200.dp)) {
                items(fakeItems.value, key = { it.id }) { item -> Text("item ${item.id}", modifier = Modifier.height(50.dp)) }
            }
        }
    }

    private fun scrollTo(index: Int) {
        composeRule.runOnIdle { runBlocking { listState.scrollToItem(index) } }
        composeRule.waitForIdle()
        assertEquals(index, listState.firstVisibleItemIndex)
    }

    @Test
    fun `scrolls up when an unread item is above the current focus`() {
        setContent()
        fakeItems.value = List(50) { FakeItem(it, unread = it == 3) }
        scrollTo(10)

        isCurrentPage.value = true
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun `does not scroll when no unread item is above the current focus`() {
        setContent()
        fakeItems.value = List(50) { FakeItem(it, unread = it == 20) }
        scrollTo(10)

        isCurrentPage.value = true
        composeRule.waitForIdle()

        assertEquals(10, listState.firstVisibleItemIndex)
    }

    @Test
    fun `does not scroll when the tab is not current`() {
        setContent()
        fakeItems.value = List(50) { FakeItem(it, unread = it == 3) }
        scrollTo(10)

        isCurrentPage.value = false
        composeRule.waitForIdle()

        assertEquals(10, listState.firstVisibleItemIndex)
    }

    @Test
    fun `scrolls up again on a later revisit of the tab`() {
        setContent()
        fakeItems.value = List(50) { FakeItem(it, unread = it == 3) }

        isCurrentPage.value = true
        composeRule.waitForIdle()
        assertEquals(0, listState.firstVisibleItemIndex)

        isCurrentPage.value = false
        scrollTo(10)

        // Пока пользователь был на другой вкладке, появилось новое непрочитанное выше прежнего фокуса.
        fakeItems.value = List(50) { FakeItem(it, unread = it == 3 || it == 1) }
        isCurrentPage.value = true
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun `waits for data to load before evaluating, without crashing on an empty list`() {
        fakeItems.value = emptyList()
        setContent()
        composeRule.waitForIdle()

        isCurrentPage.value = true
        composeRule.waitForIdle()

        fakeItems.value = List(50) { FakeItem(it, unread = it == 3) }
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun `scrolls up on revisit trigger while tab is already current`() {
        setContent()
        isCurrentPage.value = true
        fakeItems.value = List(50) { FakeItem(it, unread = it == 3) }
        scrollTo(10)

        revisitTrigger.value = "open-from-shade"
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun `does not scroll on revisit trigger when no unread is above focus`() {
        setContent()
        isCurrentPage.value = true
        fakeItems.value = List(50) { FakeItem(it, unread = it == 20) }
        scrollTo(10)

        revisitTrigger.value = "open-from-shade"
        composeRule.waitForIdle()

        assertEquals(10, listState.firstVisibleItemIndex)
    }

    @Test
    fun `scrolls up again on a later revisit trigger`() {
        setContent()
        isCurrentPage.value = true
        fakeItems.value = List(50) { FakeItem(it, unread = it == 3) }
        scrollTo(10)

        revisitTrigger.value = 1
        composeRule.waitForIdle()
        assertEquals(0, listState.firstVisibleItemIndex)

        scrollTo(10)
        fakeItems.value = List(50) { FakeItem(it, unread = it == 3 || it == 1) }

        revisitTrigger.value = 2
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }
}
