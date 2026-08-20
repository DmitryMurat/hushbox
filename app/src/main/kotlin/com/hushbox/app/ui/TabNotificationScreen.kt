package com.hushbox.app.ui

import android.content.ClipData
import android.text.format.DateUtils
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.paging.LoadState as PagingLoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Adjust
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.notification.DeletedNotificationSnapshot
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.PriorityCorrectionSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
private fun emptyStateText(showAll: Boolean): String =
    if (showAll) stringResource(R.string.tab_empty_all) else stringResource(R.string.tab_empty_unread)

/**
 * Реальный экран вкладки — в отличие от debug-экрана ([DebugScreen], который
 * остаётся отдельно для разработки Фаз 5-6), показывает уведомления в виде карточек. [items] —
 * уже отфильтрованный по приоритету и прочитанности список (см. [NotificationsScreen], который считает
 * фильтрацию/группировку один раз на все вкладки, а не заново в каждой). По умолчанию виден
 * только непрочитанное ([showAll] = false) — полный список, включая прочитанные, открывается
 * переключателем в MainScreen.
 */
@Composable
fun TabNotificationScreen(
    items: List<NotificationListItem>,
    showAll: Boolean,
    emptyStateIcon: ImageVector,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onCardClick: (NotificationListItem) -> Unit = {},
    onReclassify: suspend (item: NotificationListItem, priority: Priority) -> PriorityCorrectionSnapshot,
    onRevertCorrection: suspend (PriorityCorrectionSnapshot) -> Unit = {},
    onDelete: suspend (NotificationListItem) -> DeletedNotificationSnapshot,
    onRestore: suspend (DeletedNotificationSnapshot) -> Unit = {},
    onAddToFavorites: (NotificationListItem) -> Unit = {},
    onRemoveFromFavorites: (NotificationListItem) -> Unit = {},
    onSnooze: (NotificationListItem) -> Unit = {},
) {
    NotificationCardList(
        cards = items,
        emptyStateText = emptyStateText(showAll),
        emptyStateIcon = emptyStateIcon,
        modifier = modifier,
        isLoading = isLoading,
        listState = listState,
        snackbarHostState = snackbarHostState,
        onCardClick = onCardClick,
        onReclassify = onReclassify,
        onRevertCorrection = onRevertCorrection,
        onDelete = onDelete,
        onRestore = onRestore,
        onAddToFavorites = onAddToFavorites,
        onRemoveFromFavorites = onRemoveFromFavorites,
        onSnooze = onSnooze,
    )
}

/**
 * Список карточек уведомлений с отменяемыми ("Undo") действиями — общая часть для
 * [TabNotificationScreen] (отфильтровано по вкладке) и [HistoryScreen]
 * (отфильтровано по приложению/тексту поиска).
 */
