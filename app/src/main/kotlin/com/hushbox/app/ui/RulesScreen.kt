package com.hushbox.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.hushbox.app.R
import com.hushbox.app.data.local.AppRuleEntity
import kotlinx.coroutines.flow.StateFlow

/** Приложение+канал(+текстовое условие), с которых нужно предзаполнить форму — используется при
 * редактировании существующего правила (см. [RuleFormSheet]). */
data class RulePrefill(val packageName: String, val channelId: String, val textPattern: String? = null, val isNegated: Boolean = false)

/** Минимум, нужный для отрисовки строки правила в списке — не зависит от того, из белого или
 * чёрного списка пришла запись (см. [AppRuleEntity]/[com.hushbox.app.data.local.RuleKind]). */
private data class RuleUiItem(val packageName: String, val channelId: String, val enabled: Boolean, val textPattern: String? = null, val isNegated: Boolean = false)

/**
 * Экран «Правила» (Screen.RULES в [MainScreen]): две вкладки-зеркала друг друга — «Белый
 * список» (allowlist-правила «показывать всегда») и «Чёрный список» (правила «скрывать всегда») —
 * см. [AppRuleEntity]/[com.hushbox.app.data.local.RuleKind]. Применение — в
 * [com.hushbox.app.notification.NotificationClassifier] и [com.hushbox.app.notification.NotificationIngestionUseCase].
 */
@Composable
fun RulesScreen(modifier: Modifier = Modifier, snackbarHostState: SnackbarHostState = remember { SnackbarHostState() }) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    Column(modifier = modifier.fillMaxSize()) {
        SecondaryTabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text(stringResource(R.string.tab_allowlist)) },
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text(stringResource(R.string.tab_blocklist)) },
            )
        }
        when (selectedTab) {
            0 -> AllowlistTab(modifier = Modifier.weight(1f), snackbarHostState = snackbarHostState)
            else -> BlocklistTab(modifier = Modifier.weight(1f), snackbarHostState = snackbarHostState)
        }
    }
}

@Composable
private fun AllowlistTab(
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState,
    viewModel: RulesViewModel = hiltViewModel(),
) {
    RuleTab(
        modifier = modifier,
        snackbarHostState = snackbarHostState,
        rules = viewModel.rules,
        availableApps = viewModel.availableApps,
        channelsFor = { packageName -> viewModel.channelsFor(packageName) },
        isDuplicate = { target, packageName, channelId, textPattern, isNegated -> viewModel.isDuplicate(target, packageName, channelId, textPattern, isNegated) },
        isCriticalPackage = null,
        onDelete = { rule -> viewModel.delete(rule) },
        onRestore = { rule -> viewModel.restore(rule) },
        onToggleEnabled = { rule -> viewModel.setEnabled(rule, !rule.enabled) },
        onSave = { target, packageName, channelId, textPattern, isNegated -> viewModel.save(target, packageName, channelId, textPattern, isNegated) },
    )
}

@Composable
private fun BlocklistTab(
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState,
    viewModel: BlacklistRulesViewModel = hiltViewModel(),
) {
    RuleTab(
        modifier = modifier,
        snackbarHostState = snackbarHostState,
        rules = viewModel.rules,
        availableApps = viewModel.availableApps,
        channelsFor = { packageName -> viewModel.channelsFor(packageName) },
        isDuplicate = { target, packageName, channelId, textPattern, isNegated -> viewModel.isDuplicate(target, packageName, channelId, textPattern, isNegated) },
        isCriticalPackage = { packageName -> viewModel.isCriticalPackage(packageName) },
        onDelete = { rule -> viewModel.delete(rule) },
        onRestore = { rule -> viewModel.restore(rule) },
        onToggleEnabled = { rule -> viewModel.setEnabled(rule, !rule.enabled) },
        onSave = { target, packageName, channelId, textPattern, isNegated -> viewModel.save(target, packageName, channelId, textPattern, isNegated) },
    )
}

/** Общее тело вкладки «Белый список»/«Чёрный список» — обе теперь работают с одним и тем же
 * [AppRuleEntity] (различие kind скрыто во ViewModel), поэтому список/форма/удаление-с-отменой не
 * дублируются. [isCriticalPackage] передаётся в [RuleFormSheet] только на вкладке «Чёрный список»
 * (`null` на «Белом» — там правило не может ничего скрыть, поэтому предупреждать не о чем). */
