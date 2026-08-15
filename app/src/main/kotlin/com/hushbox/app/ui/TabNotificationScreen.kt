package com.hushbox.app.ui

import android.app.PendingIntent
import android.text.format.DateUtils
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.paging.LoadState as PagingLoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeOff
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.notification.Priority

@Composable
private fun emptyStateText(showAll: Boolean): String =
    if (showAll) stringResource(R.string.tab_empty_all) else stringResource(R.string.tab_empty_unread)

/**
 * Реальный экран вкладки — в отличие от debug-экрана ([NotificationListScreen], который
 * остаётся отдельно для разработки Фаз 5-6), показывает уведомления в виде карточек. [items] —
 * уже отфильтрованный по приоритету и прочитанности список (см. [HomeTabsScreen], который считает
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
    onCardClick: (NotificationListItem) -> Unit = {},
    onReclassify: (item: NotificationListItem, priority: Priority) -> Unit = { _, _ -> },
    onRevert: (item: NotificationListItem) -> Unit = {},
    onDelete: (NotificationListItem) -> Unit = {},
    onAddToFavorites: (NotificationListItem) -> Unit = {},
    onRemoveFromFavorites: (NotificationListItem) -> Unit = {},
    contentIntentFor: (NotificationListItem) -> PendingIntent? = { null },
) {
    NotificationCardList(
        cards = items,
        emptyStateText = emptyStateText(showAll),
        emptyStateIcon = emptyStateIcon,
        modifier = modifier,
        isLoading = isLoading,
        onCardClick = onCardClick,
        onReclassify = onReclassify,
        onRevert = onRevert,
        onDelete = onDelete,
        onAddToFavorites = onAddToFavorites,
        onRemoveFromFavorites = onRemoveFromFavorites,
        contentIntentFor = contentIntentFor,
    )
}

/**
 * Список карточек уведомлений с диалогами пометки/переклассификации/удаления — общая часть
 * для [TabNotificationScreen] (отфильтровано по вкладке) и [HistoryScreen]
 * (отфильтровано по приложению/тексту поиска).
 */
