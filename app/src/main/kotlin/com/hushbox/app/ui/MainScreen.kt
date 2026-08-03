package com.hushbox.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import com.hushbox.app.notification.Priority

private data class MainTab(val priority: Priority, val label: String)

private val TABS = listOf(
    MainTab(Priority.CRITICAL, "Критичные"),
    MainTab(Priority.IMPORTANT, "Важные"),
    MainTab(Priority.LOW, "Дайджест"),
)

/** Навигационный каркас Фазы 4: 3 вкладки, каждая показывает уведомления, отфильтрованные по приоритету. */
@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    viewModel: NotificationListViewModel = hiltViewModel(),
) {
    var selectedTab by remember { mutableStateOf(TABS.first()) }
    val notifications by viewModel.notifications.collectAsState()
    val context = LocalContext.current

    Scaffold(
        modifier = modifier,
        bottomBar = {
            NavigationBar {
                TABS.forEach { tab ->
                    NavigationBarItem(
                        selected = tab == selectedTab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(Icons.Filled.Notifications, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { paddingValues ->
        TabNotificationScreen(
            priority = selectedTab.priority,
            items = notifications,
            modifier = Modifier.padding(paddingValues),
            onCardClick = { item ->
                viewModel.markRead(item)
                launchApp(context, item.notification.packageName)
            },
        )
    }
}
