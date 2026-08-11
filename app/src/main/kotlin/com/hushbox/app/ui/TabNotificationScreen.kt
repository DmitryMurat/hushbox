package com.hushbox.app.ui

import android.app.Notification
import android.app.PendingIntent
import android.text.format.DateUtils
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.itemKey
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.notification.Priority
import kotlin.math.roundToInt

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
    modifier: Modifier = Modifier,
    onCardClick: (NotificationListItem) -> Unit = {},
    onReclassify: (item: NotificationListItem, priority: Priority) -> Unit = { _, _ -> },
    onRevert: (item: NotificationListItem) -> Unit = {},
    onDelete: (NotificationListItem) -> Unit = {},
    onCreateRule: (NotificationListItem) -> Unit = {},
    contentIntentFor: (NotificationListItem) -> PendingIntent? = { null },
    actionsFor: (NotificationListItem) -> List<Notification.Action> = { emptyList() },
) {
    NotificationCardList(
        cards = items,
        emptyStateText = emptyStateText(showAll),
        modifier = modifier,
        onCardClick = onCardClick,
        onReclassify = onReclassify,
        onRevert = onRevert,
        onDelete = onDelete,
        onCreateRule = onCreateRule,
        contentIntentFor = contentIntentFor,
        actionsFor = actionsFor,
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
    contentIntentFor: (NotificationListItem) -> PendingIntent? = { null },
    actionsFor: (NotificationListItem) -> List<Notification.Action> = { emptyList() },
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
                    modifier = Modifier.animateItem(),
                    onClick = { onCardClick(item) },
                    onReclassifyClick = { target -> onReclassify(item, target) },
                    onRevertClick = { onRevert(item) },
                    onDeleteClick = { requestDelete(item) },
                    onCreateRuleClick = { onCreateRule(item) },
                    contentIntent = contentIntentFor(item),
                    sourceActions = actionsFor(item),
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
                    modifier = Modifier.animateItem(),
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
        Crossfade(targetState = isEmpty, label = "notification_list_empty_state") { empty ->
            if (empty) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(text = emptyStateText)
                }
            } else {
                content { item -> deleteDialogFor = item }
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
}

@Composable
internal fun NotificationCard(
    item: NotificationListItem,
    onClick: () -> Unit,
    onReclassifyClick: (target: Priority) -> Unit,
    onRevertClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onCreateRuleClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentIntent: PendingIntent? = null,
    sourceActions: List<Notification.Action> = emptyList(),
) {
    val notification = item.notification
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val (iconBitmap, appLabel) = rememberAppIcon(notification.packageName)
    val relativeTime = remember(notification.postedAt) {
        DateUtils.getRelativeTimeSpanString(notification.postedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    }

    var rootPosition by remember { mutableStateOf(Offset.Zero) }
    var iconCenterX by remember { mutableStateOf(0f) }
    var bodyTextBottomY by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val dotSizePx = with(density) { 12.dp.toPx() }

    Card(
        modifier = modifier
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
                    // AppIconImage сама подставляет заглушку, если не удалось получить иконку приложения
                    // (например, package visibility на Android 11+ пропала после открытия/смахивания уведомления).
                    AppIconImage(icon = iconBitmap, size = 40.dp)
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
                        text = notification.title ?: stringResource(R.string.notification_no_title),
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
                        text = notification.text ?: stringResource(R.string.notification_no_text),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned {
                                val position = it.positionInWindow()
                                bodyTextBottomY = position.y + it.size.height
                            },
                    )
                    // Точное действие источника (contentIntent того самого показа уведомления) и
                    // остальные actions уведомления (Archive/Mark as read и т.п., без Reply — см.
                    // NotificationActionCache.put) — доступны только пока запись жива в кэше (см.
                    // его комментарий про 24-часовой TTL и невозможность пережить перезапуск процесса).
                    if (contentIntent != null || sourceActions.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            if (contentIntent != null) {
                                TextButton(
                                    onClick = {
                                        val opened = try {
                                            contentIntent.send()
                                            true
                                        } catch (e: PendingIntent.CanceledException) {
                                            false
                                        }
                                        if (!opened) {
                                            context.packageManager.getLaunchIntentForPackage(notification.packageName)?.let {
                                                context.startActivity(it)
                                            }
                                        }
                                    },
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.action_open))
                                }
                            }
                            sourceActions.forEach { action ->
                                val actionIntent = action.actionIntent
                                if (actionIntent != null) {
                                    TextButton(
                                        onClick = {
                                            try {
                                                actionIntent.send()
                                            } catch (e: PendingIntent.CanceledException) {
                                                // Действие протухло (например, приложение-источник
                                                // отозвало его) — молча ничего не делаем, у этих
                                                // actions нет разумного generic-фоллбэка.
                                            }
                                        },
                                    ) {
                                        Text(action.title?.toString() ?: "")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!notification.isRead) {
                Icon(
                    Icons.Filled.Circle,
                    contentDescription = stringResource(R.string.cd_unread),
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
                        contentDescription = stringResource(R.string.cd_notification_actions),
                        tint = Color.White,
                    )
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    if (item.priority != Priority.SYSTEM) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_open_app)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                context.packageManager.getLaunchIntentForPackage(notification.packageName)?.let {
                                    context.startActivity(it)
                                }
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
                        // Уже покрыто включённым правилом (см. item.matchesRule) — "Создать правило"
                        // избыточен, а "Пометить как скрытое" молча не сработал бы: правило
                        // продолжало бы форсировать IMPORTANT при следующей постановке уведомления.
                        if (!item.matchesRule) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_create_rule)) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Rule, contentDescription = null) },
                                onClick = {
                                    showMenu = false
                                    onCreateRuleClick()
                                },
                            )
                        }
                        // На вкладке "Критичные" пункты "Пометить как важное"/"Пометить как
                        // скрытое" не показываем — критичный приоритет задаётся жёстким
                        // оверрайдом пакета и не подлежит ручной реклассификации.
                        if (item.priority != Priority.CRITICAL) {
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
