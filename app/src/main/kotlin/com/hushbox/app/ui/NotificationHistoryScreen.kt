package com.hushbox.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.paging.compose.collectAsLazyPagingItems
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
                        placeholder = { Text("Поиск по тексту", style = MaterialTheme.typography.bodyLarge) },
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
                                        contentDescription = "Очистить поиск",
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
            Box {
                IconButton(onClick = { appMenuExpanded = true }) {
                    Icon(
                        Icons.Filled.FilterList,
                        contentDescription = "Фильтр по приложению",
                        tint = if (selectedPackage != null) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                    )
                }
                DropdownMenu(expanded = appMenuExpanded, onDismissRequest = { appMenuExpanded = false }) {
                    if (selectedPackage != null) {
                        DropdownMenuItem(
                            text = { Text("Все приложения") },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Apps,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp).alpha(0f),
                                )
                            },
                            onClick = {
                                appMenuExpanded = false
                                checkedPackage = null
                                selectedPackage = null
                            },
                        )
                        HorizontalDivider()
                    }
                    availableApps.forEach { packageName ->
                        val context = LocalContext.current
                        var iconBitmap by remember(packageName) {
                            mutableStateOf(AppIconCache.peekIcon(packageName))
                        }
                        var label by remember(packageName) {
                            mutableStateOf(AppIconCache.peekLabel(packageName) ?: packageName)
                        }
                        LaunchedEffect(packageName) {
                            iconBitmap = AppIconCache.icon(context, packageName)
                            label = AppIconCache.label(context, packageName)
                        }
                        DropdownMenuItem(
                            text = { Text(label) },
                            leadingIcon = {
                                val icon = iconBitmap
                                if (icon != null) {
                                    Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(24.dp))
                                } else {
                                    Icon(Icons.Filled.Apps, contentDescription = null, modifier = Modifier.size(24.dp))
                                }
                            },
                            trailingIcon = {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.alpha(if (checkedPackage == packageName) 1f else 0f),
                                )
                            },
                            onClick = {
                                appMenuExpanded = false
                                checkedPackage = packageName
                                selectedPackage = packageName
                            },
                        )
                    }
                }
            }
        }

        NotificationCardPagingList(
            items = pagedItems,
            emptyStateText = if (query.isBlank() && selectedPackage == null) {
                "История оповещений пуста"
            } else {
                "Ничего не найдено"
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
