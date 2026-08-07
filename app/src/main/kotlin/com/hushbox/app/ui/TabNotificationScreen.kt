package com.hushbox.app.ui

import android.content.Intent
import android.provider.Settings
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.hushbox.app.notification.NotificationRedaction
import com.hushbox.app.notification.Priority
import kotlin.math.roundToInt

private fun emptyStateText(showAll: Boolean): String =
    if (showAll) "Уведомлены пока отсутствуют" else "Непрочитанные уведомления отсутствуют"

/**
 * Реальный экран вкладки — в отличие от debug-экрана ([NotificationListScreen], который
 * остаётся отдельно для разработки Фаз 5-6), показывает только отфильтрованные по приоритету
 * уведомления в виде карточек. По умолчанию виден только непрочитанное ([showAll] = false) —
 * полный список, включая прочитанные, открывается переключателем в MainScreen.
 */
@Composable
fun TabNotificationScreen(
    priority: Priority,
    items: List<NotificationListItem>,
    showAll: Boolean,
    modifier: Modifier = Modifier,
    onCardClick: (NotificationListItem) -> Unit = {},
    onReclassify: (item: NotificationListItem, priority: Priority) -> Unit = { _, _ -> },
    onRevert: (item: NotificationListItem) -> Unit = {},
    onDelete: (NotificationListItem) -> Unit = {},
    onCreateRule: (NotificationListItem) -> Unit = {},
) {
    val filtered = items.filter { it.priority == priority && (showAll || !it.notification.isRead) }
    NotificationCardList(
        cards = filtered,
        emptyStateText = emptyStateText(showAll),
        modifier = modifier,
        onCardClick = onCardClick,
        onReclassify = onReclassify,
        onRevert = onRevert,
        onDelete = onDelete,
        onCreateRule = onCreateRule,
    )
}

/**
 * Список карточек уведомлений с диалогами пометки/переклассификации/удаления — общая часть
 * для [TabNotificationScreen] (отфильтровано по вкладке) и [NotificationHistoryScreen]
 * (отфильтровано по приложению/тексту поиска).
 */
@Composable
internal fun NotificationCardList(
    cards: List<NotificationListItem>,
    emptyStateText: String,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    onCardClick: (NotificationListItem) -> Unit = {},
    onReclassify: (item: NotificationListItem, priority: Priority) -> Unit = { _, _ -> },
    onRevert: (item: NotificationListItem) -> Unit = {},
    onDelete: (NotificationListItem) -> Unit = {},
    onCreateRule: (NotificationListItem) -> Unit = {},
) {
    NotificationCardListScaffold(
        isEmpty = cards.isEmpty(),
        emptyStateText = emptyStateText,
        modifier = modifier,
        onDelete = onDelete,
    ) { requestDelete ->
        LazyColumn(state = listState, contentPadding = PaddingValues(all = 8.dp)) {
            items(items = cards, key = { item -> item.notification.id }) { item ->
                NotificationCard(
                    item,
                    onClick = { onCardClick(item) },
                    onReclassifyClick = { target -> onReclassify(item, target) },
                    onRevertClick = { onRevert(item) },
                    onDeleteClick = { requestDelete(item) },
                    onCreateRuleClick = { onCreateRule(item) },
                )
            }
        }
    }
}

/**
 * Постраничная версия [NotificationCardList] для «Истории оповещений» (Фаза 5, P0.2) — история
 * копится бесконечно, поэтому вместо `List<NotificationListItem>` в памяти целиком берёт
 * [LazyPagingItems] из [NotificationListViewModel.historyItems].
 */
@Composable
internal fun NotificationCardPagingList(
    items: LazyPagingItems<NotificationListItem>,
    emptyStateText: String,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    onCardClick: (NotificationListItem) -> Unit = {},
    onReclassify: (item: NotificationListItem, priority: Priority) -> Unit = { _, _ -> },
    onRevert: (item: NotificationListItem) -> Unit = {},
    onDelete: (NotificationListItem) -> Unit = {},
    onCreateRule: (NotificationListItem) -> Unit = {},
) {
    // Пустой список показываем только когда первая загрузка завершилась без ошибок и без данных —
    // иначе на старте (пока идёт первый рефреш) на мгновение мелькает текст "пусто".
    val isEmpty = items.itemCount == 0 && items.loadState.refresh !is LoadState.Loading
    NotificationCardListScaffold(
        isEmpty = isEmpty,
        emptyStateText = emptyStateText,
        modifier = modifier,
        onDelete = onDelete,
    ) { requestDelete ->
        LazyColumn(state = listState, contentPadding = PaddingValues(all = 8.dp)) {
            items(count = items.itemCount, key = items.itemKey { it.notification.id }) { index ->
                val item = items[index] ?: return@items
                NotificationCard(
                    item,
                    onClick = { onCardClick(item) },
                    onReclassifyClick = { target -> onReclassify(item, target) },
                    onRevertClick = { onRevert(item) },
                    onDeleteClick = { requestDelete(item) },
                    onCreateRuleClick = { onCreateRule(item) },
                )
            }
        }
    }
}

/**
 * Общая обёртка (пустое состояние + диалог удаления) для [NotificationCardList] и
 * [NotificationCardPagingList] — единственное отличие двух версий списка в том, откуда
 * берутся элементы (`List` целиком в памяти против [LazyPagingItems]).
 */
