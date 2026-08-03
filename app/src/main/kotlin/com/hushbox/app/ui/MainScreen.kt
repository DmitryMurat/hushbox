package com.hushbox.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Handyman
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import com.hushbox.app.BuildConfig
import com.hushbox.app.notification.Priority

private data class MainTab(val priority: Priority, val label: String, val icon: ImageVector)

private val TABS = listOf(
    MainTab(Priority.CRITICAL, "Критичные", Icons.Filled.Star),
    MainTab(Priority.IMPORTANT, "Важные", Icons.Filled.Notifications),
    MainTab(Priority.LOW, "Дайджест", Icons.Filled.Inbox),
)

/** Навигационный каркас Фазы 4: 3 вкладки, каждая показывает уведомления, отфильтрованные по приоритету. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    viewModel: NotificationListViewModel = hiltViewModel(),
) {
    var selectedTab by remember { mutableStateOf(TABS.first()) }
    var showDebugScreen by remember { mutableStateOf(false) }
    val notifications by viewModel.notifications.collectAsState()
    val context = LocalContext.current

    // Без этого системная кнопка "Назад" на debug-экране закрывает Activity целиком вместо
    // возврата на главный экран — showDebugScreen не участвует в системном back stack сам по себе.
    BackHandler(enabled = showDebugScreen) { showDebugScreen = false }

    if (showDebugScreen) {
        Scaffold(
            modifier = modifier,
            topBar = {
                TopAppBar(
                    title = { Text("Debug") },
                    navigationIcon = {
                        IconButton(onClick = { showDebugScreen = false }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                        }
                    },
                )
            },
        ) { paddingValues ->
            NotificationListScreen(modifier = Modifier.padding(paddingValues))
        }
        return
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            // Debug-сборка/скрытый пункт меню (docs/PLAN.md, Фаза 4 P2) — доступ к debug-экрану
            // с полным списком (приоритет/affinity/reasons всегда видимы), не для конечного пользователя.
            if (BuildConfig.DEBUG) {
                TopAppBar(
                    title = { Text("Hushbox") },
                    actions = {
                        IconButton(onClick = { showDebugScreen = true }) {
                            Icon(Icons.Filled.Handyman, contentDescription = "Debug-экран")
                        }
                    },
                )
            }
        },
        bottomBar = {
            NavigationBar {
                TABS.forEach { tab ->
                    NavigationBarItem(
                        selected = tab == selectedTab,
                        onClick = { selectedTab = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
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
