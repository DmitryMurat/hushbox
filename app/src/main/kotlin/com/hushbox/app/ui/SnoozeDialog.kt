package com.hushbox.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.window.Dialog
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
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.snooze_dialog_already_snoozed_title)) },
            text = {
                // Короткие время/дата в формате текущей локали (например, dd.MM.yyyy для ru,
                // M/d/yyyy для en-US) — а не единый DateFormat.getDateTimeInstance, чтобы текст
                // читался как "появится в <время> <дата>", а не единой строкой с датой первой.
                val (time, date) = remember(existingSnoozedUntil) {
                    val instant = Date(existingSnoozedUntil)
                    DateFormat.getTimeInstance(DateFormat.SHORT).format(instant) to
                        DateFormat.getDateInstance(DateFormat.SHORT).format(instant)
                }
                Text(stringResource(R.string.snooze_dialog_already_snoozed_message, time, date))
            },
            confirmButton = {
                TextButton(onClick = onCancelSnooze) {
                    Text(stringResource(R.string.snooze_dialog_cancel_snooze))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            },
        )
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

    when (step) {
        // Встроенный DatePickerDialog даже с explicit modifier на самом себе продолжал
        // растягиваться на всю ширину экрана (см. обсуждение с пользователем) — собственный
        // Dialog + Surface + Column с фиксированной шириной даёт полный контроль. tonalElevation —
        // как у стандартных DatePickerDialog/TimePicker (DatePickerDefaults.TonalElevation), иначе
        // фон под кнопками получается светлее самих пикеров (у них тональная заливка своя, встроенная).
        // usePlatformDefaultWidth = false — иначе окно Dialog само сжимается платформенным
        // ограничением ширины ДО того, как в него попадёт наш Column, и Android обрезает контент по
        // границе более узкого окна. Но при false Dialog уже не центрирует контент сам — оборачиваем
        // в Box(fillMaxSize, Alignment.Center), иначе диалог прижимается к левому верхнему углу экрана
        // (ровно то, что было видно на скриншоте — и заголовок, и вся карточка сдвинуты влево/вверх).
        SnoozeDialogStep.DATE -> Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
                    // Ширина берётся от отмасштабированного DatePicker (см. ShrinkToFit ниже) —
                    // заголовок и кнопки принудительно подгоняются под ту же ширину, тот же приём,
                    // что и в TimeContentWithMatchedButtons для шага времени.
                    DateContentWithMatchedWidth(
                        title = {
                            // Заголовок — свой Text снаружи DatePicker, тем же приёмом, что и у
                            // шага времени ниже, а не встроенный title-слот DatePicker: тот
                            // рассчитан на собственную внутреннюю раскладку пикера и без неё
                            // "уезжал" в сторону при любой попытке переопределить его стиль.
                            Text(
                                text = stringResource(R.string.snooze_dialog_pick_date_title),
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.padding(
                                    start = DIALOG_HORIZONTAL_PADDING,
                                    end = DIALOG_HORIZONTAL_PADDING,
                                    top = DIALOG_TOP_GAP,
                                    bottom = DIALOG_TOP_GAP,
                                ),
                            )
                        },
                        picker = {
                            ShrinkDatePickerLayout {
                                // showModeToggle = false — сетку/ввод больше не нужно переключать
                                // (сетка всегда доступна), убирает лишнюю кнопку-переключатель.
                                // title = null — заголовок теперь наш, выше.
                                DatePicker(state = datePickerState, showModeToggle = false, title = null)
                            }
                        },
                        message = {
                            // Box — всегда ровно один layout-узел, даже когда isDateValid == true и
                            // внутренний if ничего не рендерит. DateContentWithMatchedWidth ждёт
                            // РОВНО 4 измеримых элемента (title/picker/message/buttons) в плоском
                            // списке Layout(content = {...}) — если message условно не создаёт узел
                            // вообще, список схлопывается до 3 элементов и measurables[3] падает
                            // с IndexOutOfBoundsException (было и упало именно так на устройстве).
                            Box {
                                // Под пикером, сразу над кнопками — тот же приём, что и у ошибки на
                                // шаге времени. Слот измеряется с шириной, уже равной ширине
                                // DatePicker (см. DateContentWithMatchedWidth), поэтому fillMaxWidth()
                                // здесь не раздвигает диалог.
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
                        },
                        buttons = {
                            Row(
                                modifier = Modifier.padding(DIALOG_BOTTOM_GAP),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
                                TextButton(onClick = { step = SnoozeDialogStep.TIME }, enabled = isDateValid) {
                                    Text(stringResource(R.string.action_next))
                                }
                            }
                        },
                    )
                }
            }
        }

        // M3 не поставляет готовый TimePickerDialog (в отличие от DatePickerDialog) — свой Dialog
        // вместо AlertDialog, т.к. у AlertDialog отступы рассчитаны на текстовый контент и между
        // циферблатом и кнопками получался неоправданно большой зазор. Обычные (дефолтные)
        // DialogProperties — эта форма и так помещается на экран корректно без usePlatformDefaultWidth.
        SnoozeDialogStep.TIME -> Dialog(onDismissRequest = onDismiss) {
            Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
                // Ширина всей карточки берётся от контента (циферблат + отступы 24dp с каждой
                // стороны), а не задаётся фиксированной 360dp — иначе ряд кнопок (fillMaxWidth
                // + Arrangement.End) растягивался на полные 360dp, а сам циферблат оставался
                // Start-выровненным в этой же ширине, из-за чего отступ справа выглядел вдвое
                // больше отступа слева. TimeContentWithMatchedButtons измеряет верхний блок,
                // затем принудительно даёт ряду кнопок ровно ту же ширину.
                TimeContentWithMatchedButtons(
                    content = {
                        // Все вертикальные отступы — 8dp, как и у ряда кнопок ниже (единственный
                        // не поддающийся контролю разрыв — между цифровым временем и циферблатом
                        // внутри самого TimePicker, у него нет отдельного публичного слота между
                        // ними, чтобы задать его так же).
                        Column(
                            modifier = Modifier.padding(
                                start = DIALOG_HORIZONTAL_PADDING,
                                end = DIALOG_HORIZONTAL_PADDING,
                                top = DIALOG_TOP_GAP,
                            ),
                        ) {
                            Text(
                                text = stringResource(R.string.snooze_dialog_pick_time_title),
                                style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.padding(bottom = DIALOG_TOP_GAP),
                            )
                            // TimePicker несёт собственный запас пустого места снизу (часть его
                            // layout, недоступна для настройки через публичный API) — TrimBottom
                            // обрезает этот хвост пустоты почти целиком, не затрагивая сам
                            // циферблат, оставляя видимый отступ до кнопок равным паддингу
                            // самого ряда кнопок (8dp) ниже.
                            TrimBottom(trim = 24.dp) {
                                TimePicker(state = timePickerState)
                            }
                            if (!isTimeInFuture) {
                                // align(CenterHorizontally), а не fillMaxWidth() — content-Column
                                // здесь измеряется без верхнего предела по ширине (см.
                                // TimeContentWithMatchedButtons), fillMaxWidth() потребовал бы всю
                                // доступную (фактически — экрана) ширину и раздвигал бы весь диалог
                                // при появлении текста. align центрирует в уже сложившейся ширине
                                // (задана циферблатом), не влияя на неё.
                                Text(
                                    text = stringResource(R.string.snooze_dialog_time_in_past),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp),
                                )
                            }
                        }
                    },
                    buttons = {
                        // Отдельный узкий отступ вокруг самого ряда кнопок (не наследует верхний
                        // паддинг контента) — эталонные 8dp, под которые подгоняются остальные
                        // вертикальные отступы выше.
                        Row(
                            modifier = Modifier.padding(DIALOG_BOTTOM_GAP),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(onClick = { step = SnoozeDialogStep.DATE }) {
                                Text(stringResource(R.string.action_back))
                            }
                            TextButton(onClick = { onConfirm(targetMillis()) }, enabled = isTimeInFuture) {
                                Text(stringResource(R.string.snooze_dialog_confirm))
                            }
                        }
                    },
                )
            }
        }
    }
}

