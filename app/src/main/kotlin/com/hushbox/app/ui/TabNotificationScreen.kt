package com.hushbox.app.ui

import android.text.format.DateUtils
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.hushbox.app.notification.Priority

private fun emptyStateText(priority: Priority, showAll: Boolean): String = when {
    showAll && priority == Priority.CRITICAL -> "Нет критичных уведомлений"
    showAll && priority == Priority.IMPORTANT -> "Нет важных уведомлений"
    showAll && priority == Priority.LOW -> "Нет общих уведомлений"
    priority == Priority.CRITICAL -> "Нет непрочитанных критичных уведомлений"
    priority == Priority.IMPORTANT -> "Нет непрочитанных важных уведомлений"
    else -> "Нет непрочитанных общих уведомлений"
}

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
) {
    val filtered = items.filter { it.priority == priority && (showAll || !it.notification.isRead) }
    var reclassifyDialogFor by remember { mutableStateOf<NotificationListItem?>(null) }

    Surface(modifier = modifier.fillMaxSize()) {
        if (filtered.isEmpty()) {
            Text(
                text = emptyStateText(priority, showAll),
                modifier = Modifier.padding(24.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(all = 8.dp)) {
                items(items = filtered, key = { item -> item.notification.id }) { item ->
                    NotificationCard(
                        item,
                        onClick = { onCardClick(item) },
                        onReclassifyClick = { reclassifyDialogFor = item },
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
}

@Composable
private fun NotificationCard(item: NotificationListItem, onClick: () -> Unit, onReclassifyClick: () -> Unit) {
    val notification = item.notification
    val context = LocalContext.current
    val iconBitmap = remember(notification.packageName) {
        runCatching {
            context.packageManager.getApplicationIcon(notification.packageName).toBitmap().asImageBitmap()
        }.getOrNull()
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
                    if (iconBitmap != null) {
                        Image(bitmap = iconBitmap, contentDescription = null, modifier = Modifier.size(40.dp))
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
                Column(modifier = Modifier.padding(start = 12.dp, end = 32.dp).weight(1f)) {
                    Text(
                        text = notification.title ?: "(без заголовка)",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(text = relativeTime.toString(), style = MaterialTheme.typography.labelSmall)
                    Text(text = notification.text ?: "(без текста)", style = MaterialTheme.typography.bodyMedium)
                }
            }
            IconButton(onClick = onReclassifyClick, modifier = Modifier.align(Alignment.TopEnd)) {
                Icon(
                    Icons.Filled.Tune,
                    contentDescription = "Изменить важность",
                    tint = if (item.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ReclassifyDialog(item: NotificationListItem, onSelect: (Priority?) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Изменить важность") },
        text = {
            Column {
                Text(
                    "Приложение: ${item.notification.packageName}",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                ReclassifyOption("Критичное", onClick = { onSelect(Priority.CRITICAL) })
                ReclassifyOption("Важное", onClick = { onSelect(Priority.IMPORTANT) })
                ReclassifyOption("Общее", onClick = { onSelect(Priority.LOW) })
                ReclassifyOption("Автоматически", onClick = { onSelect(null) })
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun ReclassifyOption(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(label, modifier = Modifier.fillMaxWidth())
    }
}
