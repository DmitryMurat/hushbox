package com.hushbox.app.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.hushbox.app.BuildConfig
import com.hushbox.app.R
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.notification.LANGUAGE_EN
import com.hushbox.app.notification.LANGUAGE_RU
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.launch

private data class MainTab(val priority: Priority, val labelRes: Int, val icon: ImageVector)

private val TABS = listOf(
    MainTab(Priority.CRITICAL, R.string.tab_critical, Icons.Filled.Star),
    MainTab(Priority.IMPORTANT, R.string.tab_important, Icons.Filled.Inbox),
    MainTab(Priority.LOW, R.string.tab_low, Icons.Filled.Archive),
    MainTab(Priority.SYSTEM, R.string.tab_system, Icons.Filled.Shield),
)

/** Экраны, доступные из выезжающего бокового меню. */
private enum class Screen { MAIN, EVENT_STATS, APP_RULES, HISTORY, SETTINGS, DEBUG }

/** Название экрана — используется и как подпись пункта меню, и как заголовок TopAppBar. */
@Composable
private fun screenLabel(screen: Screen): String = when (screen) {
    Screen.MAIN -> stringResource(R.string.screen_main)
    Screen.EVENT_STATS -> stringResource(R.string.screen_event_stats)
    Screen.APP_RULES -> stringResource(R.string.screen_app_rules)
    Screen.HISTORY -> stringResource(R.string.screen_history)
    Screen.SETTINGS -> stringResource(R.string.screen_settings)
    Screen.DEBUG -> stringResource(R.string.screen_debug)
}

