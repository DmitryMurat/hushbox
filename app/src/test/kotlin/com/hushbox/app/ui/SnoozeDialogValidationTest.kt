package com.hushbox.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/**
 * Юнит-тесты на реактивную валидацию даты/времени диалога отложенных уведомлений (см.
 * [snoozeTargetMillis]/[isSnoozeDateValid]/[isSnoozeTimeInFuture] в SnoozeDialog.kt). Логика
 * вынесена из composable в чистые функции специально ради этих тестов — сама [SnoozeDialog]
 * управляет DatePicker/TimePicker, которые в текущей раскладке (showModeToggle = false, без
 * TimePickerDialog) не дают детерминированно выставить конкретную дату/время через
 * Compose UI-тест.
 */
class SnoozeDialogValidationTest {

    private fun utcMidnight(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(year, month, day, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun localMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            set(year, month, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    // --- snoozeTargetMillis ---

    @Test
    fun `snoozeTargetMillis combines the UTC-midnight date with the local hour and minute`() {
        val selectedDateMillis = utcMidnight(2024, Calendar.MARCH, 10)

        val result = snoozeTargetMillis(selectedDateMillis, hour = 14, minute = 30)

        assertEquals(localMillis(2024, Calendar.MARCH, 10, 14, 30), result)
    }

    @Test
    fun `snoozeTargetMillis keeps the calendar day even when the local timezone is behind UTC`() {
        // Выбранный день распаковывается из UTC-представления независимо от текущего часового
        // пояса устройства — день не должен "съезжать" на соседний из-за смещения TZ.
        val selectedDateMillis = utcMidnight(2024, Calendar.DECEMBER, 31)

        val result = snoozeTargetMillis(selectedDateMillis, hour = 0, minute = 0)

        assertEquals(localMillis(2024, Calendar.DECEMBER, 31, 0, 0), result)
    }

    // --- isSnoozeDateValid ---

    @Test
    fun `isSnoozeDateValid treats a null selection as valid`() {
        assertTrue(isSnoozeDateValid(null, now = localMillis(2024, Calendar.JUNE, 15, 10, 0)))
    }

    @Test
    fun `isSnoozeDateValid allows the current day`() {
        val now = localMillis(2024, Calendar.JUNE, 15, 10, 0)
        val today = utcMidnight(2024, Calendar.JUNE, 15)

        assertTrue(isSnoozeDateValid(today, now))
    }

    @Test
    fun `isSnoozeDateValid allows a future day`() {
        val now = localMillis(2024, Calendar.JUNE, 15, 10, 0)
        val future = utcMidnight(2024, Calendar.JUNE, 16)

        assertTrue(isSnoozeDateValid(future, now))
    }

    @Test
    fun `isSnoozeDateValid rejects a past day`() {
        val now = localMillis(2024, Calendar.JUNE, 15, 10, 0)
        val yesterday = utcMidnight(2024, Calendar.JUNE, 14)

        assertFalse(isSnoozeDateValid(yesterday, now))
    }

    @Test
    fun `isSnoozeDateValid allows the next year on a year boundary`() {
        val now = localMillis(2024, Calendar.DECEMBER, 31, 23, 0)
        val nextYear = utcMidnight(2025, Calendar.JANUARY, 1)

        assertTrue(isSnoozeDateValid(nextYear, now))
    }

    @Test
    fun `isSnoozeDateValid rejects the previous year on a year boundary`() {
        val now = localMillis(2025, Calendar.JANUARY, 1, 0, 30)
        val previousYear = utcMidnight(2024, Calendar.DECEMBER, 31)

        assertFalse(isSnoozeDateValid(previousYear, now))
    }

    // --- isSnoozeTimeInFuture ---

    @Test
    fun `isSnoozeTimeInFuture is true when the target is after now`() {
        val now = localMillis(2024, Calendar.JUNE, 15, 10, 0)

        assertTrue(isSnoozeTimeInFuture(now + 1, now))
    }

    @Test
    fun `isSnoozeTimeInFuture is false when the target equals now`() {
        val now = localMillis(2024, Calendar.JUNE, 15, 10, 0)

        assertFalse(isSnoozeTimeInFuture(now, now))
    }

    @Test
    fun `isSnoozeTimeInFuture is false when the target is before now`() {
        val now = localMillis(2024, Calendar.JUNE, 15, 10, 0)

        assertFalse(isSnoozeTimeInFuture(now - 1, now))
    }
}
