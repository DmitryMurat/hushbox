package com.hushbox.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hushbox.app.notification.Priority

private fun emptyStateText(priority: Priority): String = when (priority) {
    Priority.CRITICAL -> "Нет критичных уведомлений."
    Priority.IMPORTANT -> "Нет важных уведомлений."
    Priority.LOW -> "Дайджест пуст."
}

/**
 * Реальный экран вкладки — в отличие от debug-экрана ([NotificationListScreen], который
 * остаётся отдельно для разработки Фаз 5-6), показывает только отфильтрованные по приоритету
 * уведомления.
 */
@Composable
fun TabNotificationScreen(
    priority: Priority,
    items: List<NotificationListItem>,
    modifier: Modifier = Modifier,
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
            LazyColumn {
                items(items = filtered, key = { item -> item.notification.id }) { item ->
                    TabNotificationRow(item)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun TabNotificationRow(item: NotificationListItem) {
    val notification = item.notification
    Column(modifier = Modifier.padding(16.dp)) {
        Text(text = notification.title ?: "(без заголовка)", style = MaterialTheme.typography.titleMedium)
        Text(text = notification.text ?: "(без текста)", style = MaterialTheme.typography.bodyMedium)
    }
}
