package com.hushbox.app.ui

import android.text.format.DateUtils
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.paging.LoadState as PagingLoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Adjust
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Card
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.notification.DeletedNotificationSnapshot
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.PriorityCorrectionSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Реальный экран вкладки — в отличие от debug-экрана ([DebugScreen], который
 * остаётся отдельно для разработки Фаз 5-6), показывает уведомления в виде карточек. [items] —
 * уже отфильтрованный по приоритету список (см. [TodayScreen], который считает группировку один
 * раз на все вкладки, а не заново в каждой).
 */
@Composable
fun TabNotificationScreen(
    items: List<NotificationListItem>,
    emptyStateIcon: ImageVector,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onCardClick: (NotificationListItem) -> Unit = {},
    onReclassify: suspend (item: NotificationListItem, priority: Priority) -> PriorityCorrectionSnapshot,
    onDelete: suspend (NotificationListItem) -> DeletedNotificationSnapshot,
    onRestore: suspend (DeletedNotificationSnapshot) -> Unit = {},
    onAddToFavorites: (NotificationListItem) -> Unit = {},
    onRemoveFromFavorites: (NotificationListItem) -> Unit = {},
    onSnooze: (NotificationListItem) -> Unit = {},
) {
    NotificationCardList(
        cards = items,
        emptyStateText = stringResource(R.string.tab_empty_all),
        emptyStateIcon = emptyStateIcon,
        modifier = modifier,
        isLoading = isLoading,
        listState = listState,
        snackbarHostState = snackbarHostState,
        onCardClick = onCardClick,
        onReclassify = onReclassify,
        onDelete = onDelete,
        onRestore = onRestore,
        onAddToFavorites = onAddToFavorites,
        onRemoveFromFavorites = onRemoveFromFavorites,
        onSnooze = onSnooze,
        showShadeRestoreAction = true,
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
    onDelete: suspend (NotificationListItem) -> DeletedNotificationSnapshot,
    onRestore: suspend (DeletedNotificationSnapshot) -> Unit = {},
    onAddToFavorites: (NotificationListItem) -> Unit = {},
    onRemoveFromFavorites: (NotificationListItem) -> Unit = {},
    onSnooze: (NotificationListItem) -> Unit = {},
    showShadeRestoreAction: Boolean = false,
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
                    showShadeRestoreAction = showShadeRestoreAction,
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
    showWhyAction: Boolean = true,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    scope: CoroutineScope = rememberCoroutineScope(),
    onCardClick: (NotificationListItem) -> Unit = {},
    // Недостижимо, когда favoritesScreen = true — реклассификация там не показана (см. NotificationCard).
    onReclassify: suspend (item: NotificationListItem, priority: Priority) -> PriorityCorrectionSnapshot = { _, _ -> error("onReclassify is not wired for this list") },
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
                    showWhyAction = showWhyAction && !favoritesScreen,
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
 * Общая обёртка (пустое состояние + снэкбары "Отменить" для удаления и избранного)
 * для [NotificationCardList] и [NotificationCardPagingList] — единственное отличие двух версий
 * списка в том, откуда берутся элементы (`List` целиком в памяти против [LazyPagingItems]).
 * Каждое действие применяется сразу (без диалога подтверждения — см. обсуждение UX-плана с
 * пользователем), а снэкбар с [showUndoSnackbar] даёт короткое окно на откат; новое действие,
 * пока снэкбар ещё виден, сразу его заменяет — предыдущее остаётся в силе.
 * Возврат усыплённого в шторку ([onReclassify]) применяется сразу и без полоски «Отменить».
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
    val alreadyFavoriteMessage = stringResource(R.string.msg_already_favorite)
    val removedFromFavoriteMessage = stringResource(R.string.msg_removed_from_favorite)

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
                        if (item.notification.isFavorite) {
                            scope.showTimedSnackbar(snackbarHostState, context, alreadyFavoriteMessage)
                        } else {
                            onAddToFavorites(item)
                            scope.showTimedSnackbar(snackbarHostState, context, addedToFavoriteMessage)
                        }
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
                        scope.launch { onReclassify(item, priority) }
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
    showWhyAction: Boolean = true,
    onAddToFavoritesClick: () -> Unit = {},
    onRemoveFromFavoritesClick: () -> Unit = {},
    onSnoozeClick: () -> Unit = {},
    showShadeRestoreAction: Boolean = false,
) {
    val notification = item.notification
    val (iconBitmap, appLabel) = rememberAppIcon(notification.packageName)
    val relativeTime = remember(notification.postedAt) {
        DateUtils.getRelativeTimeSpanString(notification.postedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }
    val attachmentPath = notification.attachmentPath
    var showAttachment by remember(notification.id) { mutableStateOf(false) }
    val density = LocalDensity.current
    val bodyLineHeight = with(density) { MaterialTheme.typography.bodyMedium.lineHeight.toDp() }
    var textFirstLineHeight by remember(notification.id) { mutableStateOf(bodyLineHeight) }
    if (showAttachment && attachmentPath != null) {
        AttachmentViewerDialog(path = attachmentPath, onDismiss = { showAttachment = false })
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .animateContentSize()
                .padding(12.dp),
        ) {
            // Иконка + «приложение / время» + меню в одном ряду; заголовок и текст ниже,
            // с отступом на ширину иконки. Значок вложения — под иконкой, по её центральной
            // оси и по центру первой строки текста.
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconImage(icon = iconBitmap, size = 40.dp)
                Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val whitelisted = showListStatusIcon && notification.isWhitelisted
                        val blacklisted = showListStatusIcon && notification.isBlacklisted
                        Text(
                            text = appLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (whitelisted) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                Icons.Filled.Adjust,
                                contentDescription = stringResource(R.string.cd_whitelisted_notification),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.align(Alignment.CenterVertically).size(16.dp / 1.5f),
                            )
                        } else if (blacklisted) {
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                Icons.Filled.Block,
                                contentDescription = stringResource(R.string.cd_blacklisted_notification),
                                tint = Color(0xFFD32F2F),
                                modifier = Modifier.align(Alignment.CenterVertically).size(16.dp / 1.5f),
                            )
                        }
                    }
                    Text(
                        text = relativeTime.toString(),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                NotificationCardActionsMenu(
                    item = item,
                    favoritesScreen = favoritesScreen,
                    showReclassifyAction = showReclassifyAction,
                    showWhyAction = showWhyAction,
                    onReclassifyClick = onReclassifyClick,
                    onDeleteClick = onDeleteClick,
                    onAddToFavoritesClick = onAddToFavoritesClick,
                    onRemoveFromFavoritesClick = onRemoveFromFavoritesClick,
                    onSnoozeClick = onSnoozeClick,
                    showShadeRestoreAction = showShadeRestoreAction,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 52.dp), // 40.dp иконка + 12.dp зазор
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
                    text = item.resolvedTitle(
                        hiddenBySystem = stringResource(R.string.notification_title_hidden_by_system),
                        noTitle = stringResource(R.string.notification_no_title),
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                // 40.dp — ширина иконки приложения: слот той же ширины держит значок на её оси
                // и сохраняет отступ текста (40+12), даже когда вложения нет.
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(textFirstLineHeight)
                        .wrapContentHeight(align = Alignment.CenterVertically, unbounded = true),
                    contentAlignment = Alignment.Center,
                ) {
                    if (attachmentPath != null) {
                        IconButton(
                            onClick = { showAttachment = true },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Image,
                                // 20.dp — в высоту первой строки bodyMedium, чтобы глиф не вылезал из строки.
                                modifier = Modifier.size(20.dp),
                                contentDescription = stringResource(R.string.cd_notification_attachment),
                            )
                        }
                    }
                }
                NotificationCardBody(
                    text = notification.text ?: stringResource(R.string.notification_no_text),
                    expandedKey = notification.id,
                    onFirstLineHeight = { height ->
                        if (textFirstLineHeight != height) textFirstLineHeight = height
                    },
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .weight(1f),
                )
            }
        }
    }
}

