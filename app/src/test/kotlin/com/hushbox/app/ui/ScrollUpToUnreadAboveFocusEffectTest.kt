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

    // Регрессия: MainScreen обнуляет launchTarget сразу после навигации. Эффект должен
    // запомнить токен и проскроллить даже когда к следующему кадру revisitTrigger уже null.
    @Test
    fun `scrolls up when a one-frame revisit trigger is cleared after being captured`() {
        setContent()
        isCurrentPage.value = true
        fakeItems.value = List(50) { FakeItem(it, unread = it == 0) }
        scrollTo(10)

        revisitTrigger.value = 7
        composeRule.waitForIdle()
        revisitTrigger.value = null
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }

    // Регрессия: LazyColumn с key сохраняет вьюпорт на старом элементе, когда сверху
    // вставляются новые непрочитанные (приложение было на «Скрытых», пришли новые, тап по шторке).
    @Test
    fun `scrolls up after new unread items are inserted above a key-preserved viewport`() {
        setContent()
        isCurrentPage.value = true
        fakeItems.value = List(50) { FakeItem(id = it + 10, unread = false) }
        scrollTo(10)
        assertEquals(10, listState.firstVisibleItemIndex)

        fakeItems.value = List(10) { FakeItem(id = it, unread = true) } +
            List(50) { FakeItem(id = it + 10, unread = false) }
        composeRule.waitForIdle()
        assertEquals(20, listState.firstVisibleItemIndex)

        revisitTrigger.value = "open-from-shade"
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun `a consumed shade token does not scroll later but a new token after the list is ready does`() {
        fakeItems.value = emptyList()
        setContent()
        isCurrentPage.value = true
        composeRule.waitForIdle()

        revisitTrigger.value = 3
        composeRule.waitForIdle()
        revisitTrigger.value = null
        composeRule.waitForIdle()

        fakeItems.value = List(50) { FakeItem(it, unread = it == 0) }
        composeRule.waitForIdle()
        scrollTo(10)

        // Токен уже сгорел, а список появился позже — без повторного тапа скролла нет.
        // Повторный тап (новый токен) после загрузки должен сработать.
        revisitTrigger.value = 4
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }
}