/** Кладёт [content] сверху и [buttons] снизу друг под другом, принудительно давая [buttons] ровно
 *  ту же ширину, что фактически занял [content] — а не ширину всего диалога, если та шире контента
 *  (см. использование выше: ряд кнопок должен заканчиваться там же, где заканчивается циферблат). */
@Composable
private fun TimeContentWithMatchedButtons(
    content: @Composable () -> Unit,
    buttons: @Composable () -> Unit,
) {
    Layout(content = { content(); buttons() }) { measurables, constraints ->
        val contentPlaceable = measurables[0].measure(constraints.copy(minWidth = 0))
        val width = contentPlaceable.width
        val buttonsPlaceable = measurables[1].measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(width, contentPlaceable.height + buttonsPlaceable.height) {
            contentPlaceable.placeRelative(0, 0)
            buttonsPlaceable.placeRelative(0, contentPlaceable.height)
        }
    }
}

/** Ставит [title] сверху, затем [picker] (уже отмасштабированный до целевой ширины — см.
 *  [ShrinkToFit]), затем [buttons] — ширина всей колонки берётся от [picker], а [buttons]
 *  принудительно подгоняется под неё же (аналогично [TimeContentWithMatchedButtons]). */
@Composable
private fun DateContentWithMatchedWidth(
    title: @Composable () -> Unit,
    picker: @Composable () -> Unit,
    message: @Composable () -> Unit,
    buttons: @Composable () -> Unit,
) {
    Layout(content = { title(); picker(); message(); buttons() }) { measurables, constraints ->
        val pickerPlaceable = measurables[1].measure(constraints.copy(minWidth = 0))
        val width = pickerPlaceable.width
        val titlePlaceable = measurables[0].measure(constraints.copy(minWidth = 0, maxWidth = width))
        val messagePlaceable = measurables[2].measure(constraints.copy(minWidth = width, maxWidth = width))
        val buttonsPlaceable = measurables[3].measure(constraints.copy(minWidth = width, maxWidth = width))
        val height = titlePlaceable.height + pickerPlaceable.height + messagePlaceable.height + buttonsPlaceable.height
        layout(width, height) {
            titlePlaceable.placeRelative(0, 0)
            pickerPlaceable.placeRelative(0, titlePlaceable.height)
            messagePlaceable.placeRelative(0, titlePlaceable.height + pickerPlaceable.height)
            buttonsPlaceable.placeRelative(0, titlePlaceable.height + pickerPlaceable.height + messagePlaceable.height)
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
