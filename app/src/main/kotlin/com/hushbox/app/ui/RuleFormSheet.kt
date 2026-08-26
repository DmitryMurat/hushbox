package com.hushbox.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.hushbox.app.R

/** «Все каналы» этого пакета — тот же сентинел, что [com.hushbox.app.data.local.AppRuleEntity.ALL_CHANNELS_ID]
 * (форма от конкретного kind правила не зависит). */
private const val ALL_CHANNELS_ID = ""

/** Тег для поиска поля текстового условия в UI-тестах (плейсхолдера в поле больше нет). */
const val TextPatternFieldTestTag = "rule_form_text_pattern_field"

/** Шаг формы — выбор приложения открывается отдельным диалогом от диалога с каналом/текстовым
 *  условием/сохранением (см. [RuleFormSheet]), чтобы каждый диалог оставался компактным и решал
 *  одну задачу, по образцу [SingleChoiceDialog]/[AppDialog], а не разрастался в один большой экран. */
private enum class RuleFormStep { App, Channel }

/**
 * Форма добавления/редактирования правила — общая и для белого, и для чёрного списка (оба
 * состоят только из пары приложение+канал). `isEditing` — редактируется существующая запись, а не
 * создаётся новая (влияет только на заголовок). `initial` задаёт приложение/канал, с которых форма
 * открывается уже заполненной — используется при редактировании (см. [RulePrefill]).
 * `availableApps`/`channelsFor`/`isDuplicate` приходят от вызывающей стороны (её конкретного
 * ViewModel — [RulesViewModel] или [BlacklistRulesViewModel]), чтобы сама форма не знала, какой
 * именно список правил редактируется.
 *
 * Состоит из двух диалогов на базе [AppDialog] ([RuleFormStep]): выбор приложения — отдельным
 * диалогом (там же поиск и список), канал+текстовое условие+сохранение — вторым, компактным.
 * Для нового правила форма стартует с выбора приложения; при редактировании (`initial != null`)
 * приложение и канал уже известны, поэтому форма сразу открывается на втором диалоге.
 *
 * `textPattern` в [onSave] — необязательное доп. условие: правило применяется, только если
 * заголовок или текст уведомления содержат эту подстроку (см.
 * [com.hushbox.app.data.local.AppRuleEntity.textPattern]). `isCriticalPackage` (по умолчанию всегда `false`)
 * используется только вкладкой «Чёрный список» — показывает предупреждение, что правило сможет
 * скрыть уведомления критичного источника (звонки/коды/банк), даже без текстового условия.
 */
