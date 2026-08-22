package com.hushbox.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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

private fun formatHour(hour: Int): String = String.format("%02d:00", hour)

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
    var showStartDialog by remember { mutableStateOf(false) }
    var showEndDialog by remember { mutableStateOf(false) }
    val hourOptions = remember { (0..23).toList() }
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
                    formatHour(scheduleStartMinute / 60),
                    formatHour(scheduleEndMinute / 60),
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
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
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

    if (showRangeDialog) {
        QuietModeTimeRangeDialog(
            startMinute = scheduleStartMinute,
            endMinute = scheduleEndMinute,
            onDismiss = { showRangeDialog = false },
            onStartClick = { showStartDialog = true },
            onEndClick = { showEndDialog = true },
        )
    }
    if (showStartDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_quiet_mode_schedule_start),
            options = hourOptions,
            selectedOption = scheduleStartMinute / 60,
            label = { formatHour(it) },
            onDismiss = { showStartDialog = false },
            onSelect = { hour ->
                showStartDialog = false
                viewModel.setScheduleStartHour(hour)
            },
        )
    }
    if (showEndDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_quiet_mode_schedule_end),
            options = hourOptions,
            selectedOption = scheduleEndMinute / 60,
            label = { formatHour(it) },
            onDismiss = { showEndDialog = false },
            onSelect = { hour ->
                showEndDialog = false
                viewModel.setScheduleEndHour(hour)
            },
        )
    }
}

/** Диалог «Время действия тихого режима» — показывает начало/конец интервала, тап по каждому
 *  открывает [SingleChoiceDialog] с выбором часа (циферблат переиспользуется, отдельного колёсика
 *  времени не заводим). Стек диалогов: этот остаётся открытым под диалогом выбора часа и сразу
 *  отражает выбранное значение после его закрытия. */
@Composable
private fun QuietModeTimeRangeDialog(
    startMinute: Int,
    endMinute: Int,
    onDismiss: () -> Unit,
    onStartClick: () -> Unit,
    onEndClick: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_quiet_mode_schedule_range_title)) },
        text = {
            Column {
                SettingsClickableRow(
                    title = stringResource(R.string.settings_quiet_mode_schedule_start),
                    subtitle = formatHour(startMinute / 60),
                    onClick = onStartClick,
                )
                SettingsClickableRow(
                    title = stringResource(R.string.settings_quiet_mode_schedule_end),
                    subtitle = formatHour(endMinute / 60),
                    onClick = onEndClick,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
    )
}