@Composable
internal fun NotificationCardList(
    cards: List<NotificationListItem>,
    emptyStateText: String,
    emptyStateIcon: ImageVector = Icons.Filled.HourglassEmpty,
    modifier: Modifier = Modifier,
    isLoading: Boolean = false,
    listState: LazyListState = rememberLazyListState(),
    onCardClick: (NotificationListItem) -> Unit = {},
    onReclassify: (item: NotificationListItem, priority: Priority) -> Unit = { _, _ -> },
    onRevert: (item: NotificationListItem) -> Unit = {},
    onDelete: (NotificationListItem) -> Unit = {},
    onAddToFavorites: (NotificationListItem) -> Unit = {},
    onRemoveFromFavorites: (NotificationListItem) -> Unit = {},
    contentIntentFor: (NotificationListItem) -> PendingIntent? = { null },
) {
    NotificationCardListScaffold(
        isEmpty = cards.isEmpty(),
        isLoading = isLoading,
        emptyStateText = emptyStateText,
        emptyStateIcon = emptyStateIcon,
        modifier = modifier,
        onDelete = onDelete,
        onRemoveFromFavorites = onRemoveFromFavorites,
    ) { requestDelete, requestRemoveFromFavorites ->
        LazyColumn(state = listState, contentPadding = PaddingValues(all = 8.dp)) {
            items(items = cards, key = { item -> item.notification.id }) { item ->
                NotificationCard(
                    item,
                    modifier = Modifier.animateItem(),
                    onClick = { onCardClick(item) },
                    onReclassifyClick = { target -> onReclassify(item, target) },
                    onRevertClick = { onRevert(item) },
                    onDeleteClick = { requestDelete(item) },
                    onAddToFavoritesClick = { onAddToFavorites(item) },
                    onRemoveFromFavoritesClick = { requestRemoveFromFavorites(item) },
                    contentIntent = contentIntentFor(item),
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
    emptyStateIcon: ImageVector = Icons.Filled.HourglassEmpty,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    favoritesScreen: Boolean = false,
    showReclassifyAction: Boolean = true,
    showListStatusIcon: Boolean = false,
    showUnreadIndicator: Boolean = true,
    onCardClick: (NotificationListItem) -> Unit = {},
    onReclassify: (item: NotificationListItem, priority: Priority) -> Unit = { _, _ -> },
    onRevert: (item: NotificationListItem) -> Unit = {},
    onDelete: (NotificationListItem) -> Unit = {},
    onAddToFavorites: (NotificationListItem) -> Unit = {},
    onRemoveFromFavorites: (NotificationListItem) -> Unit = {},
) {
    // Пустой список показываем только когда первая загрузка завершилась без ошибок и без данных —
    // иначе на старте (пока идёт первый рефреш) на мгновение мелькает текст "пусто".
    val isEmpty = items.itemCount == 0 && items.loadState.refresh !is PagingLoadState.Loading
    NotificationCardListScaffold(
        isEmpty = isEmpty,
        emptyStateText = emptyStateText,
        emptyStateIcon = emptyStateIcon,
        modifier = modifier,
        onDelete = onDelete,
        onRemoveFromFavorites = onRemoveFromFavorites,
    ) { requestDelete, requestRemoveFromFavorites ->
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
                    onReclassifyClick = { target -> onReclassify(item, target) },
                    onRevertClick = { onRevert(item) },
                    onDeleteClick = { requestDelete(item) },
                    onAddToFavoritesClick = { onAddToFavorites(item) },
                    onRemoveFromFavoritesClick = { requestRemoveFromFavorites(item) },
                )
            }
        }
    }
}

/**
 * Общая обёртка (пустое состояние + диалоги удаления и снятия пометки «избранное») для
 * [NotificationCardList] и [NotificationCardPagingList] — единственное отличие двух версий
 * списка в том, откуда берутся элементы (`List` целиком в памяти против [LazyPagingItems]).
 */
@Composable
private fun NotificationCardListScaffold(
    isEmpty: Boolean,
    emptyStateText: String,
    emptyStateIcon: ImageVector,
    modifier: Modifier,
    onDelete: (NotificationListItem) -> Unit,
    isLoading: Boolean = false,
    onRemoveFromFavorites: (NotificationListItem) -> Unit = {},
    content: @Composable (
        requestDelete: (NotificationListItem) -> Unit,
        requestRemoveFromFavorites: (NotificationListItem) -> Unit,
    ) -> Unit,
) {
    var deleteDialogFor by remember { mutableStateOf<NotificationListItem?>(null) }
    var removeFavoriteDialogFor by remember { mutableStateOf<NotificationListItem?>(null) }

    Surface(modifier = modifier.fillMaxSize()) {
        val phase = when { isLoading -> "loading"; isEmpty -> "empty"; else -> "data" }
        Crossfade(targetState = phase, label = "notification_list_empty_state") { p ->
            when (p) {
                "loading" -> Unit // ничего не показываем, пока не пришла первая реальная эмиссия
                "empty" -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(text = emptyStateText, icon = emptyStateIcon)
                }
                else -> content(
                    { item -> deleteDialogFor = item },
                    { item -> removeFavoriteDialogFor = item },
                )
            }
        }
    }

    deleteDialogFor?.let { item ->
        var animatedIn by remember(item) { mutableStateOf(false) }
        LaunchedEffect(item) { animatedIn = true }
        val scale by animateFloatAsState(if (animatedIn) 1f else 0.85f, label = "delete_dialog_scale")
        val alpha by animateFloatAsState(if (animatedIn) 1f else 0f, label = "delete_dialog_alpha")
        val contentModifier = Modifier.graphicsLayer(scaleX = scale, scaleY = scale, alpha = alpha)
        AlertDialog(
            onDismissRequest = { deleteDialogFor = null },
            title = { Text(stringResource(R.string.dialog_delete_notification_title), modifier = contentModifier) },
            text = { Text(stringResource(R.string.dialog_delete_notification_text), modifier = contentModifier) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(item)
                        deleteDialogFor = null
                    },
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteDialogFor = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    removeFavoriteDialogFor?.let { item ->
        var animatedIn by remember(item) { mutableStateOf(false) }
        LaunchedEffect(item) { animatedIn = true }
        val scale by animateFloatAsState(if (animatedIn) 1f else 0.85f, label = "remove_favorite_dialog_scale")
        val alpha by animateFloatAsState(if (animatedIn) 1f else 0f, label = "remove_favorite_dialog_alpha")
        val contentModifier = Modifier.graphicsLayer(scaleX = scale, scaleY = scale, alpha = alpha)
        AlertDialog(
            onDismissRequest = { removeFavoriteDialogFor = null },
            title = {
                Text(stringResource(R.string.dialog_remove_from_favorite_title), modifier = contentModifier)
            },
            text = {
                Text(stringResource(R.string.dialog_remove_from_favorite_text), modifier = contentModifier)
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRemoveFromFavorites(item)
                        removeFavoriteDialogFor = null
                    },
                ) { Text(stringResource(R.string.action_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { removeFavoriteDialogFor = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
internal fun NotificationCard(
    item: NotificationListItem,
    onClick: () -> Unit,
    onReclassifyClick: (target: Priority) -> Unit,
    onRevertClick: () -> Unit,
    onDeleteClick: () -> Unit,
    modifier: Modifier = Modifier,
    favoritesScreen: Boolean = false,
    showReclassifyAction: Boolean = true,
    showListStatusIcon: Boolean = false,
    showUnreadIndicator: Boolean = true,
    onAddToFavoritesClick: () -> Unit = {},
    onRemoveFromFavoritesClick: () -> Unit = {},
    contentIntent: PendingIntent? = null,
) {
    val notification = item.notification
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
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
                    if (showListStatusIcon && notification.isWhitelisted) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = stringResource(R.string.cd_whitelisted_notification),
                            modifier = Modifier
                                .padding(top = 12.dp)
                                .size(16.dp),
                        )
                    } else if (showListStatusIcon && notification.isBlacklisted) {
                        Icon(
                            Icons.Filled.Cancel,
                            contentDescription = stringResource(R.string.cd_blacklisted_notification),
                            modifier = Modifier
                                .padding(top = 12.dp)
                                .size(16.dp),
                        )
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
            Box(modifier = Modifier.align(Alignment.TopEnd)) {
                IconButton(onClick = { showMenu = true }) {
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
                                // Сначала пробуем точное действие исходного уведомления (contentIntent
                                // того самого показа, см. NotificationActionCache) — доступно, только
                                // пока запись жива в кэше. Если его нет или оно протухло
                                // (CanceledException), просто открываем приложение.
                                val openedExact = contentIntent != null && try {
                                    contentIntent.send()
                                    true
                                } catch (e: PendingIntent.CanceledException) {
                                    false
                                }
                                if (!openedExact) {
                                    context.packageManager.getLaunchIntentForPackage(notification.packageName)?.let {
                                        context.startActivity(it)
                                    }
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
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_copy_text)) },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            val title = notification.title.orEmpty()
                            val text = notification.text.orEmpty()
                            clipboardManager.setText(AnnotatedString("$title\n$text"))
                        },
                    )
                    // Системные (Priority.SYSTEM) не проходят классификацию и их нельзя скрыть из
                    // шторки — с ними ничего нельзя сделать, кроме как убрать из списка Hushbox.
                    if (item.priority != Priority.SYSTEM) {
                        // Экран "Избранное" показывает урезанное меню без реклассификации приоритета
                        // (см. вопрос про область ограничения в описании фичи "Избранное").
                        // Экран "История" тоже не показывает реклассификацию — там нет вкладок
                        // приоритета, к которым она привязана (showReclassifyAction = false).
                        // На вкладке "Критичные" пункты "Пометить как важное"/"Пометить как
                        // скрытое" не показываем — критичный приоритет задаётся жёстким
                        // оверрайдом пакета и не подлежит ручной реклассификации.
                        if (!favoritesScreen && showReclassifyAction && item.priority != Priority.CRITICAL) {
                            val isCurrentlyImportant = item.priority == Priority.IMPORTANT
                            val wasManuallyMoved = notification.correctedPriority != null
                            val reclassifyText = when {
                                wasManuallyMoved && isCurrentlyImportant -> stringResource(R.string.action_revert_to_low)
                                wasManuallyMoved -> stringResource(R.string.action_revert_to_important)
                                isCurrentlyImportant -> stringResource(R.string.action_mark_low)
                                else -> stringResource(R.string.action_mark_important)
                            }
                            if (!(item.matchesRule && !wasManuallyMoved)) {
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
                            leadingIcon = { Icon(Icons.Filled.VolumeOff, contentDescription = null) },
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
