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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hushbox.app.R

@Composable
fun AppPicker(
    apps: List<String>,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelect: (String) -> Unit,
    selectedPackage: String? = null,
) {
    val filteredApps = rememberFilteredSortedApps(apps, query)
    val listState = rememberLazyListState()
    // Список должен открываться с верха (первые по алфавиту приложения) для нового правила, а при
    // редактировании — с уже выбранным приложением примерно посередине видимой области (7 строк,
    // значит целевая строка — 4-я сверху, т.е. индекс на 3 меньше). Ключим на filteredApps, а не на
    // apps/selectedPackage — сортировка временно "плывёт" по мере догрузки лейблов (см. комментарий
    // в rememberFilteredSortedApps), и без этого LazyColumn пытается сохранить прежнюю проскроленную
    // позицию по ключу, из-за чего после досортировки на экране оказывается случайный кусок списка
    // вместо действительно верхних/центрированных строк.
    LaunchedEffect(filteredApps) {
        if (filteredApps.isEmpty()) return@LaunchedEffect
        val targetIndex = selectedPackage?.let { filteredApps.indexOf(it) }?.takeIf { it >= 0 }
        listState.scrollToItem((targetIndex?.minus(3) ?: 0).coerceAtLeast(0))
    }
    // Поле поиска: 40dp сама высота + 4dp верхний отступ.
    val searchFieldHeight = 44.dp
    // 348dp = 356dp - 8dp: после обнуления нижнего паддинга у самого списка (см. AppRowsList) высота,
    // доступная под 7 строк, выросла на те же 8dp — компенсируем ещё раз, чтобы по-прежнему влезало
    // ровно 7 полных строк, а не 7 с хвостиком 8-й.
    val appRowsMaxHeight = 348.dp
    // Ограничение стоит не только на самом списке, но и на всём объекте, который целиком уходит в
    // content диалога (поиск+список) — иначе высота content'а нигде явно не зафиксирована и зависит
    // только от суммы естественных размеров детей Column.
    Column(modifier = Modifier.heightIn(max = searchFieldHeight + appRowsMaxHeight)) {
        SearchTextField(
            query = query,
            onQueryChange = onQueryChange,
            placeholder = stringResource(R.string.search_app_placeholder),
            modifier = Modifier.fillMaxWidth().height(40.dp).padding(top = 4.dp),
        )
        AppRowsList(filteredApps, maxHeight = appRowsMaxHeight, state = listState) { packageName, itemModifier ->
            SelectableAppRow(
                packageName = packageName,
                selected = packageName == selectedPackage,
                onClick = { onSelect(packageName) },
                modifier = itemModifier,
            )
        }
    }
}

/** Подгружает лейблы приложений через [AppIconCache], фильтрует по [query] и сортирует по лейблу. */
@Composable
internal fun rememberFilteredSortedApps(apps: List<String>, query: String): List<String> {
    val context = LocalContext.current
    val resolvedLabels = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(apps) {
        val missing = apps.filterNot { resolvedLabels.containsKey(it) }
        if (missing.isNotEmpty()) {
            // Одна запись в конце (а не по одной на каждый пакет) — иначе список пересортировывается
            // по мере догрузки каждого отдельного лейбла, и видимая область "плывёт" несколько раз
            // подряд, пока не долетит последний лейбл.
            val resolved = mutableMapOf<String, String>()
            missing.forEach { packageName -> resolved[packageName] = AppIconCache.label(context, packageName) }
            resolvedLabels.putAll(resolved)
        }
    }
    return remember(apps, query, resolvedLabels.toMap()) {
        // Лейблы фиксируются в снэпшоте один раз и дальше читаются только из него: AppIconCache.labels —
        // ConcurrentHashMap, дозаполняемый фоновой корутиной на Dispatchers.IO, а sortedBy вызывает
        // селектор заново на каждое сравнение внутри TimSort — если между двумя вызовами для одного и
        // того же пакета фон успевает записать новый лейбл, компаратор становится неконсистентным и
        // TimSort падает с "Comparison method violates its general contract!".
        val labelSnapshot = apps.associateWith { packageName ->
            resolvedLabels[packageName] ?: AppIconCache.peekLabel(packageName) ?: packageName
        }
        val filtered = if (query.isBlank()) {
            apps
        } else {
            apps.filter { labelSnapshot.getValue(it).contains(query, ignoreCase = true) }
        }
        filtered.sortedBy { labelSnapshot.getValue(it) }
    }
}

/** LazyColumn со строками приложений и пустым состоянием; рендер строки задаёт вызывающий код.
 *  [fixedHeight] — держать ровно [maxHeight] даже при коротком/пустом списке (шторка фильтра
 *  приложений): иначе при вводе поискового запроса высота шторки прыгает. В диалоге выбора
 *  приложения ([AppPicker]) оставляем `heightIn(max)`, чтобы на тесном экране не выталкивать кнопки. */
@Composable
internal fun AppRowsList(
    apps: List<String>,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    fixedHeight: Boolean = false,
    rowContent: @Composable (packageName: String, itemModifier: Modifier) -> Unit,
) {
    val heightModifier = if (fixedHeight) {
        Modifier.height(maxHeight)
    } else {
        // heightIn(max=...), а не фиксированный height() — иначе на тесном экране (в т.ч. виртуальном
        // экране Robolectric в тестах) список выталкивает кнопки диалога за пределы окна, вместо того
        // чтобы просто скроллиться внутри доступного места.
        Modifier.heightIn(max = maxHeight)
    }
    // Без нижнего отступа — иначе он складывается с DIALOG_BOTTOM_GAP из AppDialog, и итоговый
    // зазор до кнопок получается заметно больше, чем в остальных диалогах приложения.
    LazyColumn(state = state, modifier = modifier.fillMaxWidth().then(heightModifier).padding(top = 8.dp)) {
        items(apps, key = { it }) { packageName ->
            rowContent(packageName, Modifier.animateItem())
        }
        if (apps.isEmpty()) {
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
private fun SelectableAppRow(packageName: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val (iconBitmap, label) = rememberAppIcon(packageName)
    Row(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(24.dp)) {
            AppIconImage(icon = iconBitmap, size = 24.dp)
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}
