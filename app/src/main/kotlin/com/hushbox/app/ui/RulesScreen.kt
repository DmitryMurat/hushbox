package com.hushbox.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.hushbox.app.R
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.notification.Priority

/** Приложение+канал, с которых нужно предзаполнить форму добавления — пришедшие из пункта
 * «Создать правило» на карточке оповещения (см. [TabNotificationScreen]/[NotificationHistoryScreen]). */
data class RulePrefill(val packageName: String, val channelId: String)

/**
 * Экран «Белый список» (Screen.APP_RULES в [MainScreen]): allowlist-правила «показывать всегда» по
 * паре пакет+канал (см. [AppRuleEntity], применение — [com.hushbox.app.notification.NotificationClassifier]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(
    modifier: Modifier = Modifier,
    viewModel: RulesViewModel = hiltViewModel(),
    prefill: RulePrefill? = null,
    onPrefillConsumed: () -> Unit = {},
) {
    val rules by viewModel.rules.collectAsState()
    var formTarget by remember { mutableStateOf<AppRuleEntity?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var formInitial by remember { mutableStateOf<RulePrefill?>(null) }
    var deleteDialogFor by remember { mutableStateOf<AppRuleEntity?>(null) }

    // Сортировка по названию приложения (сначала) и канала (потом) — оба резолвятся асинхронно
    // через AppIconCache, поэтому список пересчитывается ещё раз, когда лейблы подгрузятся.
    val context = LocalContext.current
    var labelsVersion by remember { mutableStateOf(0) }
    LaunchedEffect(rules) {
        rules.map { it.packageName }.distinct().forEach { packageName ->
            if (AppIconCache.peekLabel(packageName) == null) {
                AppIconCache.label(context, packageName)
            }
        }
        labelsVersion++
    }
    val allChannelsLabel = stringResource(R.string.all_channels)
    val sortedRules = remember(rules, labelsVersion) {
        rules.sortedWith(
            compareBy<AppRuleEntity, String>(String.CASE_INSENSITIVE_ORDER) { AppIconCache.peekLabel(it.packageName) ?: it.packageName }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { channelSortKey(it.channelId, allChannelsLabel) },
        )
    }

    LaunchedEffect(prefill) {
        if (prefill != null) {
            formTarget = null
            formInitial = prefill
            showForm = true
            onPrefillConsumed()
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    formTarget = null
                    formInitial = null
                    showForm = true
                },
            ) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.cd_add_rule))
            }
        },
    ) { paddingValues ->
        Crossfade(targetState = sortedRules.isEmpty(), label = "rules_empty_state") { empty ->
            if (empty) {
                Box(modifier = Modifier.padding(paddingValues).fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.rules_empty),
                        modifier = Modifier.padding(24.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.padding(paddingValues).fillMaxSize(),
                    contentPadding = PaddingValues(all = 8.dp),
                ) {
                    items(sortedRules, key = { it.packageName to it.channelId }) { rule ->
                        RuleRow(
                            rule = rule,
                            modifier = Modifier.animateItem(),
                            onEdit = {
                                formTarget = rule
                                formInitial = RulePrefill(rule.packageName, rule.channelId)
                                showForm = true
                            },
                            onDelete = { deleteDialogFor = rule },
                            onToggleEnabled = { viewModel.setEnabled(rule, !rule.enabled) },
                        )
                    }
                }
            }
        }
    }

    if (showForm) {
        RuleFormSheet(
            viewModel = viewModel,
            original = formTarget,
            initial = formInitial,
            onDismiss = { showForm = false },
            onSave = { packageName, channelId, priority ->
                viewModel.save(formTarget, packageName, channelId, priority)
                showForm = false
            },
        )
    }

    deleteDialogFor?.let { rule ->
        var animatedIn by remember(rule) { mutableStateOf(false) }
        LaunchedEffect(rule) { animatedIn = true }
        val scale by animateFloatAsState(if (animatedIn) 1f else 0.85f, label = "delete_rule_dialog_scale")
        val alpha by animateFloatAsState(if (animatedIn) 1f else 0f, label = "delete_rule_dialog_alpha")
        val contentModifier = Modifier.graphicsLayer(scaleX = scale, scaleY = scale, alpha = alpha)
        AlertDialog(
            onDismissRequest = { deleteDialogFor = null },
            title = { Text(stringResource(R.string.dialog_delete_rule_title), modifier = contentModifier) },
            text = { Text(stringResource(R.string.dialog_delete_rule_text), modifier = contentModifier) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(rule)
                        deleteDialogFor = null
                    },
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteDialogFor = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun RuleRow(
    rule: AppRuleEntity,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var iconBitmap by remember(rule.packageName) { mutableStateOf(AppIconCache.peekIcon(rule.packageName)) }
    var appLabel by remember(rule.packageName) { mutableStateOf(AppIconCache.peekLabel(rule.packageName) ?: rule.packageName) }
    LaunchedEffect(rule.packageName) {
        iconBitmap = AppIconCache.icon(context, rule.packageName)
        appLabel = AppIconCache.label(context, rule.packageName)
    }
    val channelLabel = channelDisplayLabel(rule.channelId)
    var showMenu by remember { mutableStateOf(false) }

    Card(modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Circle,
                contentDescription = if (rule.enabled) stringResource(R.string.cd_rule_enabled) else stringResource(R.string.cd_rule_disabled),
                tint = if (rule.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(12.dp).clickable(onClick = onToggleEnabled),
            )
            Box(modifier = Modifier.padding(start = 12.dp).size(32.dp)) {
                val icon = iconBitmap
                if (icon != null) {
                    Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(32.dp))
                } else {
                    Icon(Icons.Filled.Apps, contentDescription = null, modifier = Modifier.size(32.dp))
                }
            }
            Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                Text(appLabel, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(channelLabel, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(priorityLabel(rule.priority), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_rule_actions))
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_edit_rule)) },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(if (rule.enabled) stringResource(R.string.action_disable_rule) else stringResource(R.string.action_enable_rule)) },
                        leadingIcon = { Icon(Icons.Filled.PowerSettingsNew, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onToggleEnabled()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_delete_rule)) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun channelDisplayLabel(channelId: String): String =
    if (channelId == AppRuleEntity.ALL_CHANNELS_ID) stringResource(R.string.all_channels) else channelId

/** Переиспользует названия вкладок («Важные»/«Скрытые») — то же слово, что видит пользователь
 * на самих вкладках, куда правило фактически определяет уведомление. */