@Composable
private fun NotificationCardListScaffold(
    isEmpty: Boolean,
    emptyStateText: String,
    modifier: Modifier,
    onDelete: (NotificationListItem) -> Unit,
    content: @Composable (requestDelete: (NotificationListItem) -> Unit) -> Unit,
) {
    var deleteDialogFor by remember { mutableStateOf<NotificationListItem?>(null) }

    Surface(modifier = modifier.fillMaxSize()) {
        if (isEmpty) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = emptyStateText,
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            content { item -> deleteDialogFor = item }
        }
    }

    deleteDialogFor?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteDialogFor = null },
            title = { Text("Удалить оповещение?") },
            text = { Text("Оповещение будет удалено из списка. Это действие нельзя отменить.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(item)
                        deleteDialogFor = null
                    },
                ) { Text("Удалить") }
            },
            dismissButton = {
                TextButton(onClick = { deleteDialogFor = null }) { Text("Отмена") }
            },
        )
    }
}

@Composable
private fun NotificationCard(
    item: NotificationListItem,
    onClick: () -> Unit,
    onReclassifyClick: (target: Priority) -> Unit,
    onRevertClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onCreateRuleClick: () -> Unit,
) {
    val notification = item.notification
    val context = LocalContext.current
    var iconBitmap by remember(notification.packageName) {
        mutableStateOf(AppIconCache.peekIcon(notification.packageName))
    }
    var appLabel by remember(notification.packageName) {
        mutableStateOf(AppIconCache.peekLabel(notification.packageName) ?: notification.packageName)
    }
    LaunchedEffect(notification.packageName) {
        iconBitmap = AppIconCache.icon(context, notification.packageName)
        appLabel = AppIconCache.label(context, notification.packageName)
    }
    val relativeTime = remember(notification.postedAt) {
        DateUtils.getRelativeTimeSpanString(notification.postedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }

    var rootPosition by remember { mutableStateOf(Offset.Zero) }
    var iconCenterX by remember { mutableStateOf(0f) }
    var bodyTextBottomY by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val dotSizePx = with(density) { 12.dp.toPx() }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.onGloballyPositioned { rootPosition = it.positionInWindow() }) {
            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier.onGloballyPositioned {
                        val position = it.positionInWindow()
                        iconCenterX = position.x + it.size.width / 2f
                    },
                ) {
                    val icon = iconBitmap
                    if (icon != null) {
                        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(40.dp))
                    } else {
                        // Не удалось получить иконку приложения (например, package visibility на Android
                        // 11+ пропала после того, как уведомление было открыто/смахнуто) — дефолтная заглушка.
                        Icon(Icons.Filled.Apps, contentDescription = null, modifier = Modifier.size(40.dp))
                    }
                }
                Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(
                        text = appLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 32.dp),
                    )
                    Text(
                        text = notification.title ?: "(без заголовка)",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 32.dp),
                    )
                    Text(
                        text = relativeTime.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(end = 32.dp),
                    )
                    Text(
                        text = notification.text ?: "(без текста)",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned {
                                val position = it.positionInWindow()
                                bodyTextBottomY = position.y + it.size.height
                            },
                    )
                }
            }
            if (!notification.isRead) {
                Icon(
                    Icons.Filled.Circle,
                    contentDescription = "Непрочитано",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(12.dp)
                        .offset {
                            IntOffset(
                                (iconCenterX - rootPosition.x - dotSizePx / 2f).roundToInt(),
                                (bodyTextBottomY - rootPosition.y - dotSizePx).roundToInt(),
                            )
                        }
                        .clip(CircleShape),
                )
            }
            var showMenu by remember { mutableStateOf(false) }
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                IconButton(onClick = { showMenu = true }) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = "Действия с оповещением",
                        tint = Color.White,
                    )
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    // Системные (Priority.SYSTEM) не проходят классификацию и их нельзя скрыть из
                    // шторки — с ними ничего нельзя сделать, кроме как убрать из списка Hushbox.
                    if (item.priority != Priority.SYSTEM) {
                        DropdownMenuItem(
                            text = { Text("Создать правило") },
                            leadingIcon = { Icon(Icons.Filled.Rule, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onCreateRuleClick()
                            },
                        )
                        if (NotificationRedaction.isHidden(notification.title, notification.text)) {
                            DropdownMenuItem(
                                text = { Text("Запросить разрешение") },
                                leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    // Начиная с Android 15 текст таких уведомлений подменяется системой ещё до
                                    // доставки в NotificationListenerService (защита OTP-кодов), а разрешение
                                    // RECEIVE_SENSITIVE_NOTIFICATIONS сторонним приложениям недоступно — ведём
                                    // на общий экран доступа к уведомлениям, это максимум, что можно предложить.
                                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                },
                            )
                        }
                        val isCurrentlyImportant = item.priority == Priority.IMPORTANT || item.priority == Priority.CRITICAL
                        val wasManuallyMoved = notification.correctedPriority != null
                        val reclassifyText = when {
                            wasManuallyMoved && isCurrentlyImportant -> "Вернуть в обычные"
                            wasManuallyMoved -> "Вернуть в важные"
                            isCurrentlyImportant -> "Пометить как обычное"
                            else -> "Пометить как важное"
                        }
                        DropdownMenuItem(
                            text = { Text(reclassifyText) },
                            leadingIcon = { Icon(Icons.Filled.Tune, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                if (wasManuallyMoved) {
                                    onRevertClick()
                                } else {
                                    onReclassifyClick(if (isCurrentlyImportant) Priority.LOW else Priority.IMPORTANT)
                                }
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Удалить из списка") },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onDeleteClick()
                        },
                    )
                }
            }
        }
    }
}
