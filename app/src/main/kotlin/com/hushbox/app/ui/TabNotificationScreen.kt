package com.hushbox.app.ui

import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.hushbox.app.notification.Priority

private fun emptyStateText(priority: Priority): String = when (priority) {
    Priority.CRITICAL -> "Нет критичных уведомлений."
    Priority.IMPORTANT -> "Нет важных уведомлений."
    Priority.LOW -> "Дайджест пуст."
}

/**
 * Реальный экран вкладки — в отличие от debug-экрана ([NotificationListScreen], который
 * остаётся отдельно для разработки Фаз 5-6), показывает только отфильтрованные по приоритету
 * уведомления в виде карточек.
 */
@Composable
fun TabNotificationScreen(
    priority: Priority,
    items: List<NotificationListItem>,
    modifier: Modifier = Modifier,
    onCardClick: (NotificationListItem) -> Unit = {},
) {
    val filtered = items.filter { it.priority == priority }

    Surface(modifier = modifier.fillMaxSize()) {
        if (filtered.isEmpty()) {
            Text(
                text = emptyStateText(priority),
                modifier = Modifier.padding(24.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(all = 8.dp)) {
                items(items = filtered, key = { item -> item.notification.id }) { item ->
                    NotificationCard(item, onClick = { onCardClick(item) })
                }
            }
        }
    }
}

@Composable
private fun NotificationCard(item: NotificationListItem, onClick: () -> Unit) {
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
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            if (iconBitmap != null) {
                Image(bitmap = iconBitmap, contentDescription = null, modifier = Modifier.size(40.dp))
            }
            Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(text = notification.title ?: "(без заголовка)", style = MaterialTheme.typography.titleMedium)
                    Text(text = relativeTime.toString(), style = MaterialTheme.typography.labelSmall)
                }
                Text(text = notification.text ?: "(без текста)", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
