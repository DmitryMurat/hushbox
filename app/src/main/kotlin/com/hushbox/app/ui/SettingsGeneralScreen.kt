package com.hushbox.app.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.hushbox.app.R
import com.hushbox.app.notification.LANGUAGE_EN
import com.hushbox.app.notification.LANGUAGE_RU

/** Экран «Настройки → Общие» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.SettingsGeneral]):
 * язык приложения, автозапуск, диплинк на автозапуск производителя и очистка данных. */
@Composable
fun SettingsGeneralScreen(
    viewModel: SettingsViewModel,
    onBackClick: () -> Unit,
) {
    val autostartEnabled by viewModel.autostartEnabled.collectAsState()
    val appLanguage by viewModel.appLanguage.collectAsState()
    val context = LocalContext.current
    val activity = context as? Activity
    val manufacturerAutostartTarget = remember { ManufacturerAutostart.resolve(context) }
    var showClearDataConfirm by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }

    ScreenScaffold(
        title = stringResource(R.string.settings_general_title),
        onMenuClick = onBackClick,
        showBackArrow = true,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            SettingsClickableRow(
                title = stringResource(R.string.settings_language_title),
                subtitle = if (appLanguage == LANGUAGE_RU) {
                    stringResource(R.string.language_russian)
                } else {
                    stringResource(R.string.language_english)
                },
                onClick = { showLanguageDialog = true },
            )
            SettingsSwitchRow(
                title = stringResource(R.string.settings_autostart_title),
                description = stringResource(R.string.settings_autostart_description),
                checked = autostartEnabled,
                onCheckedChange = { viewModel.setAutostartEnabled(it) },
            )
            // Не путать с тумблером выше: тот включает/выключает собственный BootCompletedReceiver
            // приложения (запуск обработки после перезагрузки), а этот пункт — диплинк на системный
            // экран автозапуска/энергосбережения конкретного производителя устройства (см.
            // ManufacturerAutostart), который часть OEM-прошивок требует настроить отдельно.
            if (manufacturerAutostartTarget != null) {
                SettingsClickableRow(
                    title = stringResource(R.string.settings_battery_optimization_title),
                    subtitle = stringResource(R.string.settings_battery_optimization_description),
                    onClick = { ManufacturerAutostart.launch(context, manufacturerAutostartTarget.intent) },
                )
            }
            SettingsClickableRow(
                title = stringResource(R.string.settings_clear_data_title),
                subtitle = stringResource(R.string.settings_clear_data_description),
                onClick = { showClearDataConfirm = true },
            )
        }
    }

    if (showClearDataConfirm) {
        AlertDialog(
            onDismissRequest = { showClearDataConfirm = false },
            title = { Text(stringResource(R.string.dialog_clear_data_title)) },
            text = {
                Text(stringResource(R.string.dialog_clear_data_text))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllData()
                        showClearDataConfirm = false
                    },
                ) {
                    Text(stringResource(R.string.action_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDataConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(stringResource(R.string.settings_language_title)) },
            text = {
                Column {
                    listOf(
                        LANGUAGE_EN to R.string.language_english,
                        LANGUAGE_RU to R.string.language_russian,
                    ).forEach { (language, labelRes) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showLanguageDialog = false
                                    if (language != appLanguage) {
                                        viewModel.setAppLanguage(language)
                                        if (shouldManuallyRecreateForLanguageChange(Build.VERSION.SDK_INT)) {
                                            activity?.recreate()
                                        }
                                    }
                                },
                        ) {
                            RadioButton(
                                selected = appLanguage == language,
                                onClick = {
                                    showLanguageDialog = false
                                    if (language != appLanguage) {
                                        viewModel.setAppLanguage(language)
                                        if (shouldManuallyRecreateForLanguageChange(Build.VERSION.SDK_INT)) {
                                            activity?.recreate()
                                        }
                                    }
                                },
                            )
                            Text(stringResource(labelRes))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

/** На API 33+ система сама асинхронно пересоздаёт Activity при смене
 * LocaleManager.applicationLocales (см. [com.hushbox.app.notification.ProcessingStateStore.setAppLanguage]).
 * Дублирующий ручной recreate() на этих версиях создавал гонку двух пересозданий подряд, из-за
 * которой навигационный back stack не успевал восстановиться и пользователя выбрасывало на
 * стартовый экран вместо экрана настроек. На более старых версиях системного recreate нет, и
 * ручной вызов по-прежнему нужен. */
internal fun shouldManuallyRecreateForLanguageChange(sdkInt: Int): Boolean =
    sdkInt < Build.VERSION_CODES.TIRAMISU
