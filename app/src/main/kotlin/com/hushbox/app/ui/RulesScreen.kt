package com.hushbox.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HourglassEmpty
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.HourglassEmpty,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.rules_empty),
                            modifier = Modifier.padding(top = 12.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                        )
                    }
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
            onSave = { packageName, channelId ->
                viewModel.save(formTarget, packageName, channelId)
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
internal fun channelDisplayLabel(channelId: String): String =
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
