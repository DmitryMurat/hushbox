package com.hushbox.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import kotlinx.coroutines.launch

/** Горизонтальный отступ панели фильтра — общий с [ProcessingIndicatorTopBarAction], чтобы центр
 * индикатора обработки в TopAppBar совпадал с центром кнопки фильтра по приложению. */
internal val NotificationFilterBarHorizontalPadding = 12.dp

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
    searchPlaceholder: String = stringResource(R.string.search_by_text_placeholder),
) {
    var checkedPackage by remember { mutableStateOf<String?>(selectedPackage) }
    var appMenuExpanded by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NotificationFilterBarHorizontalPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchTextField(
            query = query,
            onQueryChange = onQueryChange,
            placeholder = searchPlaceholder,
            modifier = Modifier.weight(1f).height(40.dp),
        )
        IconButton(
            onClick = {
                // Иначе клавиатура остаётся открытой поверх шторки фильтра.
                focusManager.clearFocus()
                appMenuExpanded = true
            },
        ) {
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
            val filteredApps = rememberFilteredSortedApps(availableApps, appSearchQuery)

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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        // Высота строки поиска фиксирована: IconButton сброса (48dp) иначе
                        // появляется только при выбранном приложении и поднимает всю строку.
                        modifier = Modifier.height(48.dp),
                    ) {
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
                    // fixedHeight — чтобы при вводе поискового запроса шторка не сжималась
                    // вместе с отфильтрованным списком (то же на вкладках «Уведомления» и «Веса»).
                    AppRowsList(filteredApps, maxHeight = 420.dp, fixedHeight = true) { packageName, itemModifier ->
                        AppFilterRow(
                            packageName = packageName,
                            checked = checkedPackage == packageName,
                            onClick = {
                                checkedPackage = packageName
                                onPackageSelected(packageName)
                                closeSheet()
                            },
                            modifier = itemModifier,
                        )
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
    packageName: String,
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
            AppIconImage(icon = iconBitmap, size = 24.dp)
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(resolvedLabel, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (checked) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}