@Composable
internal fun NotificationCardList(
    cards: List<NotificationListItem>,
    emptyStateText: String,
    modifier: Modifier = Modifier,
    emptyStateIcon: ImageVector = Icons.Filled.HourglassEmpty,
    isLoading: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onCardClick: (NotificationListItem) -> Unit = {},
    onReclassify: suspend (item: NotificationListItem, priority: Priority) -> PriorityCorrectionSnapshot,
    onRevertCorrection: suspend (PriorityCorrectionSnapshot) -> Unit = {},
    onDelete: suspend (NotificationListItem) -> DeletedNotificationSnapshot,
    onRestore: suspend (DeletedNotificationSnapshot) -> Unit = {},
    onAddToFavorites: (NotificationListItem) -> Unit = {},
    onRemoveFromFavorites: (NotificationListItem) -> Unit = {},
    onSnooze: (NotificationListItem) -> Unit = {},
) {
    NotificationCardListScaffold(
        isEmpty = cards.isEmpty(),
        isLoading = isLoading,
        emptyStateText = emptyStateText,
        emptyStateIcon = emptyStateIcon,
        modifier = modifier,
        snackbarHostState = snackbarHostState,
        onDelete = onDelete,
        onRestore = onRestore,
        onReclassify = onReclassify,
        onRevertCorrection = onRevertCorrection,
        onAddToFavorites = onAddToFavorites,
        onRemoveFromFavorites = onRemoveFromFavorites,
    ) { requestAddToFavorites, requestDelete, requestRemoveFromFavorites, requestReclassify ->
        LazyColumn(state = listState, contentPadding = PaddingValues(all = 8.dp)) {
            items(items = cards, key = { item -> item.notification.id }) { item ->
                NotificationCard(
                    item,
                    modifier = Modifier.animateItem(),
                    onClick = { onCardClick(item) },
                    onReclassifyClick = { target -> requestReclassify(item, target) },
                    onDeleteClick = { requestDelete(item) },
                    onAddToFavoritesClick = { requestAddToFavorites(item) },
                    onRemoveFromFavoritesClick = { requestRemoveFromFavorites(item) },
                    onSnoozeClick = { onSnooze(item) },
                )
            }
        }
    }
}

/**
 * Постраничная версия [NotificationCardList] для «Истории оповещений» (Фаза 5, P0.2) — история
 * копится бесконечно, поэтому вместо `List<NotificationListItem>` в памяти целиком берёт
 * [LazyPagingItems] из [NotificationFeedViewModel.historyItems].
 */
@Composable
internal fun NotificationCardPagingList(
    items: LazyPagingItems<NotificationListItem>,
    emptyStateText: String,
    modifier: Modifier = Modifier,
    emptyStateIcon: ImageVector = Icons.Filled.HourglassEmpty,
    listState: LazyListState = rememberLazyListState(),
    favoritesScreen: Boolean = false,
    showReclassifyAction: Boolean = true,
    showListStatusIcon: Boolean = false,
    showUnreadIndicator: Boolean = true,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    scope: CoroutineScope = rememberCoroutineScope(),
    onCardClick: (NotificationListItem) -> Unit = {},
    // Недостижимо, когда favoritesScreen = true — реклассификация там не показана (см. NotificationCard).
    onReclassify: suspend (item: NotificationListItem, priority: Priority) -> PriorityCorrectionSnapshot = { _, _ -> error("onReclassify is not wired for this list") },
    onRevertCorrection: suspend (PriorityCorrectionSnapshot) -> Unit = {},
    onDelete: suspend (NotificationListItem) -> DeletedNotificationSnapshot,
    onRestore: suspend (DeletedNotificationSnapshot) -> Unit = {},
    onAddToFavorites: (NotificationListItem) -> Unit = {},
    onRemoveFromFavorites: (NotificationListItem) -> Unit = {},
    onSnooze: (NotificationListItem) -> Unit = {},
) {
    // Пустой список показываем только когда первая загрузка завершилась без ошибок и без данных —
    // иначе на старте (пока идёт первый рефреш) на мгновение мелькает текст "пусто".
    val isEmpty = items.itemCount == 0 && items.loadState.refresh !is PagingLoadState.Loading
    NotificationCardListScaffold(
        isEmpty = isEmpty,
        emptyStateText = emptyStateText,
        emptyStateIcon = emptyStateIcon,
        modifier = modifier,
        snackbarHostState = snackbarHostState,
        scope = scope,
        onDelete = onDelete,
        onRestore = onRestore,
        onReclassify = onReclassify,
        onRevertCorrection = onRevertCorrection,
        onAddToFavorites = onAddToFavorites,
        onRemoveFromFavorites = onRemoveFromFavorites,
    ) { requestAddToFavorites, requestDelete, requestRemoveFromFavorites, requestReclassify ->
        LazyColumn(state = listState, contentPadding = PaddingValues(all = 8.dp)) {
            items(count = items.itemCount, key = items.itemKey { it.notification.id }) { index ->
                val item = items[index] ?: return@items
                NotificationCard(
                    item,
                    modifier = Modifier.animateItem(),
                    favoritesScreen = favoritesScreen,
                    showReclassifyAction = showReclassifyAction,
                    showListStatusIcon = showListStatusIcon,
                    showUnreadIndicator = showUnreadIndicator,
                    onClick = { onCardClick(item) },
                    onReclassifyClick = { target -> requestReclassify(item, target) },
                    onDeleteClick = { requestDelete(item) },
                    onAddToFavoritesClick = { requestAddToFavorites(item) },
                    onRemoveFromFavoritesClick = { requestRemoveFromFavorites(item) },
                    onSnoozeClick = { onSnooze(item) },
                )
            }
        }
    }
}

