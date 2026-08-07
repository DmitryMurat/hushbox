package com.hushbox.app.ui

import android.content.pm.ApplicationInfo
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel

@Composable
fun NotificationListScreen(
    modifier: Modifier = Modifier,
    viewModel: NotificationListViewModel = hiltViewModel(),
) {
    val notifications by viewModel.debugNotifications.collectAsState()

    Surface(modifier = modifier.fillMaxSize()) {
        if (notifications.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Уведомления пока отсутствуют",
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
            }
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
    val postedAtText = remember(notification.postedAt) {
        DateFormat.format("dd.MM.yyyy HH:mm:ss", notification.postedAt).toString()
    }
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = "${notification.packageName} · ${item.appCategory.categoryLabel()}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Normal,
        )
        Text(
            text = "время появления: $postedAtText",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Normal,
        )
        Text(
            text = "канал: ${item.channelId ?: "неизвестен"}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Normal,
        )
        Text(
            text = notification.title ?: "(без заголовка)",
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(text = notification.text ?: "(без текста)", style = MaterialTheme.typography.bodyMedium)
        Text(
            text = "близость значения: " + item.affinityScore.format(),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Normal,
        )
        Text(
            text = "вес на момент появления: " + notification.score.format(),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Normal,
        )
        if (item.removalReasonLabel != null) {
            Text(
                text = "действие: ${item.removalReasonLabel}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Normal,
            )
        }
        item.reasons.forEach { reason ->
            Text(text = reason, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun Int?.categoryLabel(): String = when (this) {
    null -> "неизвестно (приложение удалено)"
    ApplicationInfo.CATEGORY_UNDEFINED -> "не задана"
    ApplicationInfo.CATEGORY_GAME -> "игра"
    ApplicationInfo.CATEGORY_AUDIO -> "аудио"
    ApplicationInfo.CATEGORY_VIDEO -> "видео"
    ApplicationInfo.CATEGORY_IMAGE -> "изображения"
    ApplicationInfo.CATEGORY_SOCIAL -> "соцсеть"
    ApplicationInfo.CATEGORY_NEWS -> "новости"
    ApplicationInfo.CATEGORY_MAPS -> "карты"
    ApplicationInfo.CATEGORY_PRODUCTIVITY -> "продуктивность"
    ApplicationInfo.CATEGORY_ACCESSIBILITY -> "доступность"
    else -> "категория #$this"
}

private fun Double?.format(): String = if (this == null) "—" else "%.2f".format(this)
