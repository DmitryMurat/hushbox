package com.hushbox.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.hushbox.app.R

/** Теги переключателей экрана — используются в UI-тестах (SettingsSwitchRow не кликабелен целиком,
 *  клик засчитывается только по самому Switch, см. SettingsComponents.kt). */
const val SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG = "settings_quiet_mode_schedule_switch"
const val SETTINGS_QUIET_MODE_RESPECT_WHITELIST_SWITCH_TEST_TAG = "settings_quiet_mode_respect_whitelist_switch"
const val SETTINGS_QUIET_MODE_QUEUE_IMPORTANT_SWITCH_TEST_TAG = "settings_quiet_mode_queue_important_switch"
const val SETTINGS_QUIET_MODE_SYNC_SYSTEM_SWITCH_TEST_TAG = "settings_quiet_mode_sync_system_switch"

/** Бит каждого дня недели (индекс 0 = понедельник) — совпадает с [com.hushbox.app.notification.QuietModeStateStore.scheduleDaysMask]. */
private val QUIET_MODE_DAY_BITS = (0..6).map { 1 shl it }

@Composable
private fun quietModeDayLabels(): List<String> = listOf(
    stringResource(R.string.settings_quiet_mode_day_mon),
    stringResource(R.string.settings_quiet_mode_day_tue),
    stringResource(R.string.settings_quiet_mode_day_wed),
    stringResource(R.string.settings_quiet_mode_day_thu),
    stringResource(R.string.settings_quiet_mode_day_fri),
    stringResource(R.string.settings_quiet_mode_day_sat),
    stringResource(R.string.settings_quiet_mode_day_sun),
)

/** [minute] — минуты от начала суток (0..1439). */
private fun formatTime(minute: Int): String = String.format("%02d:%02d", minute / 60, minute % 60)

/** Экран «Настройки → Тихий режим» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.SettingsQuietMode]):
 * повторяющееся расписание тихих часов, исключение для белого списка и синхронизация с системным
 * DND Android. Ручной тумблер "здесь и сейчас" убран из этого экрана — включается только кнопкой
 * в сводке статус-бара (см. [HushboxStatusNotifier]/[QuietModeToggleReceiver]) или системным DND при
 * включённой синхронизации. */