/**
 * Общая обёртка (пустое состояние + снэкбары "Отменить" для удаления/избранного/реклассификации)
 * для [NotificationCardList] и [NotificationCardPagingList] — единственное отличие двух версий
 * списка в том, откуда берутся элементы (`List` целиком в памяти против [LazyPagingItems]).
 * Каждое действие применяется сразу (без диалога подтверждения — см. обсуждение UX-плана с
 * пользователем), а снэкбар с [showUndoSnackbar] даёт короткое окно на откат; новое действие,
 * пока снэкбар ещё виден, сразу его заменяет — предыдущее остаётся в силе.
 */
@Composable
private fun NotificationCardListScaffold(
    isEmpty: Boolean,
    emptyStateText: String,
    emptyStateIcon: ImageVector,
    modifier: Modifier,
    snackbarHostState: SnackbarHostState,
    onDelete: suspend (NotificationListItem) -> DeletedNotificationSnapshot,
    onRestore: suspend (DeletedNotificationSnapshot) -> Unit,
    onReclassify: suspend (item: NotificationListItem, priority: Priority) -> PriorityCorrectionSnapshot,
    onRevertCorrection: suspend (PriorityCorrectionSnapshot) -> Unit,
    isLoading: Boolean = false,
    scope: CoroutineScope = rememberCoroutineScope(),
    onAddToFavorites: (NotificationListItem) -> Unit = {},
    onRemoveFromFavorites: (NotificationListItem) -> Unit = {},
    content: @Composable (
        requestAddToFavorites: (NotificationListItem) -> Unit,
        requestDelete: (NotificationListItem) -> Unit,
        requestRemoveFromFavorites: (NotificationListItem) -> Unit,
        requestReclassify: (item: NotificationListItem, priority: Priority) -> Unit,
    ) -> Unit,
) {
    val context = LocalContext.current
    val undoLabel = stringResource(R.string.action_undo)
    val deletedMessage = stringResource(R.string.msg_notification_deleted)
    val addedToFavoriteMessage = stringResource(R.string.msg_added_to_favorite)
    val removedFromFavoriteMessage = stringResource(R.string.msg_removed_from_favorite)
    val movedToImportantMessage = stringResource(R.string.msg_moved_to_important)

    Surface(modifier = modifier.fillMaxSize()) {
        val phase = when { isLoading -> "loading"; isEmpty -> "empty"; else -> "data" }
        Crossfade(targetState = phase, label = "notification_list_empty_state") { p ->
            when (p) {
                "loading" -> Unit // ничего не показываем, пока не пришла первая реальная эмиссия
                "empty" -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(text = emptyStateText, icon = emptyStateIcon)
                }
                else -> content(
                    { item ->
                        onAddToFavorites(item)
                        scope.showTimedSnackbar(snackbarHostState, context, addedToFavoriteMessage)
                    },
                    { item ->
                        scope.launch {
                            val snapshot = onDelete(item)
                            runUndoSnackbar(snackbarHostState, context, deletedMessage, undoLabel) { onRestore(snapshot) }
                        }
                    },
                    { item ->
                        onRemoveFromFavorites(item)
                        scope.showUndoSnackbar(snackbarHostState, context, removedFromFavoriteMessage, undoLabel) {
                            onAddToFavorites(item)
                        }
                    },
                    { item, priority ->
                        scope.launch {
                            val snapshot = onReclassify(item, priority)
                            runUndoSnackbar(snackbarHostState, context, movedToImportantMessage, undoLabel) { onRevertCorrection(snapshot) }
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun NotificationCard(
    item: NotificationListItem,
    onClick: () -> Unit,
    onReclassifyClick: (target: Priority) -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier,
    favoritesScreen: Boolean = false,
    showReclassifyAction: Boolean = true,
    showListStatusIcon: Boolean = false,
    showUnreadIndicator: Boolean = true,
    onAddToFavoritesClick: () -> Unit = {},
    onRemoveFromFavoritesClick: () -> Unit = {},
    onSnoozeClick: () -> Unit = {},
) {
    val notification = item.notification
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val coroutineScope = rememberCoroutineScope()
    val (iconBitmap, appLabel) = rememberAppIcon(notification.packageName)
    val relativeTime = remember(notification.postedAt) {
        DateUtils.getRelativeTimeSpanString(notification.postedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clickable(onClick = onClick),
    ) {
        Box {
            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // AppIconImage сама подставляет заглушку, если не удалось получить иконку приложения
                    // (например, package visibility на Android 11+ пропала после открытия/смахивания уведомления).
                    AppIconImage(icon = iconBitmap, size = 40.dp)
                }
                Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val whitelisted = showListStatusIcon && notification.isWhitelisted
                        val blacklisted = showListStatusIcon && notification.isBlacklisted
                        Text(
                            text = appLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            // Отступ 32.dp освобождает место под кнопки скрепки/меню сверху справа —
                            // если рядом уже идёт статусная иконка, она сама этот отступ добавляет.
                            modifier = Modifier.weight(1f, fill = false).padding(end = if (whitelisted || blacklisted) 0.dp else 32.dp),
                        )
                        if (whitelisted) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                Icons.Filled.Adjust,
                                contentDescription = stringResource(R.string.cd_whitelisted_notification),
                                tint = Color(0xFF2E7D32),
                                modifier = Modifier.align(Alignment.CenterVertically).padding(end = 32.dp).size(16.dp / 1.5f),
                            )
                        } else if (blacklisted) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                Icons.Filled.Block,
                                contentDescription = stringResource(R.string.cd_blacklisted_notification),
                                tint = Color(0xFFD32F2F),
                                modifier = Modifier.align(Alignment.CenterVertically).padding(end = 32.dp).size(16.dp / 1.5f),
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (showUnreadIndicator && !notification.isRead) {
                            Icon(
                                Icons.Filled.Circle,
                                contentDescription = stringResource(R.string.cd_unread),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(14.dp)
                                    .padding(end = 6.dp),
                            )
                        }
                        Text(
                            text = notification.title ?: stringResource(R.string.notification_no_title),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false).padding(end = 32.dp),
                        )
                    }
                    Text(
                        text = relativeTime.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(end = 32.dp),
                    )
                    Text(
                        text = notification.text ?: stringResource(R.string.notification_no_text),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            var showMenu by remember { mutableStateOf(false) }
            var showAttachment by remember { mutableStateOf(false) }
            val attachmentPath = notification.attachmentPath
            if (showAttachment && attachmentPath != null) {
                AttachmentViewerDialog(path = attachmentPath, onDismiss = { showAttachment = false })
            }
            Row(modifier = Modifier.align(Alignment.TopEnd)) {
                if (attachmentPath != null) {
                    // 40.dp вместо стандартных 48.dp у IconButton — вместе со вторым таким же
                    // button'ом ниже даёт ровно 8+8=16.dp между значками (см. обсуждение с
                    // пользователем), Row между ними без своего spacing.
                    IconButton(onClick = { showAttachment = true }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Filled.AttachFile,
                            // Уменьшена с дефолтных 24.dp — скрепка визуально выглядит крупнее MoreVert при одинаковом размере
                            modifier = Modifier.size(20.dp),
                            contentDescription = stringResource(R.string.cd_notification_attachment),
                        )
                    }
                }
                Box {
                    IconButton(onClick = { showMenu = true }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.cd_notification_actions),
                        )
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        if (item.priority != Priority.SYSTEM) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_open_app)) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    // Точный contentIntent исходного уведомления убран (см. PLAN.md):
                                    // на Android 14+ Background Activity Launch policy молча блокирует
                                    // send() для чужого PendingIntent, без CanceledException — фоллбэк
                                    // не срабатывал, и пункт меню иногда ничего не делал. Всегда просто
                                    // открываем приложение.
                                    context.packageManager.getLaunchIntentForPackage(notification.packageName)?.let {
                                        context.startActivity(it)
                                    }
                                },
                            )
                        }
                        // Экран "Избранное" убирает пункт целиком — там снятие пометки идёт через
                        // отдельный пункт "Убрать из избранного" ниже, а не через повторное добавление.
                        if (!favoritesScreen && !notification.isFavorite) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_add_to_favorite)) },
                                leadingIcon = { Icon(Icons.Filled.Star, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onAddToFavoritesClick()
                                },
                            )
                        }
                        // Системные (Priority.SYSTEM) нельзя отложить — как и с остальными пунктами
                        // меню, недоступными для них, ими нельзя управлять из hushbox: снуз всё равно
                        // не смог бы снять уведомление из шторки на это время (см. correctPriority).
                        if (!favoritesScreen && item.priority != Priority.SYSTEM) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_snooze)) },
                                leadingIcon = { Icon(Icons.Filled.Snooze, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onSnoozeClick()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_copy_text)) },
                            leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                val title = notification.title.orEmpty()
                                val text = notification.text.orEmpty()
                                coroutineScope.launch {
                                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(null, "$title\n$text")))
                                }
                            },
                        )
                        // Системные (Priority.SYSTEM) не проходят классификацию и их нельзя скрыть из
                        // шторки — с ними ничего нельзя сделать, кроме как убрать из списка Hushbox.
                        if (item.priority != Priority.SYSTEM) {
                            // Экран "Избранное" показывает урезанное меню без реклассификации приоритета
                            // (см. вопрос про область ограничения в описании фичи "Избранное").
                            // Экран "История" тоже не показывает реклассификацию — там нет вкладок
                            // приоритета, к которым она привязана (showReclassifyAction = false).
                            // На вкладке "Критичные" пункт "Пометить как важное" не показываем —
                            // критичный приоритет задаётся жёстким оверрайдом пакета и не подлежит
                            // ручной реклассификации. Уже важные уведомления тоже не предлагаем
                            // пометить повторно.
                            if (!favoritesScreen && showReclassifyAction &&
                                item.priority != Priority.CRITICAL && item.priority != Priority.IMPORTANT && !item.matchesRule
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_mark_important)) },
                                    leadingIcon = { Icon(Icons.Filled.Tune, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        onReclassifyClick(Priority.IMPORTANT)
                                    },
                                )
                            }
                        }
                        if (favoritesScreen || notification.isFavorite) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_remove_from_favorite)) },
                                leadingIcon = { Icon(Icons.Filled.StarBorder, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onRemoveFromFavoritesClick()
                                },
                            )
                        }
                        // Не показываем на "Избранном" — там подразумевается работа с уже отобранными
                        // важными уведомлениями, глушить их звук не имеет смысла.
                        if (!favoritesScreen) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_mute_sound)) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeOff, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    ChannelSoundSettings.launch(context, notification.packageName, item.channelId)
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_delete_from_list)) },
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
}