@Composable
private fun RuleTab(
    rules: StateFlow<LoadState<List<AppRuleEntity>>>,
    availableApps: StateFlow<List<String>>,
    channelsFor: suspend (String) -> List<String>,
    isDuplicate: suspend (AppRuleEntity?, String, String, String?, Boolean) -> Boolean,
    isCriticalPackage: (suspend (String) -> Boolean)?,
    onDelete: (AppRuleEntity) -> Unit,
    onRestore: (AppRuleEntity) -> Unit,
    onToggleEnabled: (AppRuleEntity) -> Unit,
    onSave: (AppRuleEntity?, String, String, String?, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState,
) {
    val rulesState by rules.collectAsState()
    val availableAppsState by availableApps.collectAsState()
    val sortedRules = sortedByAppAndChannel(rulesState.valueOrNull().orEmpty()) { it.packageName to it.channelId }

    var formTarget by remember { mutableStateOf<AppRuleEntity?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var formInitial by remember { mutableStateOf<RulePrefill?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val undoLabel = stringResource(R.string.action_undo)
    val ruleDeletedMessage = stringResource(R.string.msg_rule_deleted)

    RuleListScaffold(
        modifier = modifier,
        phase = rulePhase(rulesState, sortedRules),
        items = sortedRules,
        keyOf = { it.id },
        toUiItem = { RuleUiItem(it.packageName, it.channelId, it.enabled, it.textPattern, it.isNegated) },
        onAdd = { formTarget = null; formInitial = null; showForm = true },
        onEdit = { rule -> formTarget = rule; formInitial = RulePrefill(rule.packageName, rule.channelId, rule.textPattern, rule.isNegated); showForm = true },
        onDeleteRequest = { rule ->
            onDelete(rule)
            scope.showUndoSnackbar(snackbarHostState, context, ruleDeletedMessage, undoLabel) { onRestore(rule) }
        },
        onToggleEnabled = onToggleEnabled,
    )

    if (showForm) {
        RuleFormSheet(
            isEditing = formTarget != null,
            availableApps = availableAppsState,
            initial = formInitial,
            channelsFor = channelsFor,
            isDuplicate = { packageName, channelId, textPattern, isNegated -> isDuplicate(formTarget, packageName, channelId, textPattern, isNegated) },
            isCriticalPackage = isCriticalPackage ?: { false },
            onDismiss = { showForm = false },
            onSave = { packageName, channelId, textPattern, isNegated ->
                onSave(formTarget, packageName, channelId, textPattern, isNegated)
                showForm = false
            },
        )
    }
}

private fun <T> rulePhase(rulesState: LoadState<List<T>>, sortedRules: List<T>): String = when {
    rulesState is LoadState.Loading -> "loading"
    sortedRules.isEmpty() -> "empty"
    else -> "data"
}

/** Сортировка по названию приложения (сначала) и канала (потом) — оба резолвятся асинхронно через
 * AppIconCache, поэтому список пересчитывается ещё раз, когда лейблы подгрузятся. */
@Composable
private fun <T> sortedByAppAndChannel(rules: List<T>, key: (T) -> Pair<String, String>): List<T> {
    val context = LocalContext.current
    var labelsVersion by remember { mutableIntStateOf(0) }
    LaunchedEffect(rules) {
        rules.map { key(it).first }.distinct().forEach { packageName ->
            if (AppIconCache.peekLabel(packageName) == null) {
                AppIconCache.label(context, packageName)
            }
        }
        labelsVersion++
    }
    val allChannelsLabel = stringResource(R.string.all_channels)
    return remember(rules, labelsVersion) {
        rules.sortedWith(
            compareBy<T, String>(String.CASE_INSENSITIVE_ORDER) { AppIconCache.peekLabel(key(it).first) ?: key(it).first }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { channelSortKey(key(it).second, allChannelsLabel) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> RuleListScaffold(
    phase: String,
    items: List<T>,
    keyOf: (T) -> Any,
    toUiItem: (T) -> RuleUiItem,
    onAdd: () -> Unit,
    onEdit: (T) -> Unit,
    onDeleteRequest: (T) -> Unit,
    onToggleEnabled: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.cd_add_rule))
            }
        },
    ) { paddingValues ->
        Crossfade(targetState = phase, label = "rules_empty_state") { currentPhase ->
            when (currentPhase) {
                "loading" -> Box(modifier = Modifier.padding(paddingValues).fillMaxSize())
                "empty" -> Box(modifier = Modifier.padding(paddingValues).fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(text = stringResource(R.string.rules_empty), icon = Icons.Filled.Checklist)
                }
                else -> LazyColumn(
                    modifier = Modifier.padding(paddingValues).fillMaxSize(),
                    contentPadding = PaddingValues(all = 8.dp),
                ) {
                    items(items, key = keyOf) { rule ->
                        val ui = toUiItem(rule)
                        RuleRow(
                            item = ui,
                            modifier = Modifier.animateItem(),
                            onEdit = { onEdit(rule) },
                            onDelete = { onDeleteRequest(rule) },
                            onToggleEnabled = { onToggleEnabled(rule) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleRow(
    item: RuleUiItem,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (iconBitmap, appLabel) = rememberAppIcon(item.packageName)
    val channelLabel = channelDisplayLabel(item.channelId)
    var showMenu by remember { mutableStateOf(false) }

    Card(modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Circle,
                    contentDescription = if (item.enabled) stringResource(R.string.cd_rule_enabled) else stringResource(R.string.cd_rule_disabled),
                    tint = if (item.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(12.dp).clickable(onClick = onToggleEnabled),
                )
                Box(modifier = Modifier.padding(start = 12.dp).size(32.dp)) {
                    AppIconImage(icon = iconBitmap, size = 32.dp)
                }
            }
            Column(
                modifier = Modifier.padding(start = 12.dp).weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    appLabel,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        lineHeightStyle = LineHeightStyle(alignment = LineHeightStyle.Alignment.Proportional, trim = LineHeightStyle.Trim.Both),
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(channelLabel, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!item.textPattern.isNullOrBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (item.isNegated) {
                            Icon(
                                Icons.Filled.Block,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                        Text(
                            stringResource(
                                if (item.isNegated) R.string.rule_row_text_pattern_negated_prefix else R.string.rule_row_text_pattern_prefix,
                                item.textPattern,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .offset(x = NotificationCardMenuEndOffset),
                contentAlignment = Alignment.Center,
            ) {
                IconButton(onClick = { showMenu = true }, modifier = Modifier.size(40.dp)) {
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
                        text = { Text(if (item.enabled) stringResource(R.string.action_disable_rule) else stringResource(R.string.action_enable_rule)) },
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
internal fun channelDisplayLabel(channelId: String): String =
    if (channelId.isEmpty()) stringResource(R.string.all_channels) else channelId

private fun channelSortKey(channelId: String, allChannelsLabel: String): String =
    if (channelId.isEmpty()) allChannelsLabel else channelId
