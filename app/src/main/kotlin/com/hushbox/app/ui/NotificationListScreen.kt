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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.hushbox.app.notification.Priority

@Composable
fun NotificationListScreen(
    modifier: Modifier = Modifier,
    viewModel: NotificationListViewModel = hiltViewModel(),
) {
    val notifications by viewModel.notifications.collectAsState()

    Surface(modifier = modifier.fillMaxSize()) {
        if (notifications.isEmpty()) {
            Text(
                text = "Уведомлений пока нет — они появятся здесь по мере поступления.",
                modifier = Modifier.padding(24.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            LazyColumn {
                items(items = notifications, key = { item -> item.notification.id }) { item ->
                    NotificationRow(item)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(item: NotificationListItem) {
    val notification = item.notification
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = "${notification.packageName} · ${item.priority.label()} · affinity=${item.affinityScore.format()}",
            style = MaterialTheme.typography.labelMedium,
        )
        Text(text = notification.title ?: "(без заголовка)", style = MaterialTheme.typography.titleMedium)
        Text(text = notification.text ?: "(без текста)", style = MaterialTheme.typography.bodyMedium)
        if (item.reasons.isNotEmpty()) {
            Text(
                text = "почему: " + item.reasons.joinToString(separator = "; "),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun Priority.label(): String = when (this) {
    Priority.CRITICAL -> "🔴 критичное"
    Priority.IMPORTANT -> "🟡 важное"
    Priority.LOW -> "🟢 второстепенное"
}

private fun Double?.format(): String = if (this == null) "—" else "%.2f".format(this)
