@file:OptIn(ExperimentalFoundationApi::class)

package com.hushbox.app.ui

import android.content.ClipData
import android.text.format.DateFormat
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.hushbox.app.R
import com.hushbox.app.data.local.ClassifierWeightsEntity
import kotlinx.coroutines.launch

@Composable
fun DebugWeightsPane(
    modifier: Modifier = Modifier,
    viewModel: DebugWeightsViewModel = hiltViewModel(),
    snackbarHostState: SnackbarHostState,
) {
    val snapshotState by viewModel.snapshot.collectAsState()
    val query by viewModel.queryText.collectAsState()
    val selectedPackage by viewModel.selectedPackageName.collectAsState()
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val coroutineScope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.debug_weights_copied)

    val snapshot = snapshotState.valueOrNull()
    val rawPairs = snapshot?.pairs.orEmpty()
    val (visiblePairs, availableApps) = rememberInstalledSortedWeights(rawPairs)
    val isLoading = snapshotState is LoadState.Loading

    fun copy(text: String) {
        coroutineScope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("hushbox-debug", text)))
            runTimedSnackbar(snackbarHostState, context, copiedMessage)
        }
    }

    FilterScrollResetEffect(
        listState = listState,
        query = query,
        selectedPackage = selectedPackage,
        itemCount = { visiblePairs.size },
    )

    Box(modifier = modifier.fillMaxSize()) {
        if (isLoading || snapshot == null) {
            Box(modifier = Modifier.fillMaxSize())
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                NotificationFilterBar(
                    query = query,
                    onQueryChange = viewModel::setQuery,
                    availableApps = availableApps,
                    selectedPackage = selectedPackage,
                    onPackageSelected = viewModel::setSelectedPackage,
                    searchPlaceholder = stringResource(R.string.debug_weights_search_placeholder),
                )
                Surface(modifier = Modifier.weight(1f)) {
                    LazyColumn(state = listState, contentPadding = PaddingValues(all = 8.dp)) {
                        item(key = "global") {
                            GlobalWeightsCard(global = snapshot.global)
                        }
                        if (visiblePairs.isEmpty()) {
                            item(key = "empty") {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    EmptyState(
                                        text = stringResource(
                                            if (availableApps.isEmpty() && query.isBlank() && selectedPackage == null) {
                                                R.string.debug_weights_empty
                                            } else {
                                                R.string.nothing_found
                                            },
                                        ),
                                        icon = Icons.Filled.Tune,
                                    )
                                }
                            }
                        } else {
                            items(
                                items = visiblePairs,
                                key = { "${it.packageName}\u0000${it.channelId}" },
                            ) { row ->
                                WeightPairCard(row = row, onCopy = ::copy)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Прячет связки удалённых приложений и сортирует оставшиеся по отображаемому имени
 * (затем по каналу). Пока PackageManager ещё не ответил, строка остаётся видимой —
 * исчезает только после подтверждённого `isInstalled == false`.
 */
@Composable
private fun rememberInstalledSortedWeights(
    pairs: List<DebugWeightPairRow>,
): Pair<List<DebugWeightPairRow>, List<String>> {
    val context = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val installed = remember { mutableStateMapOf<String, Boolean>() }
    val labels = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(pairs) {
        pairs.map { it.packageName }.distinct().forEach { packageName ->
            if (packageName !in installed) {
                installed[packageName] = AppIconCache.isInstalled(context, packageName)
            }
            if (installed[packageName] == true && packageName !in labels) {
                labels[packageName] = AppIconCache.label(context, packageName)
            }
        }
        version++
    }

    return remember(pairs, version) {
        val visible = pairs
            .filter { installed[it.packageName] != false }
            .sortedWith(
                compareBy<DebugWeightPairRow, String>(String.CASE_INSENSITIVE_ORDER) {
                    labels[it.packageName] ?: AppIconCache.peekLabel(it.packageName) ?: it.packageName
                }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.channelId },
            )
        val apps = visible.map { it.packageName }.distinct()
            .sortedWith(
                compareBy(String.CASE_INSENSITIVE_ORDER) {
                    labels[it] ?: AppIconCache.peekLabel(it) ?: it
                },
            )
        visible to apps
    }
}

@Composable
private fun GlobalWeightsCard(global: ClassifierWeightsEntity) {
    val neverLabel = stringResource(R.string.debug_weights_never)
    val updatedAtText = remember(global.updatedAt, neverLabel) { formatUpdatedAt(global.updatedAt, neverLabel) }
    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(text = stringResource(R.string.debug_weights_global_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.debug_weights_updated_at, updatedAtText),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            WeightCoefficients(
                wBias = global.wBias,
                wChannelImportance = global.wChannelImportance,
                wCategoryPrior = global.wCategoryPrior,
                wAffinity = global.wAffinity,
            )
        }
    }
}

@Composable
private fun WeightPairCard(row: DebugWeightPairRow, onCopy: (String) -> Unit) {
    val hasTemplates = row.templates.isNotEmpty()
    var expanded by remember(row.packageName, row.channelId) { mutableStateOf(false) }
    val (iconBitmap, appLabel) = rememberAppIcon(row.packageName)
    val channelLabel = row.channelId.ifEmpty { stringResource(R.string.debug_channel_unknown) }
    val scoreColor = if (row.affinity != null && kotlin.math.abs(row.affinity.score - 0.5) >= 0.25 && row.channelConfidence >= 0.3) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Column(
            modifier = Modifier
                .combinedClickable(
                    onClick = { if (hasTemplates) expanded = !expanded },
                    onLongClick = { onCopy(DebugWeightsViewModel.clipboardKey(row.packageName, row.channelId)) },
                )
                .padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                AppIconImage(icon = iconBitmap, size = 40.dp)
                Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(text = appLabel, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(text = row.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = stringResource(R.string.debug_channel, channelLabel),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasTemplates) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            if (row.affinity != null) {
                Text(
                    text = stringResource(R.string.debug_weights_score, row.affinity.score.formatWeight()),
                    style = MaterialTheme.typography.bodySmall,
                    color = scoreColor,
                )
                Text(
                    text = stringResource(
                        R.string.debug_weights_opens_dismissals,
                        row.affinity.opens.formatWeight(),
                        row.affinity.dismissals.formatWeight(),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = stringResource(
                        R.string.debug_weights_channel_confidence,
                        (row.channelConfidence * 100).toInt(),
                        (row.effectiveChannelConfidence * 100).toInt(),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Text(
                    text = stringResource(R.string.debug_weights_affinity_none),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val pair = row.pairWeights
            if (pair == null || pair.updateCount == 0) {
                Text(
                    text = stringResource(R.string.debug_weights_pair_none),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = stringResource(
                        R.string.debug_weights_pair_updates,
                        pair.updateCount,
                        (row.pairConfidence * 100).toInt(),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                WeightCoefficients(
                    wBias = pair.wBias,
                    wChannelImportance = pair.wChannelImportance,
                    wCategoryPrior = pair.wCategoryPrior,
                    wAffinity = pair.wAffinity,
                )
            }
            if (hasTemplates && expanded) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                row.templates.forEachIndexed { index, template ->
                    if (index > 0) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    }
                    TemplateRow(row = row, template = template, onCopy = onCopy)
                }
            }
        }
    }
}

@Composable
private fun TemplateRow(
    row: DebugWeightPairRow,
    template: DebugWeightTemplateRow,
    onCopy: (String) -> Unit,
) {
    val entity = template.entity
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {},
                onLongClick = {
                    onCopy(DebugWeightsViewModel.clipboardKey(row.packageName, row.channelId, entity.templateId))
                },
            ),
    ) {
        Text(
            text = entity.preview.ifBlank { stringResource(R.string.debug_weights_template_no_preview) },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(R.string.debug_weights_template_id, entity.templateId),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = stringResource(
                R.string.debug_weights_template_stats,
                entity.score.formatWeight(),
                entity.opens.formatWeight(),
                entity.dismissals.formatWeight(),
                (template.confidence * 100).toInt(),
            ),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun WeightCoefficients(
    wBias: Double,
    wChannelImportance: Double,
    wCategoryPrior: Double,
    wAffinity: Double,
) {
    Text(
        text = stringResource(
            R.string.debug_weights_coefs,
            wBias.formatWeight(),
            wChannelImportance.formatWeight(),
            wCategoryPrior.formatWeight(),
            wAffinity.formatWeight(),
        ),
        style = MaterialTheme.typography.bodySmall,
    )
}

private fun formatUpdatedAt(updatedAt: Long, neverLabel: String): String {
    if (updatedAt <= 0L) return neverLabel
    return DateFormat.format("dd.MM.yyyy HH:mm:ss", updatedAt).toString()
}

private fun Double.formatWeight(): String = "%.2f".format(this)
