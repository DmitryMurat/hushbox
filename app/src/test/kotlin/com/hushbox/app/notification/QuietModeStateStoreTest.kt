package com.hushbox.app.notification

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.quietModeStateStore
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QuietModeStateStoreTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        context.resetHushboxSettingsStorage()
    }

    @Test
    fun `manual toggle enables indefinitely and is active regardless of time`() {
        val store = context.quietModeStateStore()

        store.toggleManual()

        assertTrue(store.manualEnabled.value)
        assertTrue(store.isActiveNow(LocalDateTime.of(2026, 1, 1, 3, 0)))
    }

    @Test
    fun `manual toggle twice returns to disabled`() {
        val store = context.quietModeStateStore()

        store.toggleManual()
        store.toggleManual()

        assertFalse(store.manualEnabled.value)
    }

    @Test
    fun `manual enable with a future timer is active before expiry and clears itself after`() {
        val store = context.quietModeStateStore()
        val now = LocalDateTime.of(2026, 1, 1, 12, 0)
        val untilMillis = now.plusMinutes(30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        store.enableManual(untilMillis)

        assertTrue(store.isActiveNow(now.plusMinutes(10)))
        assertFalse(store.isActiveNow(now.plusMinutes(31)))
        // Истечение таймера должно снять флаг сразу же, а не просто перестать считаться активным.
        assertFalse(store.manualEnabled.value)
    }

    @Test
    fun `schedule within the same day is active only inside the window on enabled days`() {
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 18 * 60)
        store.setScheduleDaysMask(1 shl (DayOfWeek.MONDAY.value - 1))

        val monday = LocalDateTime.of(2026, 1, 5, 12, 0) // понедельник
        val tuesday = LocalDateTime.of(2026, 1, 6, 12, 0) // вторник, не в маске

        assertTrue(store.isActiveNow(monday))
        assertFalse(store.isActiveNow(monday.withHour(20)))
        assertFalse(store.isActiveNow(tuesday))
    }

    @Test
    fun `schedule crossing midnight is active on both sides of the boundary`() {
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 23 * 60, endMinute = 7 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)

        val lateEvening = LocalDateTime.of(2026, 1, 5, 23, 30)
        val earlyMorning = LocalDateTime.of(2026, 1, 6, 5, 0)
        val midday = LocalDateTime.of(2026, 1, 6, 12, 0)

        assertTrue(store.isActiveNow(lateEvening))
        assertTrue(store.isActiveNow(earlyMorning))
        assertFalse(store.isActiveNow(midday))
    }

    @Test
    fun `schedule crossing midnight with a single enabled day does not bleed into the following day`() {
        // Отдельно от предыдущего теста (который использует QUIET_MODE_ALL_DAYS_MASK и не может отличить
        // правильный расчёт "дня начала интервала" от полностью сломанного) — маска только на
        // пятницу должна распространяться на утро субботы, но не на утро воскресенья.
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 23 * 60, endMinute = 7 * 60)
        store.setScheduleDaysMask(1 shl (DayOfWeek.FRIDAY.value - 1))

        val fridayNight = LocalDateTime.of(2026, 1, 2, 23, 30) // пятница
        val saturdayMorning = LocalDateTime.of(2026, 1, 3, 5, 0) // хвост пятничного интервала
        val saturdayNight = LocalDateTime.of(2026, 1, 3, 23, 30) // суббота не в маске
        val sundayMorning = LocalDateTime.of(2026, 1, 4, 5, 0) // хвост субботы, тоже не в маске

        assertTrue(store.isActiveNow(fridayNight))
        assertTrue(store.isActiveNow(saturdayMorning))
        assertFalse(store.isActiveNow(saturdayNight))
        assertFalse(store.isActiveNow(sundayMorning))
    }

    @Test
    fun `schedule window end is exclusive, both within the same day and crossing midnight`() {
        val store = context.quietModeStateStore()
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)

        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 18 * 60)
        assertFalse(store.isActiveNow(LocalDateTime.of(2026, 1, 5, 18, 0)))

        store.setScheduleWindow(startMinute = 23 * 60, endMinute = 7 * 60)
        assertFalse(store.isActiveNow(LocalDateTime.of(2026, 1, 6, 7, 0)))
    }

    @Test
    fun `a zero-length schedule window never activates`() {
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 9 * 60)

        assertFalse(store.isActiveNow(LocalDateTime.of(2026, 1, 5, 9, 0)))
        assertFalse(store.isActiveNow(LocalDateTime.of(2026, 1, 5, 12, 0)))
    }

    @Test
    fun `schedule disabled by default and does not activate on its own`() {
        val store = context.quietModeStateStore()

        assertFalse(store.isActiveNow(LocalDateTime.of(2026, 1, 1, 0, 0)))
    }

    @Test
    fun `respectWhitelist defaults to true`() {
        val store = context.quietModeStateStore()

        assertEquals(true, store.respectWhitelist.value)
    }

    @Test
    fun `syncSystemDnd defaults to false`() {
        val store = context.quietModeStateStore()

        assertEquals(false, store.syncSystemDnd.value)
    }

    @Test
    fun `queueImportantEnabled defaults to false`() {
        val store = context.quietModeStateStore()

        assertEquals(false, store.queueImportantEnabled.value)
    }

    @Test
    fun `disableManual emits manualQuietModeEnded only when it was actually enabled`() {
        val store = context.quietModeStateStore()

        // Не был включён — выключение не должно эмитить событие.
        store.disableManual()
        assertNull(store.manualQuietModeEnded.replayCache.firstOrNull())

        store.toggleManual()
        store.toggleManual()
        assertEquals(1, store.manualQuietModeEnded.replayCache.size)
    }

    @Test
    fun `manual timer expiry emits manualQuietModeEnded`() {
        val store = context.quietModeStateStore()
        val now = LocalDateTime.of(2026, 1, 1, 12, 0)
        val untilMillis = now.plusMinutes(30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        store.enableManual(untilMillis)

        store.isActiveNow(now.plusMinutes(31))

        assertEquals(1, store.manualQuietModeEnded.replayCache.size)
    }

    @Test
    fun `syncManualWithScheduleIfActive does nothing when schedule is not active`() {
        val store = context.quietModeStateStore()

        store.syncManualWithScheduleIfActive(LocalDateTime.of(2026, 1, 5, 12, 0))

        assertFalse(store.manualEnabled.value)
    }

    @Test
    fun `syncManualWithScheduleIfActive does nothing when manual is already enabled`() {
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 18 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)
        store.toggleManual() // включён бессрочно (untilMillis = 0), до расписания это не должно затронуть

        store.syncManualWithScheduleIfActive(LocalDateTime.of(2026, 1, 5, 12, 0))

        // Не подменяем бессрочное включение таймером до конца окна расписания.
        assertTrue(store.isActiveNow(LocalDateTime.of(2027, 1, 1, 0, 0)))
    }

    @Test
    fun `syncManualWithScheduleIfActive enables manual with expiry at the end of a same-day window`() {
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 18 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)

        store.syncManualWithScheduleIfActive(LocalDateTime.of(2026, 1, 5, 12, 0))

        assertTrue(store.manualEnabled.value)
        assertTrue(store.isActiveNow(LocalDateTime.of(2026, 1, 5, 17, 59)))
        assertFalse(store.isActiveNow(LocalDateTime.of(2026, 1, 5, 18, 0)))
        // Автоистечение таймера должно снять ручной флаг, а не просто перестать считаться активным.
        assertFalse(store.manualEnabled.value)
    }

    @Test
    fun `syncManualWithScheduleIfActive during the evening half of a midnight-crossing window expires the next day`() {
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 23 * 60, endMinute = 7 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)

        store.syncManualWithScheduleIfActive(LocalDateTime.of(2026, 1, 5, 23, 30))

        assertTrue(store.manualEnabled.value)
        assertTrue(store.isActiveNow(LocalDateTime.of(2026, 1, 6, 6, 59)))
        assertFalse(store.isActiveNow(LocalDateTime.of(2026, 1, 6, 7, 0)))
    }

    @Test
    fun `syncManualWithScheduleIfActive during the morning tail of a midnight-crossing window expires the same day`() {
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 23 * 60, endMinute = 7 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)

        store.syncManualWithScheduleIfActive(LocalDateTime.of(2026, 1, 6, 5, 0))

        assertTrue(store.manualEnabled.value)
        assertTrue(store.isActiveNow(LocalDateTime.of(2026, 1, 6, 6, 59)))
        // Если бы конец ошибочно считался "завтра" (как для вечерней половины), эта проверка не поймала бы баг —
        // здесь важно именно 7:00 того же дня, а не 7:00 следующего.
        assertFalse(store.isActiveNow(LocalDateTime.of(2026, 1, 6, 7, 0)))
    }

    @Test
    fun `toggling manual off during an active schedule window suppresses the schedule until it ends`() {
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 18 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)
        val duringWindow = LocalDateTime.of(2026, 1, 5, 12, 0)
        // Как на старте приложения (см. AppEntryPoint.startBackgroundWork): расписание уже активно,
        // поэтому ручной флаг синхронизирован в true, чтобы кнопка в шторке показывала "выключить".
        store.syncManualWithScheduleIfActive(duringWindow)
        assertTrue(store.isActiveNow(duringWindow))

        // Пользователь жмёт кнопку "выключить тихий режим" в шторке.
        store.toggleManual(duringWindow)

        // Без подавления isActiveNow() остался бы true за счёт одного расписания — кнопка "выключить"
        // выглядела бы нерабочей.
        assertFalse(store.isActiveNow(duringWindow))
        assertFalse(store.manualEnabled.value)
    }

    @Test
    fun `schedule suppression does not bleed into the next schedule window`() {
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 18 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)
        val duringWindow = LocalDateTime.of(2026, 1, 5, 12, 0)
        store.syncManualWithScheduleIfActive(duringWindow)
        store.toggleManual(duringWindow)
        assertFalse(store.isActiveNow(duringWindow))

        // Тот же день, после конца окна — подавление не должно "просачиваться" за пределы своего окна.
        assertFalse(store.isActiveNow(LocalDateTime.of(2026, 1, 5, 18, 0)))
        // Следующий день, новое окно расписания — уже не подавлено.
        assertTrue(store.isActiveNow(LocalDateTime.of(2026, 1, 6, 12, 0)))
    }

    @Test
    fun `syncManualWithScheduleIfActive does not re-enable manual while schedule is suppressed`() {
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 18 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)
        val duringWindow = LocalDateTime.of(2026, 1, 5, 12, 0)
        store.syncManualWithScheduleIfActive(duringWindow)
        store.toggleManual(duringWindow)

        // Например, повторный холодный старт приложения в том же окне расписания — не должен
        // тут же снова включить ручной флаг поверх того, что пользователь только что явно выключил.
        store.syncManualWithScheduleIfActive(duringWindow)

        assertFalse(store.manualEnabled.value)
        assertFalse(store.isActiveNow(duringWindow))
    }

    @Test
    fun `toggling manual off when schedule is not active does not create a suppression`() {
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 18 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)
        val outsideWindow = LocalDateTime.of(2026, 1, 5, 20, 0)
        store.toggleManual(outsideWindow) // включает бессрочно вручную вне окна расписания
        store.toggleManual(outsideWindow) // выключает — расписание тут ни при чём

        // Более позднее наступление окна расписания должно сработать как обычно.
        assertTrue(store.isActiveNow(LocalDateTime.of(2026, 1, 6, 12, 0)))
    }

    @Test
    fun `setScheduleEnabledByUser turns on quiet mode immediately if now is already inside the window`() {
        val store = context.quietModeStateStore()
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 18 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)
        val duringWindow = LocalDateTime.of(2026, 1, 5, 12, 0)
        assertFalse(store.isActiveNow(duringWindow))

        store.setScheduleEnabledByUser(true, duringWindow)

        assertTrue(store.isActiveNow(duringWindow))
        assertTrue(store.manualEnabled.value)
    }

    @Test
    fun `setScheduleEnabledByUser turns off quiet mode immediately if it was active only via the schedule`() {
        val store = context.quietModeStateStore()
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 18 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)
        val duringWindow = LocalDateTime.of(2026, 1, 5, 12, 0)
        store.setScheduleEnabledByUser(true, duringWindow)
        assertTrue(store.isActiveNow(duringWindow))

        store.setScheduleEnabledByUser(false, duringWindow)

        assertFalse(store.isActiveNow(duringWindow))
        assertFalse(store.manualEnabled.value)
    }

    @Test
    fun `setScheduleEnabledByUser disabling schedule does not touch an explicit indefinite manual override`() {
        val store = context.quietModeStateStore()
        store.setScheduleEnabled(true)
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 18 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)
        val outsideWindow = LocalDateTime.of(2026, 1, 5, 20, 0)
        // Пользователь включил тихий режим вручную и бессрочно, независимо от расписания.
        store.toggleManual(outsideWindow)

        store.setScheduleEnabledByUser(false, outsideWindow)

        assertTrue(store.manualEnabled.value)
        assertTrue(store.isActiveNow(outsideWindow))
    }

    @Test
    fun `setScheduleEnabledByUser re-enabling clears a leftover suppression from a previous disable`() {
        val store = context.quietModeStateStore()
        store.setScheduleWindow(startMinute = 9 * 60, endMinute = 18 * 60)
        store.setScheduleDaysMask(QUIET_MODE_ALL_DAYS_MASK)
        val duringWindow = LocalDateTime.of(2026, 1, 5, 12, 0)
        store.setScheduleEnabledByUser(true, duringWindow)
        store.toggleManual(duringWindow) // кнопка в шторке: выключить, пока расписание активно — подавляет окно
        assertFalse(store.isActiveNow(duringWindow))

        store.setScheduleEnabledByUser(false, duringWindow)
        store.setScheduleEnabledByUser(true, duringWindow)

        // Повторное осознанное включение расписания должно сработать немедленно, а не оставаться
        // подавленным до конца уже неактуального окна.
        assertTrue(store.isActiveNow(duringWindow))
    }
}
