package com.hushbox.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.hilt.navigation.compose.hiltViewModel
import com.hushbox.app.BuildConfig
import com.hushbox.app.R
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.launch

private data class MainTab(val priority: Priority, val label: String, val icon: ImageVector)

private val TABS = listOf(
    MainTab(Priority.CRITICAL, "Критичные", Icons.Filled.Star),
    MainTab(Priority.IMPORTANT, "Важные", Icons.Filled.Inbox),
    MainTab(Priority.LOW, "Общие", Icons.Filled.Archive),
)

/** Навигационный каркас Фазы 4: 3 вкладки, каждая показывает уведомления, отфильтрованные по приоритету. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    viewModel: NotificationListViewModel = hiltViewModel(),
) {
    val pagerState = rememberPagerState(pageCount = { TABS.size })
    val coroutineScope = rememberCoroutineScope()
    val selectedTab = TABS[pagerState.currentPage]
    var showDebugScreen by remember { mutableStateOf(false) }
    var showSettingsMenu by remember { mutableStateOf(false) }
    var showClearConfirmation by remember { mutableStateOf(false) }
    // По умолчанию на вкладках видно только непрочитанное; переключатель в TopAppBar открывает
    // полный список, включая уже прочитанные — общий для всех трёх вкладок.
    var showAll by remember { mutableStateOf(false) }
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
                    title = { Text("Экран отладки") },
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
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { showAll = !showAll }) {
                        Icon(
                            if (showAll) ImageVector.vectorResource(R.drawable.ic_notifications_unread) else Icons.Filled.Notifications,
                            contentDescription = if (showAll) "Показать только непрочитанные" else "Показать все",
                        )
                    }
                    // Debug-сборка/скрытый пункт меню (docs/PLAN.md, Фаза 4 P2) — доступ к debug-экрану
                    // с полным списком (приоритет/affinity/reasons всегда видимы), не для конечного пользователя.
                    if (BuildConfig.DEBUG) {
                        Box {
                            IconButton(onClick = { showSettingsMenu = true }) {
                                Icon(Icons.Filled.Settings, contentDescription = "Настройки")
                            }
                            DropdownMenu(
                                expanded = showSettingsMenu,
                                onDismissRequest = { showSettingsMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Очистить список событий") },
                                    onClick = {
                                        showSettingsMenu = false
                                        showClearConfirmation = true
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Показать экран отладки") },
                                    onClick = {
                                        showSettingsMenu = false
                                        showDebugScreen = true
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                TABS.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = index == pagerState.currentPage,
                        onClick = {
                            coroutineScope.launch { pagerState.animateScrollToPage(index) }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { paddingValues ->
        HorizontalPager(
            state = pagerState,
            // Соседние вкладки остаются скомпонованными, чтобы свайп не пересобирал страницу
            // (и не запускал заново загрузку иконок/лейблов) прямо во время анимации.
            beyondViewportPageCount = 1,
            modifier = Modifier
                .padding(paddingValues)
                .fillMaxSize(),
        ) { page ->
            TabNotificationScreen(
                priority = TABS[page].priority,
                items = notifications,
                showAll = showAll,
                onCardClick = { item ->
                    viewModel.markRead(item)
                    launchApp(context, item.notification.packageName)
                },
                onReclassify = { packageName, priority ->
                    if (priority == null) {
                        viewModel.clearPinnedPriority(packageName)
                    } else {
                        viewModel.setPinnedPriority(packageName, priority)
                    }
                },
            )
        }
    }

    if (showClearConfirmation) {
        AlertDialog(
            onDismissRequest = { showClearConfirmation = false },
            title = { Text("Очистить список событий?") },
            text = { Text("Все события будут удалены на всех вкладках. Это действие нельзя отменить.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirmation = false
                        viewModel.clearAllEvents()
                    },
                ) {
                    Text("Очистить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirmation = false }) {
                    Text("Отмена")
                }
            },
        )
    }
}
