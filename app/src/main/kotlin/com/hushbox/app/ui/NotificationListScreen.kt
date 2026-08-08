package com.hushbox.app.ui

import android.app.NotificationManager
import android.content.pm.ApplicationInfo
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.hushbox.app.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationListScreen(
    modifier: Modifier = Modifier,
    viewModel: NotificationFeedViewModel = hiltViewModel(),
) {
    val notifications by viewModel.debugNotifications.collectAsState()
    val distinctPackages by viewModel.availableHistoryPackages.collectAsState()
    var query by remember { mutableStateOf("") }
    var selectedPackage by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    val filteredNotifications = remember(notifications, query, selectedPackage) {
        NotificationFeedViewModel.filterDebugNotifications(notifications, query, selectedPackage)
    }

    rememberFilterScrollReset(
        listState = listState,
        query = query,
        selectedPackage = selectedPackage,
        itemCount = { filteredNotifications.size },
    )

    Column(modifier = modifier.fillMaxSize()) {
        NotificationFilterBar(
            query = query,
            onQueryChange = { query = it },
            availableApps = distinctPackages,
            selectedPackage = selectedPackage,
            onPackageSelected = { selectedPackage = it },
        )

        Surface(modifier = Modifier.fillMaxSize()) {
            if (filteredNotifications.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.HourglassEmpty,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.debug_no_notifications),
                            modifier = Modifier.padding(top = 12.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                LazyColumn(state = listState) {
                    items(items = filteredNotifications, key = { item -> item.notification.id }) { item ->
                        NotificationRow(item)
                        HorizontalDivider()
                    }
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
    val context = LocalContext.current
    Column(modifier = Modifier.padding(16.dp)) {
        Text(
            text = notification.packageName,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Normal,
        )
        Text(
            text = stringResource(
                R.string.debug_category_importance,
                item.appCategory.categoryLabel(context),
                item.channelImportance.importanceLabel(context),
            ),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Normal,
        )
        Text(
            text = stringResource(R.string.debug_posted_at, postedAtText),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Normal,
        )
        Text(
            text = stringResource(R.string.debug_channel, item.channelId ?: stringResource(R.string.debug_channel_unknown)),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Normal,
        )
        Text(
            text = notification.title ?: stringResource(R.string.notification_no_title),
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(text = notification.text ?: stringResource(R.string.notification_no_text), style = MaterialTheme.typography.bodyMedium)
        Text(
            text = stringResource(R.string.debug_score_at_post, notification.score.format()),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Normal,
        )
        if (item.removalReasonLabel != null) {
            Text(
                text = stringResource(R.string.debug_action, item.removalReasonLabel),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Normal,
            )
        }
        item.reasons.forEach { reason ->
            Text(text = reason, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun Int?.categoryLabel(context: android.content.Context): String = when (this) {
    null -> context.getString(R.string.debug_category_unknown)
    ApplicationInfo.CATEGORY_UNDEFINED -> context.getString(R.string.debug_category_undefined)
    ApplicationInfo.CATEGORY_GAME -> context.getString(R.string.debug_category_game)
    ApplicationInfo.CATEGORY_AUDIO -> context.getString(R.string.debug_category_audio)
    ApplicationInfo.CATEGORY_VIDEO -> context.getString(R.string.debug_category_video)
    ApplicationInfo.CATEGORY_IMAGE -> context.getString(R.string.debug_category_image)
    ApplicationInfo.CATEGORY_SOCIAL -> context.getString(R.string.debug_category_social)
    ApplicationInfo.CATEGORY_NEWS -> context.getString(R.string.debug_category_news)
    ApplicationInfo.CATEGORY_MAPS -> context.getString(R.string.debug_category_maps)
    ApplicationInfo.CATEGORY_PRODUCTIVITY -> context.getString(R.string.debug_category_productivity)
    ApplicationInfo.CATEGORY_ACCESSIBILITY -> context.getString(R.string.debug_category_accessibility)
    else -> context.getString(R.string.debug_category_other, this)
}

private fun Int?.importanceLabel(context: android.content.Context): String = when (this) {
    null -> context.getString(R.string.debug_importance_unknown)
    NotificationManager.IMPORTANCE_UNSPECIFIED -> context.getString(R.string.debug_importance_unspecified)
    NotificationManager.IMPORTANCE_NONE -> context.getString(R.string.debug_importance_none)
    NotificationManager.IMPORTANCE_MIN -> context.getString(R.string.debug_importance_min)
    NotificationManager.IMPORTANCE_LOW -> context.getString(R.string.debug_importance_low)
    NotificationManager.IMPORTANCE_DEFAULT -> context.getString(R.string.debug_importance_default)
    NotificationManager.IMPORTANCE_HIGH -> context.getString(R.string.debug_importance_high)
    NotificationManager.IMPORTANCE_MAX -> context.getString(R.string.debug_importance_max)
    else -> context.getString(R.string.debug_importance_other, this)
}

private fun Double?.format(): String = if (this == null) "—" else "%.2f".format(this)