/** Сколько строк текста карточки видно, пока уведомление не раскрыто. */
private const val NOTIFICATION_CARD_COLLAPSED_TEXT_LINES = 5

/**
 * Текст уведомления: длиннее [NOTIFICATION_CARD_COLLAPSED_TEXT_LINES] строк обрезается,
 * а в правом нижнем углу карточки появляется шеврон. Повторный тап по шеврону возвращает обрезку.
 */
@Composable
private fun NotificationCardBody(
    text: String,
    expandedKey: Long,
    onFirstLineHeight: (Dp) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember(expandedKey, text) { mutableStateOf(false) }
    var overflows by remember(expandedKey, text) { mutableStateOf(false) }
    val showToggle = expanded || overflows
    val density = LocalDensity.current

    Column(modifier = modifier) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = if (expanded) Int.MAX_VALUE else NOTIFICATION_CARD_COLLAPSED_TEXT_LINES,
            overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
            onTextLayout = { layout ->
                if (!expanded) overflows = layout.hasVisualOverflow
                if (layout.lineCount > 0) {
                    onFirstLineHeight(with(density) {
                        (layout.getLineBottom(0) - layout.getLineTop(0)).toDp()
                    })
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        if (showToggle) {
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = stringResource(
                    if (expanded) R.string.cd_collapse_notification_text else R.string.cd_expand_notification_text,
                ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.End)
                    .size(24.dp)
                    .clickable(role = Role.Button) { expanded = !expanded },
            )
        }
    }
}
