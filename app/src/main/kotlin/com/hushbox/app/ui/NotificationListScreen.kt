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
import com.hushbox.app.data.local.NotificationEntity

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
                items(items = notifications, key = { notification -> notification.id }) { notification ->
                    NotificationRow(notification)
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(notification: NotificationEntity) {
    Column(modifier = Modifier.padding(16.dp)) {
        Text(text = notification.packageName, style = MaterialTheme.typography.labelMedium)
        Text(text = notification.title ?: "(без заголовка)", style = MaterialTheme.typography.titleMedium)
        Text(text = notification.text ?: "(без текста)", style = MaterialTheme.typography.bodyMedium)
    }
}
