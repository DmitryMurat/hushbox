package com.hushbox.app.ui

import android.content.Intent
import android.provider.Settings
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Adjust
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.TouchApp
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.hushbox.app.notification.NotificationRedaction
import com.hushbox.app.notification.Priority

private fun emptyStateText(showAll: Boolean): String =
    if (showAll) "Уведомления пока не получены" else "Непрочитанные уведомления отсутствуют"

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
    onReclassify: (packageName: String, priority: Priority?) -> Unit = { _, _ -> },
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
    onCardClick: (NotificationListItem) -> Unit = {},
    onReclassify: (packageName: String, priority: Priority?) -> Unit = { _, _ -> },
    onDelete: (NotificationListItem) -> Unit = {},
    onCreateRule: (NotificationListItem) -> Unit = {},
) {
    var reclassifyDialogFor by remember { mutableStateOf<NotificationListItem?>(null) }
    var deleteDialogFor by remember { mutableStateOf<NotificationListItem?>(null) }

    Surface(modifier = modifier.fillMaxSize()) {
        if (cards.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = emptyStateText,
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(all = 8.dp)) {
                items(items = cards, key = { item -> item.notification.id }) { item ->
                    NotificationCard(
                        item,
                        onClick = { onCardClick(item) },
                        onReclassifyClick = { reclassifyDialogFor = item },
                        onDeleteClick = { deleteDialogFor = item },
                        onCreateRuleClick = { onCreateRule(item) },
                    )
                }
            }
        }
    }

    reclassifyDialogFor?.let { item ->
        ReclassifyDialog(
            item = item,
            onSelect = { newPriority ->
                onReclassify(item.notification.packageName, newPriority)
                reclassifyDialogFor = null
            },
            onDismiss = { reclassifyDialogFor = null },
        )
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
    onReclassifyClick: () -> Unit,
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

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clickable(onClick = onClick),
    ) {
        Box {
            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                Box {
                    val icon = iconBitmap
                    if (icon != null) {
                        Image(bitmap = icon, contentDescription = null, modifier = Modifier.size(40.dp))
                    } else {
                        // Не удалось получить иконку приложения (например, package visibility на Android
                        // 11+ пропала после того, как уведомление было открыто/смахнуто) — дефолтная заглушка.
                        Icon(Icons.Filled.Apps, contentDescription = null, modifier = Modifier.size(40.dp))
                    }
                    if (!notification.isRead) {
                        Icon(
                            Icons.Filled.Circle,
                            contentDescription = "Непрочитано",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(12.dp)
                                .align(Alignment.TopEnd)
                                .clip(CircleShape),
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
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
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
                    DropdownMenuItem(
                        text = { Text("Поменять классификацию") },
                        leadingIcon = { Icon(Icons.Filled.Tune, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onReclassifyClick()
                        },
                    )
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
            if (item.isPinned) {
                Icon(
                    Icons.Filled.TouchApp,
                    contentDescription = "Классифицировано вручную",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun ReclassifyDialog(item: NotificationListItem, onSelect: (Priority?) -> Unit, onDismiss: () -> Unit) {
    val currentPriority = if (item.isPinned) item.priority else null
    val context = LocalContext.current
    val appLabel = remember(item.notification.packageName) {
        runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(item.notification.packageName, 0)).toString()
        }.getOrDefault(item.notification.packageName)
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
            Column(modifier = Modifier.padding(8.dp)) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = appLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 48.dp),
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterEnd)) {
                        Icon(Icons.Filled.Close, contentDescription = "Отмена")
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                    modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 20.dp, bottom = 8.dp),
                ) {
                    ReclassifyOption(
                        Icons.Filled.Inbox,
                        label = "Важное",
                        selected = currentPriority == Priority.IMPORTANT,
                        onClick = { onSelect(Priority.IMPORTANT) },
                    )
                    ReclassifyOption(
                        Icons.Filled.Archive,
                        label = "Общее",
                        selected = currentPriority == Priority.LOW,
                        onClick = { onSelect(Priority.LOW) },
                    )
                    ReclassifyOption(
                        Icons.Filled.Adjust,
                        label = "Авто",
                        selected = currentPriority == null,
                        onClick = { onSelect(null) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReclassifyOption(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick).padding(4.dp),
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(28.dp).padding(bottom = 4.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
        )
    }
}
