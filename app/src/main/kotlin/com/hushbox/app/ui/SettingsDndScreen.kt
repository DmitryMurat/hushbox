package com.hushbox.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import java.time.Duration

/** Теги переключателей экрана — используются в UI-тестах (SettingsSwitchRow не кликабелен целиком,
 *  клик засчитывается только по самому Switch, см. SettingsComponents.kt). */
const val SETTINGS_DND_MANUAL_SWITCH_TEST_TAG = "settings_dnd_manual_switch"
const val SETTINGS_DND_SCHEDULE_SWITCH_TEST_TAG = "settings_dnd_schedule_switch"
const val SETTINGS_DND_RESPECT_WHITELIST_SWITCH_TEST_TAG = "settings_dnd_respect_whitelist_switch"
const val SETTINGS_DND_SYNC_SYSTEM_SWITCH_TEST_TAG = "settings_dnd_sync_system_switch"

/** Бит каждого дня недели (индекс 0 = понедельник) — совпадает с [com.hushbox.app.notification.DndStateStore.scheduleDaysMask]. */
private val DND_DAY_BITS = (0..6).map { 1 shl it }

@Composable
private fun dndDayLabels(): List<String> = listOf(
    stringResource(R.string.settings_dnd_day_mon),
    stringResource(R.string.settings_dnd_day_tue),
    stringResource(R.string.settings_dnd_day_wed),
    stringResource(R.string.settings_dnd_day_thu),
    stringResource(R.string.settings_dnd_day_fri),
    stringResource(R.string.settings_dnd_day_sat),
    stringResource(R.string.settings_dnd_day_sun),
)

private fun formatHour(hour: Int): String = String.format("%02d:00", hour)

/** Экран «Настройки → Тихий режим (DND)» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.SettingsDnd]):
 * ручной тумблер с быстрыми таймерами, повторяющееся расписание тихих часов, исключение для белого
 * списка и синхронизация с системным DND Android. */
@Composable
fun SettingsDndScreen(
    viewModel: SettingsDndViewModel,
    onBackClick: () -> Unit,
) {
    val manualEnabled by viewModel.manualEnabled.collectAsState()
    val scheduleEnabled by viewModel.scheduleEnabled.collectAsState()
    val scheduleStartMinute by viewModel.scheduleStartMinute.collectAsState()
    val scheduleEndMinute by viewModel.scheduleEndMinute.collectAsState()
    val scheduleDaysMask by viewModel.scheduleDaysMask.collectAsState()
    val respectWhitelist by viewModel.respectWhitelist.collectAsState()
    val syncSystemDnd by viewModel.syncSystemDnd.collectAsState()

    var showStartDialog by remember { mutableStateOf(false) }
    var showEndDialog by remember { mutableStateOf(false) }
    val hourOptions = remember { (0..23).toList() }
    val dayLabels = dndDayLabels()

    ScreenScaffold(
        title = stringResource(R.string.settings_dnd_title),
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
                title = stringResource(R.string.settings_dnd_manual_title),
                description = stringResource(R.string.settings_dnd_manual_description),
                checked = manualEnabled,
                onCheckedChange = { viewModel.setManualEnabled(it) },
                modifier = Modifier.testTag(SETTINGS_DND_MANUAL_SWITCH_TEST_TAG),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                OutlinedButton(onClick = { viewModel.enableManualFor(Duration.ofMinutes(30)) }) {
                    Text(stringResource(R.string.settings_dnd_quick_30m))
                }
                OutlinedButton(onClick = { viewModel.enableManualFor(Duration.ofHours(1)) }) {
                    Text(stringResource(R.string.settings_dnd_quick_1h))
                }
                OutlinedButton(onClick = { viewModel.enableManualUntilMorning() }) {
                    Text(stringResource(R.string.settings_dnd_quick_morning))
                }
            }

            HorizontalDivider()

            SettingsSwitchRow(
                title = stringResource(R.string.settings_dnd_schedule_title),
                description = stringResource(R.string.settings_dnd_schedule_description),
                checked = scheduleEnabled,
                onCheckedChange = { viewModel.setScheduleEnabled(it) },
                modifier = Modifier.testTag(SETTINGS_DND_SCHEDULE_SWITCH_TEST_TAG),
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_dnd_schedule_start),
                subtitle = formatHour(scheduleStartMinute / 60),
                onClick = { showStartDialog = true },
            )
            SettingsClickableRow(
                title = stringResource(R.string.settings_dnd_schedule_end),
                subtitle = formatHour(scheduleEndMinute / 60),
                onClick = { showEndDialog = true },
            )
            Text(
                text = stringResource(R.string.settings_dnd_schedule_days),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                DND_DAY_BITS.forEachIndexed { index, bit ->
                    FilterChip(
                        selected = (scheduleDaysMask and bit) != 0,
                        onClick = { viewModel.toggleScheduleDay(bit) },
                        label = { Text(dayLabels[index]) },
                    )
                }
            }

            HorizontalDivider()

            SettingsSwitchRow(
                title = stringResource(R.string.settings_dnd_respect_whitelist_title),
                description = stringResource(R.string.settings_dnd_respect_whitelist_description),
                checked = respectWhitelist,
                onCheckedChange = { viewModel.setRespectWhitelist(it) },
                modifier = Modifier.testTag(SETTINGS_DND_RESPECT_WHITELIST_SWITCH_TEST_TAG),
            )
            SettingsSwitchRow(
                title = stringResource(R.string.settings_dnd_sync_system_title),
                description = stringResource(R.string.settings_dnd_sync_system_description),
                checked = syncSystemDnd,
                onCheckedChange = { viewModel.setSyncSystemDnd(it) },
                modifier = Modifier.testTag(SETTINGS_DND_SYNC_SYSTEM_SWITCH_TEST_TAG),
            )
        }
    }

    if (showStartDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_dnd_schedule_start),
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
            title = stringResource(R.string.settings_dnd_schedule_end),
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