@Composable
fun RuleFormSheet(
    isEditing: Boolean,
    availableApps: List<String>,
    initial: RulePrefill?,
    channelsFor: suspend (packageName: String) -> List<String>,
    isDuplicate: suspend (packageName: String, channelId: String, textPattern: String?, isNegated: Boolean) -> Boolean,
    isCriticalPackage: suspend (packageName: String) -> Boolean = { false },
    onDismiss: () -> Unit,
    onSave: (packageName: String, channelId: String, textPattern: String?, isNegated: Boolean) -> Unit,
) {
    var selectedPackage by remember { mutableStateOf(initial?.packageName) }
    var selectedChannel by remember { mutableStateOf(initial?.channelId) }
    var textPattern by remember { mutableStateOf(initial?.textPattern ?: "") }
    var isNegated by remember { mutableStateOf(initial?.isNegated ?: false) }
    var seenChannels by remember { mutableStateOf<List<String>>(emptyList()) }
    var appQuery by remember { mutableStateOf("") }
    var isDuplicateState by remember { mutableStateOf(false) }
    var isCriticalState by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(if (initial != null) RuleFormStep.Channel else RuleFormStep.App) }

    LaunchedEffect(selectedPackage) {
        val packageName = selectedPackage
        seenChannels = if (packageName != null) channelsFor(packageName) else emptyList()
        isCriticalState = packageName != null && isCriticalPackage(packageName)
    }

    LaunchedEffect(selectedPackage, selectedChannel, textPattern, isNegated) {
        val packageName = selectedPackage
        val channelId = selectedChannel
        isDuplicateState = if (packageName != null && channelId != null) {
            isDuplicate(packageName, channelId, textPattern.trim().ifBlank { null }, isNegated)
        } else {
            false
        }
    }

    when (step) {
        RuleFormStep.App -> AppDialog(
            onDismissRequest = onDismiss,
            title = {
                Text(
                    text = if (isEditing) stringResource(R.string.rule_form_title_edit) else stringResource(R.string.rule_form_title_new),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            buttons = {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel))
                }
                // «Далее» — только когда сюда вернулись через «Изменить» на диалоге канала (значит,
                // приложение уже было выбрано): позволяет уйти обратно на диалог канала, не трогая
                // выбор, если пользователь передумал его менять. Для нового правила selectedPackage
                // тут всегда null — кнопки нет, единственный способ продвинуться дальше — выбрать
                // приложение из списка.
                if (selectedPackage != null) {
                    TextButton(onClick = { step = RuleFormStep.Channel }) {
                        Text(stringResource(R.string.action_next))
                    }
                }
            },
        ) {
            AppPicker(
                apps = availableApps,
                query = appQuery,
                onQueryChange = { appQuery = it },
                selectedPackage = selectedPackage,
                onSelect = { packageName ->
                    // Канал сбрасывается, только если приложение реально изменилось — если выбрали то
                    // же самое (или просто подтвердили его повторным тапом), ранее выбранный канал
                    // остаётся в силе.
                    if (packageName != selectedPackage) {
                        selectedChannel = null
                    }
                    selectedPackage = packageName
                    appQuery = ""
                    step = RuleFormStep.Channel
                },
            )
        }

        RuleFormStep.Channel -> {
            val currentPackage = selectedPackage
            if (currentPackage != null) {
                AppDialog(
                    onDismissRequest = onDismiss,
                    title = {
                        Text(
                            text = if (isEditing) stringResource(R.string.rule_form_title_edit) else stringResource(R.string.rule_form_title_new),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    },
                    buttons = {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.action_cancel))
                        }
                        TextButton(
                            onClick = { onSave(currentPackage, selectedChannel!!, textPattern.trim().ifBlank { null }, isNegated) },
                            enabled = selectedChannel != null && !isDuplicateState,
                        ) {
                            Text(stringResource(R.string.action_save))
                        }
                    },
                ) {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        SelectedRow(
                            packageName = currentPackage,
                            onChangeClick = { step = RuleFormStep.App },
                        )

                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                        val currentChannel = selectedChannel
                        if (currentChannel == null) {
                            ChannelPicker(
                                channels = seenChannels,
                                onSelect = { channelId -> selectedChannel = channelId },
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(channelDisplayLabel(currentChannel), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                TextButton(onClick = { selectedChannel = null }, contentPadding = TextButtonEndFlushContentPadding) {
                                    Text(stringResource(R.string.action_change))
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                        if (currentChannel != null) {
                            TextPatternLabelToggle(
                                isNegated = isNegated,
                                onSelectPositive = remember { { isNegated = false } },
                                onSelectNegative = remember { { isNegated = true } },
                                modifier = Modifier.padding(top = 12.dp),
                            )
                            val textPatternInteractionSource = remember { MutableInteractionSource() }
                            val isTextPatternFocused by textPatternInteractionSource.collectIsFocusedAsState()
                            BasicTextField(
                                value = textPattern,
                                onValueChange = { textPattern = it },
                                // padding — до height(): иначе паддинг съедает внутреннюю высоту фиксированного
                                // 40dp-бокса вместо того, чтобы добавлять внешний отступ вокруг него. Без
                                // нижнего отступа — иначе он складывается с DIALOG_BOTTOM_GAP из AppDialog,
                                // и итоговый зазор до кнопок получается заметно больше, чем в остальных
                                // диалогах приложения.
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(40.dp).testTag(TextPatternFieldTestTag),
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = LocalContentColor.current),
                                singleLine = true,
                                interactionSource = textPatternInteractionSource,
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                decorationBox = { innerTextField ->
                                    OutlinedTextFieldDefaults.DecorationBox(
                                        value = textPattern,
                                        innerTextField = innerTextField,
                                        enabled = true,
                                        singleLine = true,
                                        visualTransformation = VisualTransformation.None,
                                        interactionSource = textPatternInteractionSource,
                                        // Placeholder виден только пока поле пустое и не в фокусе — как только туда
                                        // помещают курсор, текст-подсказка прячется (даже если ничего не введено),
                                        // и возвращается обратно, если пользователь ушёл из поля, ничего не введя.
                                        // onSurfaceVariant — это и есть дефолтный цвет плейсхолдера у
                                        // OutlinedTextFieldDefaults, визуально неотличим от него; берём приглушённый
                                        // alpha поверх LocalContentColor — тот же приём, что и disabledColor в
                                        // SettingsComponents.kt.
                                        placeholder = if (!isTextPatternFocused && textPattern.isEmpty()) {
                                            { Text(stringResource(R.string.label_optional), color = LocalContentColor.current.copy(alpha = 0.38f)) }
                                        } else {
                                            null
                                        },
                                        contentPadding = OutlinedTextFieldDefaults.contentPadding(top = 0.dp, bottom = 0.dp),
                                        container = {
                                            OutlinedTextFieldDefaults.Container(
                                                enabled = true,
                                                isError = false,
                                                interactionSource = textPatternInteractionSource,
                                                colors = OutlinedTextFieldDefaults.colors(),
                                            )
                                        },
                                    )
                                },
                            )
                        }

                        if (isCriticalState) {
                            Text(
                                text = stringResource(R.string.rule_form_critical_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }

                        if (isDuplicateState) {
                            Text(
                                text = stringResource(R.string.rule_duplicate_error),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** «Содержит | Не содержит текст» — оба варианта видны одновременно, выбранный подсвечен зелёным
 *  (тот же оттенок, что у иконки «в белом списке» на главном экране, см. `TabNotificationScreen`);
 *  клик по любому из слов «Содержит»/«Не содержит» выбирает соответствующее значение
 *  [com.hushbox.app.data.local.AppRuleEntity.isNegated].
 *
 *  Без `Modifier.padding`/фона/рамки на кликабельных `Text` — экспериментально подтверждено (см.
 *  [RuleFormSheetTest]/[RulesScreenTest]), что сочетание таких модификаторов с `Modifier.clickable`
 *  именно в этом месте детерминированно вешало тест-клок Robolectric в момент закрытия формы
 *  по «Сохранить» (клик происходит, но колбэк уже не долетает), пока форма была реализована через
 *  `ModalBottomSheet`. После перехода на диалоги на базе [AppDialog] ограничение не перепроверялось
 *  — виджет оставлен как есть, чтобы не рисковать регрессией теста без подтверждения. */
@Composable
private fun TextPatternLabelToggle(
    isNegated: Boolean,
    onSelectPositive: () -> Unit,
    onSelectNegative: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedColor = Color(0xFF2E7D32)
    val unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.label_text_pattern_positive_word),
            style = MaterialTheme.typography.labelLarge,
            color = if (isNegated) unselectedColor else selectedColor,
            modifier = Modifier.clickable(onClick = onSelectPositive),
        )
        Text(" | ", style = MaterialTheme.typography.labelLarge, color = unselectedColor)
        Text(
            stringResource(R.string.label_text_pattern_negative_word),
            style = MaterialTheme.typography.labelLarge,
            color = if (isNegated) selectedColor else unselectedColor,
            modifier = Modifier.clickable(onClick = onSelectNegative),
        )
    }
}

@Composable
private fun SelectedRow(packageName: String, onChangeClick: () -> Unit) {
    val (iconBitmap, resolvedLabel) = rememberAppIcon(packageName)
    Row(modifier = Modifier.fillMaxWidth().padding(top = 0.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(24.dp)) {
            AppIconImage(icon = iconBitmap, size = 24.dp)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(resolvedLabel, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onChangeClick, contentPadding = TextButtonEndFlushContentPadding) {
            Text(stringResource(R.string.action_change))
        }
    }
}

/** Обычный [ButtonDefaults.TextButtonContentPadding] без правого инсета — чтобы видимый край
 *  текста кнопки «Изменить» совпадал с правым краем текстового поля/остального контента диалога
 *  (у которых нет собственного правого паддинга), а не был сдвинут внутрь на стандартный отступ
 *  кнопки. */
private val TextButtonEndFlushContentPadding = PaddingValues(start = 12.dp, top = 8.dp, end = 0.dp, bottom = 8.dp)

@Composable
private fun ChannelPicker(channels: List<String>, onSelect: (String) -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).padding(vertical = 8.dp)) {
        item(key = "all") {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(ALL_CHANNELS_ID) }.padding(vertical = 12.dp),
            ) {
                Text(stringResource(R.string.all_channels), style = MaterialTheme.typography.bodyLarge)
            }
        }
        items(channels, key = { it }) { channelId ->
            Row(
                modifier = Modifier.animateItem().fillMaxWidth().clickable { onSelect(channelId) }.padding(vertical = 12.dp),
            ) {
                Text(channelId, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