/** Навигационный каркас Фазы 4: 3 вкладки, каждая показывает уведомления, отфильтрованные по приоритету. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    initialPriority: Priority? = null,
    viewModel: NotificationListViewModel = hiltViewModel(),
) {
    val initialPage = remember(initialPriority) {
        initialPriority?.let { priority -> TABS.indexOfFirst { it.priority == priority } }?.takeIf { it >= 0 } ?: 0
    }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { TABS.size })
    val coroutineScope = rememberCoroutineScope()
    val selectedTab = TABS[pagerState.currentPage]
    var currentScreen by rememberSaveable { mutableStateOf(Screen.MAIN) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    // По умолчанию на вкладках видно только непрочитанное; переключатель в TopAppBar открывает
    // полный список, включая уже прочитанные — общий для всех трёх вкладок.
    var showAll by remember { mutableStateOf(false) }
    val processingEnabled by viewModel.processingEnabled.collectAsState()
    val criticalAppsProcessingEnabled by viewModel.criticalAppsProcessingEnabled.collectAsState()
    val whitelistProcessingEnabled by viewModel.whitelistProcessingEnabled.collectAsState()
    val autostartEnabled by viewModel.autostartEnabled.collectAsState()
    val appLanguage by viewModel.appLanguage.collectAsState()
    val activity = LocalContext.current as? Activity
    var showDisableConfirm by remember { mutableStateOf(false) }
    var showClearDataConfirm by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var rulePrefill by remember { mutableStateOf<RulePrefill?>(null) }

    // Без этого системная кнопка "Назад" на вложенном экране закрывает Activity целиком вместо
    // возврата на главный экран — currentScreen не участвует в системном back stack сам по себе.
    BackHandler(enabled = currentScreen != Screen.MAIN) { currentScreen = Screen.MAIN }

    // BoxWithConstraints — чтобы знать ширину экрана и положить оверлей закрытия по тапу
    // (см. ниже) точно в область справа от бокового меню, а не поверх него самого.
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    ModalNavigationDrawer(
        modifier = Modifier.fillMaxSize(),
        drawerState = drawerState,
        gesturesEnabled = false,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.fillMaxWidth(0.75f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(16.dp),
                ) {
                    // Зелёный/красный шарик — состояние перехвата уведомлений. Тап выключения требует
                    // подтверждения (необратимо теряет входящие, пока пользователь не включит обратно),
                    // тап включения применяется сразу.
                    Text(
                        text = if (processingEnabled) "🟢" else "🔴",
                        modifier = Modifier.clickable {
                            if (processingEnabled) showDisableConfirm = true else viewModel.setProcessingEnabled(true)
                        },
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                NavigationDrawerItem(
                    label = { Text(screenLabel(Screen.MAIN)) },
                    icon = { Icon(Icons.Filled.Notifications, contentDescription = null) },
                    selected = currentScreen == Screen.MAIN,
                    onClick = {
                        currentScreen = Screen.MAIN
                        coroutineScope.launch { drawerState.close() }
                    },
                )
                // Пункт "Статистика" скрыт из меню (экран и логика остаются нетронутыми).
                // NavigationDrawerItem(
                //     label = { Text(screenLabel(Screen.EVENT_STATS)) },
                //     icon = { Icon(Icons.Filled.BarChart, contentDescription = null) },
                //     selected = currentScreen == Screen.EVENT_STATS,
                //     onClick = {
                //         currentScreen = Screen.EVENT_STATS
                //         coroutineScope.launch { drawerState.close() }
                //     },
                // )
                NavigationDrawerItem(
                    label = { Text(screenLabel(Screen.APP_RULES)) },
                    icon = { Icon(Icons.AutoMirrored.Filled.Rule, contentDescription = null) },
                    selected = currentScreen == Screen.APP_RULES,
                    onClick = {
                        currentScreen = Screen.APP_RULES
                        coroutineScope.launch { drawerState.close() }
                    },
                )
                NavigationDrawerItem(
                    label = { Text(screenLabel(Screen.HISTORY)) },
                    icon = { Icon(Icons.Filled.History, contentDescription = null) },
                    selected = currentScreen == Screen.HISTORY,
                    onClick = {
                        currentScreen = Screen.HISTORY
                        coroutineScope.launch { drawerState.close() }
                    },
                )
                NavigationDrawerItem(
                    label = { Text(screenLabel(Screen.SETTINGS)) },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    selected = currentScreen == Screen.SETTINGS,
                    onClick = {
                        currentScreen = Screen.SETTINGS
                        coroutineScope.launch { drawerState.close() }
                    },
                )
                // Debug-сборка/скрытый пункт меню (docs/PLAN.md, Фаза 4 P2) — доступ к debug-экрану
                // с полным списком (приоритет/affinity/reasons всегда видимы), не для конечного пользователя.
                if (BuildConfig.DEBUG) {
                    NavigationDrawerItem(
                        label = { Text(screenLabel(Screen.DEBUG)) },
                        icon = { Icon(Icons.Filled.BugReport, contentDescription = null) },
                        selected = currentScreen == Screen.DEBUG,
                        onClick = {
                            currentScreen = Screen.DEBUG
                            coroutineScope.launch { drawerState.close() }
                        },
                    )
                }
            }
        },
    ) {
        when (currentScreen) {
            Screen.EVENT_STATS -> {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text(screenLabel(Screen.EVENT_STATS)) },
                            navigationIcon = {
                                IconButton(onClick = { coroutineScope.launch { drawerState.open() } }) {
                                    Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.cd_menu))
                                }
                            },
                        )
                    },
                ) { paddingValues ->
                    Box(modifier = Modifier.padding(paddingValues).fillMaxSize()) {
                        Text(
                            text = stringResource(R.string.screen_in_development),
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
            Screen.APP_RULES -> {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text(screenLabel(Screen.APP_RULES)) },
                            navigationIcon = {
                                IconButton(onClick = { coroutineScope.launch { drawerState.open() } }) {
                                    Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.cd_menu))
                                }
                            },
                        )
                    },
                ) { paddingValues ->
                    RulesScreen(
                        modifier = Modifier.padding(paddingValues),
                        prefill = rulePrefill,
                        onPrefillConsumed = { rulePrefill = null },
                    )
                }
            }
            Screen.HISTORY -> {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text(screenLabel(Screen.HISTORY)) },
                            navigationIcon = {
                                IconButton(onClick = { coroutineScope.launch { drawerState.open() } }) {
                                    Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.cd_menu))
                                }
                            },
                        )
                    },
                ) { paddingValues ->
                    NotificationHistoryScreen(
                        modifier = Modifier.padding(paddingValues),
                        onCreateRule = { item ->
                            rulePrefill = RulePrefill(item.notification.packageName, item.channelId ?: AppRuleEntity.ALL_CHANNELS_ID)
                            currentScreen = Screen.APP_RULES
                        },
                    )
                }
            }
            Screen.SETTINGS -> {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text(screenLabel(Screen.SETTINGS)) },
                            navigationIcon = {
                                IconButton(onClick = { coroutineScope.launch { drawerState.open() } }) {
                                    Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.cd_menu))
                                }
                            },
                        )
                    },
                ) { paddingValues ->
                    Column(modifier = Modifier.padding(paddingValues).fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showLanguageDialog = true }
                                .padding(16.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_language_title),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = if (appLanguage == LANGUAGE_RU) {
                                    stringResource(R.string.language_russian)
                                } else {
                                    stringResource(R.string.language_english)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 16.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_autostart_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(R.string.settings_autostart_description),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            Switch(
                                checked = autostartEnabled,
                                onCheckedChange = { viewModel.setAutostartEnabled(it) },
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 16.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_critical_apps_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(R.string.settings_critical_apps_description),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            Switch(
                                checked = criticalAppsProcessingEnabled,
                                onCheckedChange = { viewModel.setCriticalAppsProcessingEnabled(it) },
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 16.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_whitelist_title),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(R.string.settings_whitelist_description),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            Switch(
                                checked = whitelistProcessingEnabled,
                                onCheckedChange = { viewModel.setWhitelistProcessingEnabled(it) },
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showClearDataConfirm = true }
                                .padding(16.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_clear_data_title),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = stringResource(R.string.settings_clear_data_description),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
            Screen.DEBUG -> {
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text(screenLabel(Screen.DEBUG)) },
                            navigationIcon = {
                                IconButton(onClick = { coroutineScope.launch { drawerState.open() } }) {
                                    Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.cd_menu))
                                }
                            },
                        )
                    },
                ) { paddingValues ->
                    NotificationListScreen(modifier = Modifier.padding(paddingValues))
                }
            }
            Screen.MAIN -> {
                // Читаем здесь, а не в начале MainScreen: поток обновляется на каждое входящее
                // уведомление, и чтение на верхнем уровне перезапускало бы рекомпозицию всего
                // экрана целиком (включая боковое меню), из-за чего тап по пункту меню иногда
                // не срабатывал с первого раза.
                val notifications by viewModel.notifications.collectAsState()
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text(screenLabel(Screen.MAIN)) },
                            navigationIcon = {
                                IconButton(onClick = { coroutineScope.launch { drawerState.open() } }) {
                                    Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.cd_menu))
                                }
                            },
                            actions = {
                                IconButton(onClick = { viewModel.markAllRead(selectedTab.priority) }) {
                                    Icon(Icons.Filled.DoneAll, contentDescription = stringResource(R.string.cd_mark_all_read))
                                }
                                IconButton(onClick = { showAll = !showAll }) {
                                    Icon(
                                        if (showAll) ImageVector.vectorResource(R.drawable.ic_notifications_unread) else Icons.Filled.Notifications,
                                        contentDescription = if (showAll) stringResource(R.string.cd_show_unread_only) else stringResource(R.string.cd_show_all),
                                    )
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
                                    icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                                    label = { Text(stringResource(tab.labelRes)) },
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
                            },
                            onReclassify = { item, priority -> viewModel.correctPriority(item, priority) },
                            onRevert = { item -> viewModel.revertCorrection(item) },
                            onDelete = { item -> viewModel.delete(item) },
                            onCreateRule = { item ->
                                rulePrefill = RulePrefill(item.notification.packageName, item.channelId ?: AppRuleEntity.ALL_CHANNELS_ID)
                                currentScreen = Screen.APP_RULES
                            },
                        )
                    }
                }
            }
        }
    }
    // gesturesEnabled = false у ModalNavigationDrawer отключает не только жест свайпа
    // (конфликтующий со свайпом HorizontalPager), но заодно и штатное закрытие по тапу
    // на затемнённую область — эти два поведения у Material3 завязаны на один флаг.
    // Свой оверлей внутри content() не сработал: встроенный Scrim рисуется поверх content
    // и перехватывает тап раньше, чем он доходит до нашего Box. Поэтому оверлей размещён
    // сиблингом ПОСЛЕ ModalNavigationDrawer (выше Scrim по z), но ограничен областью справа
    // от меню (0.75 ширины экрана — ширина ModalDrawerSheet), чтобы не блокировать сами
    // пункты меню.
    if (drawerState.isOpen) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(maxWidth * 0.25f)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { coroutineScope.launch { drawerState.close() } },
        )
    }
    }

    if (showDisableConfirm) {
        AlertDialog(
            onDismissRequest = { showDisableConfirm = false },
            title = { Text(stringResource(R.string.dialog_disable_processing_title)) },
            text = {
                Text(stringResource(R.string.dialog_disable_processing_text))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setProcessingEnabled(false)
                        showDisableConfirm = false
                    },
                ) {
                    Text(stringResource(R.string.action_disable))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisableConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showClearDataConfirm) {
        AlertDialog(
            onDismissRequest = { showClearDataConfirm = false },
            title = { Text(stringResource(R.string.dialog_clear_data_title)) },
            text = {
                Text(stringResource(R.string.dialog_clear_data_text))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllData()
                        showClearDataConfirm = false
                    },
                ) {
                    Text(stringResource(R.string.action_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDataConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            title = { Text(stringResource(R.string.settings_language_title)) },
            text = {
                Column {
                    listOf(
                        LANGUAGE_EN to R.string.language_english,
                        LANGUAGE_RU to R.string.language_russian,
                    ).forEach { (language, labelRes) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showLanguageDialog = false
                                    if (language != appLanguage) {
                                        viewModel.setAppLanguage(language)
                                        activity?.recreate()
                                    }
                                },
                        ) {
                            RadioButton(
                                selected = appLanguage == language,
                                onClick = {
                                    showLanguageDialog = false
                                    if (language != appLanguage) {
                                        viewModel.setAppLanguage(language)
                                        activity?.recreate()
                                    }
                                },
                            )
                            Text(stringResource(labelRes))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguageDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}
