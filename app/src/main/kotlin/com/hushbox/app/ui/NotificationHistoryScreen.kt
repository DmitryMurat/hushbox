package com.hushbox.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FilterListOff
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.paging.compose.collectAsLazyPagingItems
import com.hushbox.app.R
import kotlinx.coroutines.launch

/**
 * Полный список уведомлений (все приоритеты, включая прочитанные) с фильтром по приложению
 * и поиском по тексту — в отличие от вкладок MainScreen, не ограничен одним приоритетом.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationHistoryScreen(
    modifier: Modifier = Modifier,
    viewModel: NotificationListViewModel = hiltViewModel(),
    onCreateRule: (NotificationListItem) -> Unit = {},
) {
    val pagedItems = viewModel.historyItems.collectAsLazyPagingItems()
    val distinctPackages by viewModel.availableHistoryPackages.collectAsState()
    var query by remember { mutableStateOf("") }
    var selectedPackage by remember { mutableStateOf<String?>(null) }
    var checkedPackage by remember { mutableStateOf<String?>(null) }
    var appMenuExpanded by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    // Список приложений для фильтра — все пакеты, когда-либо попавшие в историю (из БД, не из
    // текущей страницы), отсортированные по названию; лейблы могут ещё не быть в кэше при первом
    // отображении, тогда сортируются по packageName до подгрузки.
    val availableApps = remember(distinctPackages) {
        distinctPackages.sortedBy { AppIconCache.peekLabel(it) ?: it }
    }

    LaunchedEffect(query) { viewModel.setHistoryQuery(query) }
    LaunchedEffect(selectedPackage) { viewModel.setHistoryPackage(selectedPackage) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val searchInteractionSource = remember { MutableInteractionSource() }
            BasicTextField(
                value = query,
                onValueChange = { newValue ->
                    if (newValue.isEmpty() && query.isNotEmpty()) {
                        coroutineScope.launch { listState.scrollToItem(0) }
                    }
                    query = newValue
                },
                modifier = Modifier.weight(1f).height(40.dp),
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
                        placeholder = { Text(stringResource(R.string.search_by_text_placeholder), style = MaterialTheme.typography.bodyLarge) },
                        leadingIcon = {
                            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        query = ""
                                        coroutineScope.launch { listState.scrollToItem(0) }
                                    },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        Icons.Filled.Clear,
                                        contentDescription = stringResource(R.string.cd_clear_search),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        },
                        contentPadding = OutlinedTextFieldDefaults.contentPadding(top = 0.dp, bottom = 0.dp),
                        container = {
                            OutlinedTextFieldDefaults.ContainerBox(
                                enabled = true,
                                isError = false,
                                interactionSource = searchInteractionSource,
                                colors = OutlinedTextFieldDefaults.colors(),
                            )
                        },
                    )
                },
            )
            IconButton(onClick = { appMenuExpanded = true }) {
                Icon(
                    Icons.Filled.FilterList,
                    contentDescription = stringResource(R.string.cd_filter_by_app),
                    tint = if (selectedPackage != null) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                )
            }
            if (appMenuExpanded) {
                val sheetState = rememberModalBottomSheetState()
                var appSearchQuery by remember { mutableStateOf("") }
                val filteredApps = remember(availableApps, appSearchQuery) {
                    if (appSearchQuery.isBlank()) {
                        availableApps
                    } else {
                        availableApps.filter { (AppIconCache.peekLabel(it) ?: it).contains(appSearchQuery, ignoreCase = true) }
                    }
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
                            val appSearchInteractionSource = remember { MutableInteractionSource() }
                            BasicTextField(
                                value = appSearchQuery,
                                onValueChange = { appSearchQuery = it },
                                modifier = Modifier.weight(1f).height(40.dp),
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = LocalContentColor.current),
                                singleLine = true,
                                interactionSource = appSearchInteractionSource,
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                decorationBox = { innerTextField ->
                                    OutlinedTextFieldDefaults.DecorationBox(
                                        value = appSearchQuery,
                                        innerTextField = innerTextField,
                                        enabled = true,
                                        singleLine = true,
                                        visualTransformation = VisualTransformation.None,
                                        interactionSource = appSearchInteractionSource,
                                        placeholder = { Text(stringResource(R.string.search_app_placeholder), style = MaterialTheme.typography.bodyLarge) },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                        },
                                        trailingIcon = {
                                            if (appSearchQuery.isNotEmpty()) {
                                                IconButton(
                                                    onClick = { appSearchQuery = "" },
                                                    modifier = Modifier.size(32.dp),
                                                ) {
                                                    Icon(
                                                        Icons.Filled.Clear,
                                                        contentDescription = stringResource(R.string.cd_clear_search),
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                }
                                            }
                                        },
                                        contentPadding = OutlinedTextFieldDefaults.contentPadding(top = 0.dp, bottom = 0.dp),
                                        container = {
                                            OutlinedTextFieldDefaults.ContainerBox(
                                                enabled = true,
                                                isError = false,
                                                interactionSource = appSearchInteractionSource,
                                                colors = OutlinedTextFieldDefaults.colors(),
                                            )
                                        },
                                    )
                                },
                            )
                            if (selectedPackage != null) {
                                IconButton(
                                    onClick = {
                                        checkedPackage = null
                                        selectedPackage = null
                                        coroutineScope.launch { listState.scrollToItem(0) }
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
                                    label = AppIconCache.peekLabel(packageName) ?: packageName,
                                    packageName = packageName,
                                    checked = checkedPackage == packageName,
                                    onClick = {
                                        checkedPackage = packageName
                                        selectedPackage = packageName
                                        closeSheet()
                                    },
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

        NotificationCardPagingList(
            items = pagedItems,
            emptyStateText = if (query.isBlank() && selectedPackage == null) {
                stringResource(R.string.history_empty)
            } else {
                stringResource(R.string.nothing_found)
            },
            listState = listState,
            onCardClick = { viewModel.markRead(it) },
            onReclassify = { item, priority -> viewModel.correctPriority(item, priority) },
            onRevert = { viewModel.revertCorrection(it) },
            onDelete = { viewModel.delete(it) },
            onCreateRule = onCreateRule,
        )
    }
}

/** Строка выбора приложения в шторке фильтра [NotificationHistoryScreen]: иконка и лейбл
 * подгружаются асинхронно из [AppIconCache], пока показывается кэшированное значение (если есть). */
@Composable
private fun AppFilterRow(
    label: String,
    packageName: String?,
    checked: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    var iconBitmap by remember(packageName) { mutableStateOf(packageName?.let(AppIconCache::peekIcon)) }
    var resolvedLabel by remember(packageName) { mutableStateOf(label) }
    if (packageName != null) {
        LaunchedEffect(packageName) {
            iconBitmap = AppIconCache.icon(context, packageName)
            resolvedLabel = AppIconCache.label(context, packageName)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(24.dp)) {
            val icon = iconBitmap
            when {
                icon != null -> Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(24.dp))
                packageName != null -> Icon(Icons.Filled.Apps, contentDescription = null, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(resolvedLabel, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (checked) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}