@Composable
fun SettingsQuietModeScreen(
    viewModel: SettingsQuietModeViewModel,
    onBackClick: () -> Unit,
) {
    val scheduleEnabled by viewModel.scheduleEnabled.collectAsState()
    val scheduleStartMinute by viewModel.scheduleStartMinute.collectAsState()
    val scheduleEndMinute by viewModel.scheduleEndMinute.collectAsState()
    val scheduleDaysMask by viewModel.scheduleDaysMask.collectAsState()
    val respectWhitelist by viewModel.respectWhitelist.collectAsState()
    val queueImportantEnabled by viewModel.queueImportantEnabled.collectAsState()
    val syncSystemDnd by viewModel.syncSystemDnd.collectAsState()

    var showRangeDialog by remember { mutableStateOf(false) }
    var showStartTimePicker by remember { mutableStateOf(false) }
    var showEndTimePicker by remember { mutableStateOf(false) }
    val dayLabels = quietModeDayLabels()

    ScreenScaffold(
        title = stringResource(R.string.settings_quiet_mode_title),
        onMenuClick = onBackClick,
        showBackArrow = true,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            SettingsSwitchRow(
                title = stringResource(R.string.settings_quiet_mode_respect_whitelist_title),
                description = stringResource(R.string.settings_quiet_mode_respect_whitelist_description),
                checked = respectWhitelist,
                onCheckedChange = { viewModel.setRespectWhitelist(it) },
                modifier = Modifier.testTag(SETTINGS_QUIET_MODE_RESPECT_WHITELIST_SWITCH_TEST_TAG),
            )
            SettingsSwitchRow(
                title = stringResource(R.string.settings_quiet_mode_queue_important_title),
                description = stringResource(R.string.settings_quiet_mode_queue_important_description),
                checked = queueImportantEnabled,
                onCheckedChange = { viewModel.setQueueImportantEnabled(it) },
                modifier = Modifier.testTag(SETTINGS_QUIET_MODE_QUEUE_IMPORTANT_SWITCH_TEST_TAG),
            )
            SettingsSwitchRow(
                title = stringResource(R.string.settings_quiet_mode_sync_system_title),
                description = stringResource(R.string.settings_quiet_mode_sync_system_description),
                checked = syncSystemDnd,
                onCheckedChange = { viewModel.setSyncSystemDnd(it) },
                modifier = Modifier.testTag(SETTINGS_QUIET_MODE_SYNC_SYSTEM_SWITCH_TEST_TAG),
            )

            SettingsSwitchRow(
                title = stringResource(R.string.settings_quiet_mode_schedule_title),
                description = stringResource(R.string.settings_quiet_mode_schedule_description),
                checked = scheduleEnabled,
                onCheckedChange = { viewModel.setScheduleEnabled(it) },
                modifier = Modifier.testTag(SETTINGS_QUIET_MODE_SCHEDULE_SWITCH_TEST_TAG),
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_quiet_mode_schedule_range_title),
                subtitle = stringResource(
                    R.string.settings_quiet_mode_schedule_range_description,
                    formatTime(scheduleStartMinute),
                    formatTime(scheduleEndMinute),
                ),
                enabled = scheduleEnabled,
                onClick = { showRangeDialog = true },
            )
            Text(
                text = stringResource(R.string.settings_quiet_mode_schedule_days),
                style = MaterialTheme.typography.bodyLarge,
                color = if (scheduleEnabled) Color.Unspecified else LocalContentColor.current.copy(alpha = 0.38f),
                modifier = Modifier.padding(start = 16.dp, top = 8.dp),
            )
            ShrinkToFitWidth {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                ) {
                    QUIET_MODE_DAY_BITS.forEachIndexed { index, bit ->
                        FilterChip(
                            selected = (scheduleDaysMask and bit) != 0,
                            onClick = { viewModel.toggleScheduleDay(bit) },
                            enabled = scheduleEnabled,
                            label = { Text(dayLabels[index]) },
                        )
                    }
                }
            }
        }
    }

    if (showRangeDialog) {
        QuietModeTimeRangeDialog(
            startMinute = scheduleStartMinute,
            endMinute = scheduleEndMinute,
            onDismiss = { showRangeDialog = false },
            onStartClick = { showStartTimePicker = true },
            onEndClick = { showEndTimePicker = true },
        )
    }
    if (showStartTimePicker) {
        QuietModeTimeDialog(
            initialMinute = scheduleStartMinute,
            onDismiss = { showStartTimePicker = false },
            onConfirm = { minute ->
                showStartTimePicker = false
                viewModel.setScheduleStartMinute(minute)
            },
        )
    }
    if (showEndTimePicker) {
        QuietModeTimeDialog(
            initialMinute = scheduleEndMinute,
            onDismiss = { showEndTimePicker = false },
            onConfirm = { minute ->
                showEndTimePicker = false
                viewModel.setScheduleEndMinute(minute)
            },
        )
    }
}

/** Диалог «Время тихого режима» — начало и конец интервала показаны крупными цифрами через тире, без
 *  подписей "Начало"/"Конец" (доступны как contentDescription для скринридеров). Тап по любому из них
 *  открывает [QuietModeTimeDialog] — циферблат вместо списка часов. Стек диалогов: этот остаётся
 *  открытым под диалогом выбора времени и сразу отражает выбранное значение после его закрытия. */