@Composable
private fun priorityLabel(priority: Priority): String = when (priority) {
    Priority.IMPORTANT -> stringResource(R.string.tab_important)
    Priority.LOW -> stringResource(R.string.tab_low)
    else -> priority.name
}

private fun channelSortKey(channelId: String, allChannelsLabel: String): String =
    if (channelId == AppRuleEntity.ALL_CHANNELS_ID) allChannelsLabel else channelId

/**
 * Форма добавления/редактирования правила. `original` — редактируемая запись (`null` при
 * создании нового правила). `initial` задаёт приложение/канал, с которых форма открывается уже
 * заполненной — используется и для редактирования, и для предзаполнения из карточки оповещения
 * (см. [RulePrefill]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RuleFormSheet(
    viewModel: RulesViewModel,
    original: AppRuleEntity?,
    initial: RulePrefill?,
    onDismiss: () -> Unit,
    onSave: (packageName: String, channelId: String, priority: Priority) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState()
    val availableApps by viewModel.availableApps.collectAsState()

    var selectedPackage by remember { mutableStateOf(initial?.packageName) }
    var selectedChannel by remember { mutableStateOf(initial?.channelId) }
    var selectedPriority by remember { mutableStateOf(original?.priority ?: Priority.IMPORTANT) }
    var seenChannels by remember { mutableStateOf<List<String>>(emptyList()) }
    var appQuery by remember { mutableStateOf("") }
    var isDuplicate by remember { mutableStateOf(false) }

    LaunchedEffect(selectedPackage) {
        val packageName = selectedPackage
        seenChannels = if (packageName != null) viewModel.channelsFor(packageName) else emptyList()
    }

    LaunchedEffect(selectedPackage, selectedChannel) {
        val packageName = selectedPackage
        val channelId = selectedChannel
        isDuplicate = if (packageName != null && channelId != null) {
            viewModel.isDuplicate(original, packageName, channelId)
        } else {
            false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                text = if (original != null) stringResource(R.string.rule_form_title_edit) else stringResource(R.string.rule_form_title_new),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 12.dp),
            )

            Text(stringResource(R.string.label_naming), style = MaterialTheme.typography.labelLarge)
            val currentPackage = selectedPackage
            if (currentPackage == null) {
                AppPicker(
                    apps = availableApps,
                    query = appQuery,
                    onQueryChange = { appQuery = it },
                    onSelect = { packageName ->
                        selectedPackage = packageName
                        selectedChannel = null
                        appQuery = ""
                    },
                )
            } else {
                SelectedRow(
                    label = AppIconCache.peekLabel(currentPackage) ?: currentPackage,
                    packageName = currentPackage,
                    onChangeClick = {
                        selectedPackage = null
                        selectedChannel = null
                    },
                )
            }

            if (currentPackage != null) {
                Text(stringResource(R.string.label_channel), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp))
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
                        TextButton(onClick = { selectedChannel = null }) { Text(stringResource(R.string.action_change)) }
                    }
                }
            }

            Text(stringResource(R.string.label_priority), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 16.dp))
            Row(modifier = Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = selectedPriority == Priority.IMPORTANT,
                    onClick = { selectedPriority = Priority.IMPORTANT },
                    label = { Text(stringResource(R.string.tab_important)) },
                )
                FilterChip(
                    selected = selectedPriority == Priority.LOW,
                    onClick = { selectedPriority = Priority.LOW },
                    label = { Text(stringResource(R.string.tab_low)) },
                )
            }

            if (isDuplicate) {
                Text(
                    text = stringResource(R.string.rule_duplicate_error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }

            Button(
                onClick = { onSave(selectedPackage!!, selectedChannel!!, selectedPriority) },
                enabled = selectedPackage != null && selectedChannel != null && !isDuplicate,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 16.dp),
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    }
}

@Composable
private fun SelectedRow(label: String, packageName: String, onChangeClick: () -> Unit) {
    val context = LocalContext.current
    var iconBitmap by remember(packageName) { mutableStateOf(AppIconCache.peekIcon(packageName)) }
    var resolvedLabel by remember(packageName) { mutableStateOf(label) }
    LaunchedEffect(packageName) {
        iconBitmap = AppIconCache.icon(context, packageName)
        resolvedLabel = AppIconCache.label(context, packageName)
    }
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(24.dp)) {
            val icon = iconBitmap
            if (icon != null) {
                Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(24.dp))
            } else {
                Icon(Icons.Filled.Apps, contentDescription = null, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(resolvedLabel, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onChangeClick) { Text(stringResource(R.string.action_change)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppPicker(
    apps: List<String>,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelect: (String) -> Unit,
) {
    val filteredApps = remember(apps, query) {
        if (query.isBlank()) {
            apps
        } else {
            apps.filter { (AppIconCache.peekLabel(it) ?: it).contains(query, ignoreCase = true) }
        }
    }
    val searchInteractionSource = remember { MutableInteractionSource() }
    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier.fillMaxWidth().height(40.dp).padding(top = 4.dp),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = LocalContentColor.current),
        singleLine = true,
        interactionSource = searchInteractionSource,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { innerTextField ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = query,
                innerTextField = innerTextField,
                enabled = true,
                singleLine = true,
                visualTransformation = VisualTransformation.None,
                interactionSource = searchInteractionSource,
                placeholder = { Text(stringResource(R.string.search_app_placeholder), style = MaterialTheme.typography.bodyLarge) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.cd_clear_search), modifier = Modifier.size(18.dp))
                        }
                    }
                },
                contentPadding = OutlinedTextFieldDefaults.contentPadding(top = 0.dp, bottom = 0.dp),
                container = {
                    OutlinedTextFieldDefaults.Container(
                        enabled = true,
                        isError = false,
                        interactionSource = searchInteractionSource,
                        colors = OutlinedTextFieldDefaults.colors(),
                    )
                },
            )
        },
    )
    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).padding(vertical = 8.dp)) {
        items(filteredApps, key = { it }) { packageName ->
            SelectableAppRow(packageName = packageName, onClick = { onSelect(packageName) })
        }
        if (filteredApps.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.nothing_found),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalContentColor.current,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
    }
}

@Composable
private fun SelectableAppRow(packageName: String, onClick: () -> Unit) {
    val context = LocalContext.current
    var iconBitmap by remember(packageName) { mutableStateOf(AppIconCache.peekIcon(packageName)) }
    var label by remember(packageName) { mutableStateOf(AppIconCache.peekLabel(packageName) ?: packageName) }
    LaunchedEffect(packageName) {
        iconBitmap = AppIconCache.icon(context, packageName)
        label = AppIconCache.label(context, packageName)
    }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(24.dp)) {
            val icon = iconBitmap
            if (icon != null) {
                Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(24.dp))
            } else {
                Icon(Icons.Filled.Apps, contentDescription = null, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ChannelPicker(channels: List<String>, onSelect: (String) -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).padding(vertical = 8.dp)) {
        item(key = "all") {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(AppRuleEntity.ALL_CHANNELS_ID) }.padding(vertical = 12.dp),
            ) {
                Text(stringResource(R.string.all_channels), style = MaterialTheme.typography.bodyLarge)
            }
        }
        items(channels, key = { it }) { channelId ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onSelect(channelId) }.padding(vertical = 12.dp),
            ) {
                Text(channelId, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
