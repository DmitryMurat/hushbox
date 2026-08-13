package com.hushbox.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.hushbox.app.R
import com.hushbox.app.data.local.AppBlacklistRuleEntity
import com.hushbox.app.data.local.AppRuleEntity

/** Приложение+канал(+текстовое условие), с которых нужно предзаполнить форму — используется при
 * редактировании существующего правила (см. [RuleFormSheet]). */
data class RulePrefill(val packageName: String, val channelId: String, val textPattern: String? = null)

/** Минимум, нужный для отрисовки строки правила в списке — не зависит от того, из белого или
 * чёрного списка пришла запись (см. [AppRuleEntity]/[AppBlacklistRuleEntity]). */
private data class RuleUiItem(val packageName: String, val channelId: String, val enabled: Boolean, val textPattern: String? = null)

/**
 * Экран «Правила» (Screen.APP_RULES в [MainScreen]): две вкладки-зеркала друг друга — «Белый
 * список» (allowlist-правила «показывать всегда», см. [AppRuleEntity]) и «Чёрный список»
 * (правила «скрывать всегда», см. [AppBlacklistRuleEntity]). Применение — в
 * [com.hushbox.app.notification.NotificationClassifier] и [com.hushbox.app.notification.NotificationIngestionUseCase].
 */
@Composable
fun RulesScreen(modifier: Modifier = Modifier) {
    var selectedTab by rememberSaveable { mutableStateOf(0) }

    Column(modifier = modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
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
            0 -> AllowlistTab(modifier = Modifier.weight(1f))
            else -> BlocklistTab(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun AllowlistTab(modifier: Modifier = Modifier, viewModel: RulesViewModel = hiltViewModel()) {
    val rulesState by viewModel.rules.collectAsState()
    val availableApps by viewModel.availableApps.collectAsState()
    val sortedRules = sortedByAppAndChannel(rulesState.valueOrNull().orEmpty()) { it.packageName to it.channelId }

    var formTarget by remember { mutableStateOf<AppRuleEntity?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var formInitial by remember { mutableStateOf<RulePrefill?>(null) }
    var deleteDialogFor by remember { mutableStateOf<AppRuleEntity?>(null) }

    RuleListScaffold(
        modifier = modifier,
        phase = rulePhase(rulesState, sortedRules),
        items = sortedRules,
        toUiItem = { RuleUiItem(it.packageName, it.channelId, it.enabled, it.textPattern) },
        onAdd = { formTarget = null; formInitial = null; showForm = true },
        onEdit = { rule -> formTarget = rule; formInitial = RulePrefill(rule.packageName, rule.channelId, rule.textPattern); showForm = true },
        onDeleteRequest = { rule -> deleteDialogFor = rule },
        onToggleEnabled = { rule -> viewModel.setEnabled(rule, !rule.enabled) },
    )

    if (showForm) {
        RuleFormSheet(
            isEditing = formTarget != null,
            availableApps = availableApps,
            initial = formInitial,
            channelsFor = { packageName -> viewModel.channelsFor(packageName) },
            isDuplicate = { packageName, channelId -> viewModel.isDuplicate(formTarget, packageName, channelId) },
            onDismiss = { showForm = false },
            onSave = { packageName, channelId, textPattern ->
                viewModel.save(formTarget, packageName, channelId, textPattern)
                showForm = false
            },
        )
    }

    deleteDialogFor?.let { rule ->
        RuleDeleteDialog(
            onConfirm = { viewModel.delete(rule); deleteDialogFor = null },
            onDismiss = { deleteDialogFor = null },
        )
    }
}

@Composable
private fun BlocklistTab(modifier: Modifier = Modifier, viewModel: BlacklistRulesViewModel = hiltViewModel()) {
    val rulesState by viewModel.rules.collectAsState()
    val availableApps by viewModel.availableApps.collectAsState()
    val sortedRules = sortedByAppAndChannel(rulesState.valueOrNull().orEmpty()) { it.packageName to it.channelId }

    var formTarget by remember { mutableStateOf<AppBlacklistRuleEntity?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var formInitial by remember { mutableStateOf<RulePrefill?>(null) }
    var deleteDialogFor by remember { mutableStateOf<AppBlacklistRuleEntity?>(null) }

    RuleListScaffold(
        modifier = modifier,
        phase = rulePhase(rulesState, sortedRules),
        items = sortedRules,
        toUiItem = { RuleUiItem(it.packageName, it.channelId, it.enabled, it.textPattern) },
        onAdd = { formTarget = null; formInitial = null; showForm = true },
        onEdit = { rule -> formTarget = rule; formInitial = RulePrefill(rule.packageName, rule.channelId, rule.textPattern); showForm = true },
        onDeleteRequest = { rule -> deleteDialogFor = rule },
        onToggleEnabled = { rule -> viewModel.setEnabled(rule, !rule.enabled) },
    )

    if (showForm) {
        RuleFormSheet(
            isEditing = formTarget != null,
            availableApps = availableApps,
            initial = formInitial,
            channelsFor = { packageName -> viewModel.channelsFor(packageName) },
            isDuplicate = { packageName, channelId -> viewModel.isDuplicate(formTarget, packageName, channelId) },
            isCriticalPackage = { packageName -> viewModel.isCriticalPackage(packageName) },
            onDismiss = { showForm = false },
            onSave = { packageName, channelId, textPattern ->
                viewModel.save(formTarget, packageName, channelId, textPattern)
                showForm = false
            },
        )
    }

    deleteDialogFor?.let { rule ->
        RuleDeleteDialog(
            onConfirm = { viewModel.delete(rule); deleteDialogFor = null },
            onDismiss = { deleteDialogFor = null },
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
    var labelsVersion by remember { mutableStateOf(0) }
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
                    items(items, key = { rule -> toUiItem(rule).let { it.packageName to it.channelId } }) { rule ->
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
private fun RuleDeleteDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var animatedIn by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { animatedIn = true }
    val scale by animateFloatAsState(if (animatedIn) 1f else 0.85f, label = "delete_rule_dialog_scale")
    val alpha by animateFloatAsState(if (animatedIn) 1f else 0f, label = "delete_rule_dialog_alpha")
    val contentModifier = Modifier.graphicsLayer(scaleX = scale, scaleY = scale, alpha = alpha)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dialog_delete_rule_title), modifier = contentModifier) },
        text = { Text(stringResource(R.string.dialog_delete_rule_text), modifier = contentModifier) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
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
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Circle,
                contentDescription = if (item.enabled) stringResource(R.string.cd_rule_enabled) else stringResource(R.string.cd_rule_disabled),
                tint = if (item.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(12.dp).clickable(onClick = onToggleEnabled),
            )
            Box(modifier = Modifier.padding(start = 12.dp).size(32.dp)) {
                AppIconImage(icon = iconBitmap, size = 32.dp)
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
                    Text(
                        stringResource(R.string.rule_row_text_pattern_prefix, item.textPattern),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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