@Composable
private fun QuietModeTimeRangeDialog(
    startMinute: Int,
    endMinute: Int,
    onDismiss: () -> Unit,
    onStartClick: () -> Unit,
    onEndClick: () -> Unit,
) {
    val startLabel = stringResource(R.string.settings_quiet_mode_schedule_start)
    val endLabel = stringResource(R.string.settings_quiet_mode_schedule_end)
    // Собственная обвязка (Dialog+Surface), а не AlertDialog — у AlertDialog отступ "заголовок ->
    // контент" и "контент -> кнопки" заданы разными непрозрачными дефолтами M3, которые нельзя
    // сравнять между собой без полного отказа от его внутренней раскладки. Явные отступы здесь
    // подобраны так, чтобы РЕАЛЬНЫЙ видимый зазор (измерено на устройстве через uiautomator dump)
    // совпадал по обе стороны: TextButton несёт свой встроенный вертикальный паддинг (~14dp),
    // которого нет у заголовка, поэтому отступ перед кнопкой (RANGE_DIALOG_TIME_TO_BUTTON_GAP)
    // меньше отступа после заголовка (RANGE_DIALOG_VERTICAL_GAP) ровно на эту разницу.
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = stringResource(R.string.settings_quiet_mode_schedule_range_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(bottom = RANGE_DIALOG_VERTICAL_GAP),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = RANGE_DIALOG_TIME_TO_BUTTON_GAP),
                ) {
                    Text(
                        text = formatTime(startMinute),
                        style = MaterialTheme.typography.displaySmall,
                        modifier = Modifier
                            .clickable(onClick = onStartClick)
                            .semantics { contentDescription = startLabel }
                            .padding(8.dp),
                    )
                    Text(
                        text = "—",
                        style = MaterialTheme.typography.displaySmall,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    Text(
                        text = formatTime(endMinute),
                        style = MaterialTheme.typography.displaySmall,
                        modifier = Modifier
                            .clickable(onClick = onEndClick)
                            .semantics { contentDescription = endLabel }
                            .padding(8.dp),
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            }
        }
    }
}

/** Отступ "заголовок -> цифры" и "цифры -> кнопка" в [QuietModeTimeRangeDialog] — намеренно один и
 *  тот же (см. запрос пользователя сравнять оба отступа). */
private val RANGE_DIALOG_VERTICAL_GAP = 24.dp

/** Отступ перед кнопкой «Закрыть» — меньше [RANGE_DIALOG_VERTICAL_GAP] на встроенный вертикальный
 *  паддинг самого TextButton (см. комментарий у [QuietModeTimeRangeDialog]), чтобы итоговый видимый
 *  зазор совпадал с зазором "заголовок -> цифры". */
private val RANGE_DIALOG_TIME_TO_BUTTON_GAP = 10.dp

/**
 * Сжимает единственного composable-ребёнка [content] по ширине, если его естественный размер не
 * влезает в доступную ширину экрана — семь дней недели на узких экранах иначе обрезаются или
 * переносятся. Измеряет ребёнка без ограничения по ширине (его "стандартный" размер), затем, если
 * он шире того, что реально доступно, визуально уменьшает всё через `graphicsLayer` (тот же приём,
 * что и `ShrinkDatePickerLayout` в SnoozeDialog.kt, но без компенсации `fontScale` — тут только
 * компактные подписи дней недели, лёгкое сжатие не размывает их заметно). Если ребёнок и так
 * влезает — размер не меняется.
 */
@Composable
private fun ShrinkToFitWidth(content: @Composable () -> Unit) {
    Layout(content = content) { measurables, constraints ->
        val naturalPlaceable = measurables.first().measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
        val availableWidth = constraints.maxWidth
        val scale = if (naturalPlaceable.width > availableWidth && naturalPlaceable.width > 0) {
            availableWidth.toFloat() / naturalPlaceable.width
        } else {
            1f
        }
        val width = (naturalPlaceable.width * scale).toInt()
        val height = (naturalPlaceable.height * scale).toInt()
        layout(width, height) {
            naturalPlaceable.placeRelativeWithLayer(0, 0) {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
            }
        }
    }
}

/** Диалог выбора времени — циферблат ([TimePicker]) вместо списка часов, по образцу шага времени в
 *  [SnoozeDialog]. Своя копия обвязки (Dialog+Surface), а не переиспользование приватных хелперов
 *  SnoozeDialog.kt — тут всего один шаг (без даты), обвязка сильно проще. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuietModeTimeDialog(
    initialMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (minute: Int) -> Unit,
) {
    val context = LocalContext.current
    val timePickerState = rememberTimePickerState(
        initialHour = initialMinute / 60,
        initialMinute = initialMinute % 60,
        is24Hour = android.text.format.DateFormat.is24HourFormat(context),
    )
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
            Column(modifier = Modifier.padding(24.dp)) {
                TimePicker(state = timePickerState)
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_cancel))
                    }
                    TextButton(onClick = { onConfirm(timePickerState.hour * 60 + timePickerState.minute) }) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }
    }
}
