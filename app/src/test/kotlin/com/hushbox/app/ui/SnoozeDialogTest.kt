package com.hushbox.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.DateFormat
import java.util.Date

// Robolectric-дефолт экрана (320x470dp) — размер условного древнего устройства, у любого реального
// телефона экран заметно выше. Диалог шага времени (TimePicker в натуральную величину, без сжатия,
// в отличие от DatePicker) на этом крошечном дефолте не помещается по высоте и обрезается по границе
// Surface — реалистичный размер экрана нужен, чтобы тест проверял то же, что увидит пользователь.
@Config(qualifiers = "w360dp-h800dp")
@RunWith(RobolectricTestRunner::class)
class SnoozeDialogTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `already snoozed notification shows only date-time and a cancel-snooze action`() {
        var cancelled = false
        var confirmedUntil: Long? = null

        composeRule.setContent {
            SnoozeDialog(
                existingSnoozedUntil = 4_102_444_800_000L, // 2100-01-01, произвольная будущая дата
                onDismiss = {},
                onConfirm = { confirmedUntil = it },
                onCancelSnooze = { cancelled = true },
            )
        }

        composeRule.onNodeWithText("Reminder").assertIsDisplayed()
        // Пикер даты/времени не показывается — повторно менять уже выбранное время нельзя.
        composeRule.onNodeWithText("Next").assertDoesNotExist()

        // Время и дата — раздельными короткими форматами локали (см. SnoozeDialog.kt), а не
        // единым DateFormat.getDateTimeInstance.
        val instant = Date(4_102_444_800_000L)
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(instant)
        val date = DateFormat.getDateInstance(DateFormat.SHORT).format(instant)
        composeRule.onNodeWithText("The reminder is already set.\nSelected time: $time $date").assertIsDisplayed()

        composeRule.onNodeWithText("Delete").performClick()

        assertTrue(cancelled)
        assertFalse("onConfirm must not be called from the already-snoozed branch", confirmedUntil != null)
    }

    @Test
    fun `dismiss button on the already snoozed dialog calls onDismiss without cancelling`() {
        var dismissed = false
        var cancelled = false

        composeRule.setContent {
            SnoozeDialog(
                existingSnoozedUntil = 4_102_444_800_000L,
                onDismiss = { dismissed = true },
                onConfirm = {},
                onCancelSnooze = { cancelled = true },
            )
        }

        composeRule.onNodeWithText("Cancel").performClick()

        assertTrue(dismissed)
        assertFalse(cancelled)
    }

    @Test
    fun `already snoozed dialog shows Cancel before the cancel-snooze action, matching the app dialog convention`() {
        // AppDialog располагает кнопки слева направо в порядке передачи (см. AppDialog.kt) —
        // конвенция других диалогов приложения: "отмена" слева, действие справа. Явная проверка
        // порядка в дереве семантики защищает эту конвенцию при будущих правках.
        composeRule.setContent {
            SnoozeDialog(
                existingSnoozedUntil = 4_102_444_800_000L,
                onDismiss = {},
                onConfirm = {},
                onCancelSnooze = {},
            )
        }

        val cancelX = composeRule.onNodeWithText("Cancel").fetchSemanticsNode().positionInRoot.x
        val deleteX = composeRule.onNodeWithText("Delete").fetchSemanticsNode().positionInRoot.x
        assertTrue("Cancel must be laid out to the left of Delete", cancelX < deleteX)
    }

    @Test
    fun `a new snooze starts on the date picker`() {
        composeRule.setContent {
            SnoozeDialog(existingSnoozedUntil = null, onDismiss = {}, onConfirm = {}, onCancelSnooze = {})
        }

        composeRule.onNodeWithText("Reminder date").assertIsDisplayed()
        composeRule.onNodeWithText("Next").assertIsDisplayed()
    }

    @Test
    fun `advancing past the date picker shows the time picker step`() {
        composeRule.setContent {
            SnoozeDialog(existingSnoozedUntil = null, onDismiss = {}, onConfirm = {}, onCancelSnooze = {})
        }

        // По умолчанию выбран сегодняшний день (см. utcMidnightOfLocalDay в SnoozeDialog.kt) —
        // "Next" должна быть активна независимо от текущего времени суток и часового пояса
        // устройства. Явная проверка enabled даёт понятную ошибку, если этот инвариант снова
        // сломается, вместо непрямого падения на отсутствии экрана времени ниже.
        composeRule.onNodeWithText("Next").assertIsEnabled().performClick()

        composeRule.onNodeWithText("Reminder time").assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertIsDisplayed()
    }

    @Test
    fun `date and time steps produce a dialog of the same height`() {
        // Заголовок и ряд кнопок используют один и тот же отступ на обоих шагах (см. AppDialog) —
        // расстояние "верх заголовка -> низ ряда кнопок" отличается только высотой самого picker'а
        // между шагами, поэтому равенство этого расстояния означает равенство итоговой высоты
        // диалога целиком (см. SNOOZE_DIALOG_CONTENT_MIN_HEIGHT в SnoozeDialog.kt).
        composeRule.setContent {
            SnoozeDialog(existingSnoozedUntil = null, onDismiss = {}, onConfirm = {}, onCancelSnooze = {})
        }

        val dateTitleTop = composeRule.onNodeWithText("Reminder date").fetchSemanticsNode().positionInRoot.y
        val dateNode = composeRule.onNodeWithText("Next").fetchSemanticsNode()
        val dateButtonBottom = dateNode.positionInRoot.y + dateNode.size.height

        composeRule.onNodeWithText("Next").performClick()

        val timeTitleTop = composeRule.onNodeWithText("Reminder time").fetchSemanticsNode().positionInRoot.y
        val timeNode = composeRule.onNodeWithText("Back").fetchSemanticsNode()
        val timeButtonBottom = timeNode.positionInRoot.y + timeNode.size.height

        val dateSpan = dateButtonBottom - dateTitleTop
        val timeSpan = timeButtonBottom - timeTitleTop
        assertEquals("date and time steps must render the same overall dialog height", dateSpan, timeSpan, 2f)
    }
}
