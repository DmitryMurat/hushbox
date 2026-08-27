package com.hushbox.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.hushbox.app.R
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

private enum class SnoozeDialogStep { DATE, TIME }

/** Собирает итоговое время отложенного уведомления: дата берётся из [selectedDateMillis]
 *  (DatePicker хранит выбор как полночь UTC — распаковываются только год/месяц/день), время
 *  суток — из [hour]/[minute] в текущем часовом поясе устройства. Вынесено из [SnoozeDialog] в
 *  чистую функцию ради юнит-тестируемости без Compose. */
internal fun snoozeTargetMillis(selectedDateMillis: Long, hour: Int, minute: Int): Long {
    val utcDate = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = selectedDateMillis }
    return Calendar.getInstance().apply {
        set(Calendar.YEAR, utcDate.get(Calendar.YEAR))
        set(Calendar.MONTH, utcDate.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, utcDate.get(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

/** true, если [selectedDateMillis] (полночь UTC выбранного дня, либо null — дата ещё не менялась)
 *  не раньше сегодняшнего дня относительно [now]. Сегодня разрешён — время суток проверяется
 *  отдельно в [isSnoozeTimeInFuture], запрещены только прошедшие дни. */
internal fun isSnoozeDateValid(selectedDateMillis: Long?, now: Long = System.currentTimeMillis()): Boolean {
    if (selectedDateMillis == null) return true
    val selected = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = selectedDateMillis }
    val today = Calendar.getInstance().apply { timeInMillis = now }
    return selected.get(Calendar.YEAR) > today.get(Calendar.YEAR) ||
        (
            selected.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
                selected.get(Calendar.DAY_OF_YEAR) >= today.get(Calendar.DAY_OF_YEAR)
            )
}

/** true, если итоговое время снуза [targetMillis] всё ещё в будущем относительно [now]. */
internal fun isSnoozeTimeInFuture(targetMillis: Long, now: Long = System.currentTimeMillis()): Boolean =
    targetMillis > now

/** UTC-полночь календарного дня, который [calendar] показывает в СВОЕЙ (обычно локальной) зоне.
 *  Единственный формат, который переживает round-trip через [isSnoozeDateValid]/[snoozeTargetMillis]
 *  (те читают год/месяц/день выбранной даты через UTC-зону, как и хранит её сам DatePicker) — если
 *  вместо этого отдать DatePicker сырые локальные миллисекунды с ненулевым временем суток, для
 *  часовых поясов восточнее UTC (например, MSK) в окне "по местному уже другой день, а по UTC ещё
 *  нет" день "съезжает" на вчера и isSnoozeDateValid ошибочно считает сегодняшнюю дату прошедшей. */
internal fun utcMidnightOfLocalDay(calendar: Calendar): Long =
    Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis

// DatePicker не подстраивает под доступную ширину размер самих ячеек с числами (они фиксированного
// размера по спецификации) — простое сужение контейнера не сжимает колонки, а просто обрезает
// правые из них. Естественная ширина DatePicker всегда одна и та же (DatePickerModalTokens.
// ContainerWidth) и не меняется независимо от того, сколько места ему выделить — поэтому масштаб
// известен заранее, без измерения (см. ShrinkDatePickerLayout).
private val DATE_PICKER_NATURAL_WIDTH = 360.dp
private val DATE_PICKER_WIDTH = 288.dp

// Полная ширина диалога обоих шагов (даты и времени) — одна и та же для обоих, чтобы окно не
// "прыгало" в размере при переходе между шагами. Ширина отмасштабированного DatePicker плюс
// горизонтальный паддинг AppDialog с обеих сторон: при такой ширине Surface контенту (DatePicker)
// в content-слоте AppDialog достаётся ровно DATE_PICKER_WIDTH, без дополнительного сжатия или
// лишнего места. TimePicker уже помещается в эту же ширину без сжатия (натуральная ширина 256dp
// в 24-часовом формате и 280dp в 12-часовом — измерено эмпирически, оба варианта меньше
// DATE_PICKER_WIDTH), поэтому отдельного трюка со сжатием для него не требуется.
private val SNOOZE_DIALOG_WIDTH = DATE_PICKER_WIDTH + DIALOG_HORIZONTAL_PADDING * 2

// Минимальная высота содержимого (picker + опциональный текст ошибки) на обоих шагах — чтобы окно
// не менялось по высоте при переходе между шагами. Измерено эмпирически: отмасштабированный
// DatePicker для типичного месяца (5 недель в сетке) — около 356dp, обрезанный TrimBottom
// TimePicker — константные ~372dp (не зависит от месяца/данных). TimePicker уже задаёт нужный
// минимум сам по себе; DatePicker дотягивается до него через heightIn(min = ...) ниже. Для месяцев
// с 6 неделями в сетке (сетка на ~1 ряд выше) DatePicker всё равно может встать выше этого
// минимума — это не баг, а неизбежное свойство календаря с переменным числом строк, тот же эффект
// уже есть при обычной прокрутке между месяцами внутри самого шага даты.
private val SNOOZE_DIALOG_CONTENT_MIN_HEIGHT = 372.dp

/**
 * Диалог "Отложить уведомление" — вызывается из пункта меню карточки (см.
 * [NotificationCard]/[com.hushbox.app.notification.SnoozeAlarmReceiver]). Если уведомление уже
 * отложено ([existingSnoozedUntil] != null), показывает только уже выбранные дату/время и кнопку
 * отмены — повторно менять время нельзя, нужно сначала снять текущую отложенность.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnoozeDialog(
    existingSnoozedUntil: Long?,
    onDismiss: () -> Unit,
    onConfirm: (until: Long) -> Unit,
    onCancelSnooze: () -> Unit,
) {
    if (existingSnoozedUntil != null) {
        AppDialog(
            onDismissRequest = onDismiss,
            title = {
                Text(
                    stringResource(R.string.snooze_dialog_already_snoozed_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            buttons = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
                TextButton(onClick = onCancelSnooze) {
                    Text(stringResource(R.string.snooze_dialog_cancel_snooze))
                }
            },
        ) {
            // Короткие время/дата в формате текущей локали (например, dd.MM.yyyy для ru,
            // M/d/yyyy для en-US) — а не единый DateFormat.getDateTimeInstance, чтобы текст
            // читался как "появится в <время> <дата>", а не единой строкой с датой первой.
            val (time, date) = remember(existingSnoozedUntil) {
                val instant = Date(existingSnoozedUntil)
                DateFormat.getTimeInstance(DateFormat.SHORT).format(instant) to
                    DateFormat.getDateInstance(DateFormat.SHORT).format(instant)
            }
            Text(stringResource(R.string.snooze_dialog_already_snoozed_message, time, date))
        }
        return
    }

    val context = LocalContext.current
    var step by remember { mutableStateOf(SnoozeDialogStep.DATE) }
    // По умолчанию — не "сейчас", а "сейчас + 30 минут", округлённые до ближайших 5 минут (например,
    // 12:44 -> 13:15, 13:32 -> 14:00): это и есть самое частое намерение пользователя при снузе,
    // не нужно крутить пикеры от текущей минуты каждый раз вручную. Дата тоже считается от этого
    // же скорректированного времени — если округление уводит за полночь, по умолчанию откроется
    // уже завтрашняя дата, что и требуется.
    val nowCalendar = remember {
        Calendar.getInstance().apply {
            add(Calendar.MINUTE, 30)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            val minute = get(Calendar.MINUTE)
            val roundedMinute = ((minute + 2) / 5) * 5
            add(Calendar.MINUTE, roundedMinute - minute)
        }
    }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = utcMidnightOfLocalDay(nowCalendar))
    val timePickerState = rememberTimePickerState(
        initialHour = nowCalendar.get(Calendar.HOUR_OF_DAY),
        initialMinute = nowCalendar.get(Calendar.MINUTE),
        is24Hour = android.text.format.DateFormat.is24HourFormat(context),
    )

    // DatePicker хранит выбранную дату как полночь UTC — берём из неё только год/месяц/день,
    // а время суток — из TimePicker в текущем часовом поясе.
    fun targetMillis(): Long =
        snoozeTargetMillis(
            selectedDateMillis = datePickerState.selectedDateMillis ?: nowCalendar.timeInMillis,
            hour = timePickerState.hour,
            minute = timePickerState.minute,
        )

    // Пересчитывается при любом изменении выбранных даты/часа/минуты (все три — Compose State) —
    // ошибка и блокировка кнопки "Поставить" реагируют сразу, не только по нажатию.
    val isTimeInFuture by remember { derivedStateOf { isSnoozeTimeInFuture(targetMillis()) } }

    // Отдельная (более мягкая, чем isTimeInFuture) проверка для шага даты — сегодняшний день
    // разрешён (время суток проверяется на следующем шаге), запрещены только прошедшие дни.
    val isDateValid by remember { derivedStateOf { isSnoozeDateValid(datePickerState.selectedDateMillis) } }

    // usePlatformDefaultWidth = false — платформенная тема навязывает минимальную ширину окна
    // диалога, которая шире SNOOZE_DIALOG_WIDTH; без этого флага AppDialog не смог бы стать уже
    // неё. Общий для обоих шагов набор properties/modifier — гарантирует одинаковый размер окна
    // при переходе между шагами (см. SNOOZE_DIALOG_WIDTH).
    val dialogProperties = remember { DialogProperties(usePlatformDefaultWidth = false) }
    val dialogWidthModifier = Modifier.width(SNOOZE_DIALOG_WIDTH)

    // Собственный (немодифицированный) набор цветов DatePicker — его containerColor передаётся
    // ниже в AppDialog как color, чтобы фон Surface совпадал с фоном DatePicker пиксель-в-пиксель
    // (а не наоборот: если бы вместо этого подменять цвет самого DatePicker, под подмену попал бы
    // и фон внутреннего выбора года — тот должен визуально отличаться от основного фона пикера).
    val datePickerColors = DatePickerDefaults.colors()

    when (step) {
        SnoozeDialogStep.DATE -> AppDialog(
            onDismissRequest = onDismiss,
            properties = dialogProperties,
            modifier = dialogWidthModifier,
            // color = containerColor самого DatePicker, tonalElevation = 0.dp — Surface из
            // AppDialog по умолчанию тонально приподнят на 6dp, что даёт другой оттенок фона, чем
            // непрозрачный containerColor DatePicker (виден шов на границе пикера); ноль убирает
            // эту тональную добавку, оставляя чистый containerColor без изменений.
            color = datePickerColors.containerColor,
            tonalElevation = 0.dp,
            title = {
                Text(
                    text = stringResource(R.string.snooze_dialog_pick_date_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            buttons = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
                TextButton(onClick = { step = SnoozeDialogStep.TIME }, enabled = isDateValid) {
                    Text(stringResource(R.string.action_next))
                }
            },
        ) {
            Column(modifier = Modifier.heightIn(min = SNOOZE_DIALOG_CONTENT_MIN_HEIGHT)) {
                ShrinkDatePickerLayout {
                    // showModeToggle = false — сетку/ввод больше не нужно переключать (сетка
                    // всегда доступна), убирает лишнюю кнопку-переключатель. title = null —
                    // заголовок теперь в title-слоте AppDialog выше.
                    DatePicker(
                        state = datePickerState,
                        showModeToggle = false,
                        title = null,
                        colors = datePickerColors,
                    )
                }
                if (!isDateValid) {
                    Text(
                        text = stringResource(R.string.snooze_dialog_date_in_past),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }
        }

        SnoozeDialogStep.TIME -> AppDialog(
            onDismissRequest = onDismiss,
            properties = dialogProperties,
            modifier = dialogWidthModifier,
            title = {
                Text(
                    text = stringResource(R.string.snooze_dialog_pick_time_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            buttons = {
                TextButton(onClick = { step = SnoozeDialogStep.DATE }) {
                    Text(stringResource(R.string.action_back))
                }
                TextButton(onClick = { onConfirm(targetMillis()) }, enabled = isTimeInFuture) {
                    Text(stringResource(R.string.snooze_dialog_confirm))
                }
            },
        ) {
            // fillMaxWidth() — без него Column сжимается до натуральной ширины TimePicker (256dp
            // в 24-часовом формате, 280dp в 12-часовом — измерено эмпирически), которая меньше
            // ширины, выделенной content-слоту AppDialog (см. SNOOZE_DIALOG_WIDTH); тогда более
            // узкая Column прижимается к левому краю (Box контента в AppDialog не центрирует
            // содержимое сам). fillMaxWidth() растягивает Column на всю доступную ширину, и уже
            // внутри неё horizontalAlignment = CenterHorizontally центрирует сам (более узкий)
            // TimePicker.
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = SNOOZE_DIALOG_CONTENT_MIN_HEIGHT),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // TimePicker несёт собственный запас пустого места снизу (часть его layout,
                // недоступна для настройки через публичный API) — TrimBottom обрезает этот хвост
                // пустоты почти целиком, не затрагивая сам циферблат.
                TrimBottom(trim = 24.dp) {
                    TimePicker(state = timePickerState)
                }
                if (!isTimeInFuture) {
                    Text(
                        text = stringResource(R.string.snooze_dialog_time_in_past),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

/** Уменьшает [content] (DatePicker) до [DATE_PICKER_WIDTH], не трогая видимый размер текста.
 *
 *  Первая попытка — подменить [LocalDensity.density] — не сработала: в Compose sp тоже считается
 *  через `density.density` (не только через fontScale), так что вместе с ячейками ужимался и текст.
 *  Вторая попытка — просто визуальное масштабирование всего рендера через graphicsLayer — сжимало
 *  всё сразу и корректно по размеру/позиции, но так же тянуло вниз и текст.
 *
 *  Комбинация обоих приёмов: сперва через fontScale заранее УВЕЛИЧИВАЕМ текст в 1/scale раз (dp
 *  оставляем как есть — не зависят от fontScale), затем визуально сжимаем весь результат через
 *  graphicsLayer в scale раз. Текст после этого сжатия возвращается к исходному видимому размеру, а
 *  dp-размеры (ячейки, отступы), не тронутые заранее, уменьшаются вместе со всем остальным. */
@Composable
private fun ShrinkDatePickerLayout(content: @Composable () -> Unit) {
    val scale = DATE_PICKER_WIDTH / DATE_PICKER_NATURAL_WIDTH
    val base = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density = base.density, fontScale = base.fontScale / scale)) {
        Layout(content = content) { measurables, _ ->
            // Разумные фиксированные потолки, не значения снаружи (см. предыдущую попытку —
            // DatePicker, получив слишком много места в любом измерении, растягивается, заполняя
            // его, и тогда сжимается уже это раздутое пустое пространство).
            val naturalConstraints = Constraints(maxWidth = 400.dp.roundToPx(), maxHeight = 640.dp.roundToPx())
            val placeable = measurables.first().measure(naturalConstraints)
            val width = (placeable.width * scale).toInt()
            val height = (placeable.height * scale).toInt()
            layout(width, height) {
                placeable.placeRelativeWithLayer(0, 0) {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        }
    }
}

/** Обрезает [trim] пустого места снизу единственного дочернего элемента, не меняя его ширину и
 *  не обрезая видимое содержимое — измеряет как обычно, но занимает в родителе меньшую высоту. */
@Composable
private fun TrimBottom(trim: Dp, content: @Composable () -> Unit) {
    Layout(content = content) { measurables, constraints ->
        val placeable = measurables.first().measure(constraints)
        val height = (placeable.height - trim.roundToPx()).coerceAtLeast(0)
        layout(placeable.width, height) {
            placeable.placeRelative(0, 0)
        }
    }
}
