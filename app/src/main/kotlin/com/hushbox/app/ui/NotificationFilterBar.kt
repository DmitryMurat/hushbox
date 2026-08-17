package com.hushbox.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FilterListOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import kotlinx.coroutines.launch

/**
 * Панель фильтра по тексту и приложению — изначально с экрана «История оповещений»
 * ([HistoryScreen]), вынесена сюда, чтобы переиспользовать на экране отладки
 * ([DebugScreen]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotificationFilterBar(
    query: String,
    onQueryChange: (String) -> Unit,
    availableApps: List<String>,
    selectedPackage: String?,
    onPackageSelected: (String?) -> Unit,
) {
    var checkedPackage by remember { mutableStateOf<String?>(selectedPackage) }
    var appMenuExpanded by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current
    val resolvedLabels = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(availableApps) {
        availableApps.forEach { packageName ->
            if (!resolvedLabels.containsKey(packageName)) {
                resolvedLabels[packageName] = AppIconCache.label(context, packageName)
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchTextField(
            query = query,
            onQueryChange = onQueryChange,
            placeholder = stringResource(R.string.search_by_text_placeholder),
            modifier = Modifier.weight(1f).height(40.dp),
        )
        IconButton(onClick = { appMenuExpanded = true }) {
            Icon(
                Icons.Filled.FilterList,
                contentDescription = stringResource(R.string.cd_filter_by_app),
                tint = if (selectedPackage != null) MaterialTheme.colorScheme.primary else LocalContentColor.current,
            )
        }
        if (appMenuExpanded) {
            // skipPartiallyExpanded — иначе перетаскивание списка приложений периодически
            // распознаётся как жест изменения размера самой шторки, а не скролл LazyColumn.
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            var appSearchQuery by remember { mutableStateOf("") }
            val filteredApps = remember(availableApps, appSearchQuery, resolvedLabels.toMap()) {
                fun label(packageName: String) = resolvedLabels[packageName] ?: AppIconCache.peekLabel(packageName) ?: packageName
                val apps = if (appSearchQuery.isBlank()) {
                    availableApps
                } else {
                    availableApps.filter { label(it).contains(appSearchQuery, ignoreCase = true) }
                }
                apps.sortedBy { label(it) }
            }

            fun closeSheet() {
                coroutineScope.launch { sheetState.hide() }.invokeOnCompletion {
                    if (!sheetState.isVisible) appMenuExpanded = false
                }
            }

            ModalBottomSheet(onDismissRequest = { appMenuExpanded = false }, sheetState = sheetState) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Text(
                        stringResource(R.string.cd_filter_by_app),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SearchTextField(
                            query = appSearchQuery,
                            onQueryChange = { appSearchQuery = it },
                            placeholder = stringResource(R.string.search_app_placeholder),
                            modifier = Modifier.weight(1f).height(40.dp),
                        )
                        if (selectedPackage != null) {
                            IconButton(
                                onClick = {
                                    checkedPackage = null
                                    onPackageSelected(null)
                                    closeSheet()
                                },
                            ) {
                                Icon(Icons.Filled.FilterListOff, contentDescription = stringResource(R.string.cd_reset_filter))
                            }
                        }
                    }
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(vertical = 8.dp)) {
                        items(filteredApps, key = { it }) { packageName ->
                            AppFilterRow(
                                packageName = packageName,
                                checked = checkedPackage == packageName,
                                onClick = {
                                    checkedPackage = packageName
                                    onPackageSelected(packageName)
                                    closeSheet()
                                },
                                modifier = Modifier.animateItem(),
                            )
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
            }
        }
    }
}

/** Строка выбора приложения в шторке фильтра [NotificationFilterBar]: иконка и лейбл
 * подгружаются асинхронно из [AppIconCache], пока показывается кэшированное значение (если есть). */
@Composable
private fun AppFilterRow(
    packageName: String?,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val (iconBitmap, resolvedLabel) = rememberAppIcon(packageName)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(24.dp)) {
            if (packageName != null) {
                AppIconImage(icon = iconBitmap, size = 24.dp)
            }
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(resolvedLabel, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (checked) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}
