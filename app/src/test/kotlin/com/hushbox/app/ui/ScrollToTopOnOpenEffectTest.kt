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
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Проверяет [ScrollToTopOnOpenEffect] — логику сброса скролла вкладки «Скрытые» при открытии
 * приложения на неё (см. NotificationsScreen: MainActivity.hasUnreadHidden), выделенную в
 * отдельный эффект по образцу [FilterScrollResetEffect]/[FilterScrollResetTest].
 */
@RunWith(RobolectricTestRunner::class)
class ScrollToTopOnOpenEffectTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val openedPriority = mutableStateOf<Priority?>(null)
    private val openToken = mutableStateOf<Any?>(null)
    private val itemCount = mutableStateOf(50)
    private lateinit var listState: LazyListState

    private fun setContent() {
        composeRule.setContent {
            listState = rememberLazyListState()
            ScrollToTopOnOpenEffect(
                listState = listState,
                openedPriority = openedPriority.value,
                openToken = openToken.value,
                targetPriority = Priority.LOW,
                items = { List(itemCount.value) { it } },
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
    fun `scrolls to top when the screen opens on the target tab`() {
        setContent()
        scrollDown()

        // Повторный тап по статус-уведомлению (onNewIntent) сначала обнуляет launchTarget, потом
        // резолвит его заново — см. MainActivity.resolveLaunchTarget — поэтому здесь тоже сперва
        // сбрасываем в null, иначе LaunchedEffect(openedPriority) не увидит смены ключа.
        openedPriority.value = null
        composeRule.waitForIdle()
        openedPriority.value = Priority.LOW
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun `scrolls to top again when reopened on the same tab via a new openToken`() {
        setContent()
        openedPriority.value = Priority.LOW
        openToken.value = 1
        composeRule.waitForIdle()
        assertEquals(0, listState.firstVisibleItemIndex)

        scrollDown()

        // Приложение свернули (не закрыли), пришло новое уведомление, снова открыли из шторки на ту
        // же вкладку «Скрытые» — openedPriority не меняется (LOW уже было и остаётся LOW), но
        // MainActivity строит новый LaunchTarget с уникальным id (см. MainActivity.LaunchTarget) —
        // именно на нём эффект обязан перезапуститься.
        openToken.value = 2
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }

    @Test
    fun `does not scroll when the screen opens on a different tab`() {
        setContent()
        scrollDown()

        openedPriority.value = Priority.IMPORTANT
        composeRule.waitForIdle()

        assertEquals(10, listState.firstVisibleItemIndex)
    }

    @Test
    fun `waits for data to load before scrolling, without crashing on an empty list`() {
        itemCount.value = 0
        setContent()
        composeRule.waitForIdle()

        // Открытие на вкладке «Скрытые» происходит, пока список ещё Loading/пуст (как на
        // холодном старте) — эффект не должен упасть на пустом списке и должен дождаться данных.
        openedPriority.value = Priority.LOW
        composeRule.waitForIdle()
        assertEquals(0, listState.firstVisibleItemIndex)

        itemCount.value = 50
        composeRule.waitForIdle()

        assertEquals(0, listState.firstVisibleItemIndex)
    }
}
