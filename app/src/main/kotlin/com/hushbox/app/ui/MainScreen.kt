package com.hushbox.app.ui

import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.hushbox.app.BuildConfig
import com.hushbox.app.R
import com.hushbox.app.ui.nav.HushboxDestinations
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** Название экрана — используется и как подпись пункта меню, и как заголовок TopAppBar. */
@Composable
private fun screenLabel(route: String): String = when (route) {
    HushboxDestinations.MAIN -> stringResource(R.string.screen_main)
    HushboxDestinations.EVENT_STATS -> stringResource(R.string.screen_event_stats)
    HushboxDestinations.APP_RULES -> stringResource(R.string.screen_app_rules)
    HushboxDestinations.HISTORY -> stringResource(R.string.screen_history)
    HushboxDestinations.FAVORITES -> stringResource(R.string.screen_favorites)
    HushboxDestinations.SETTINGS -> stringResource(R.string.screen_settings)
    HushboxDestinations.DEBUG -> stringResource(R.string.screen_debug)
    HushboxDestinations.ABOUT -> stringResource(R.string.screen_about)
    HushboxDestinations.FEEDBACK -> stringResource(R.string.screen_feedback)
    else -> ""
}

/** Навигационный каркас Фазы 4: боковое меню + Navigation-Compose поверх экранов, каждый из
 * которых — либо главный список с вкладками по приоритету, либо один из вспомогательных экранов. */
@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    launchTarget: LaunchTarget? = null,
    onLaunchTargetConsumed: () -> Unit = {},
    feedViewModel: NotificationFeedViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    backupViewModel: BackupViewModel = hiltViewModel(),
    mainViewModel: MainViewModel = hiltViewModel(),
) {
    val navController = rememberNavController()
    // Захватываем маршрут только на момент первой композиции: launchTarget может измениться
    // позже (см. LaunchedEffect ниже) — в NavHost это должен передаваться как стартовый экран
    // графа, а не как повод обновлять startDestination повторно (Navigation-Compose этого не умеет).
    val startRoute = remember { launchTarget?.route ?: HushboxDestinations.MAIN }
    val coroutineScope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val processingEnabled by settingsViewModel.processingEnabled.collectAsState()
    var showDisableConfirm by rememberSaveable { mutableStateOf(false) }

    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route

    // Открытие из шторки (см. MainActivity.resolveLaunchTarget) может указывать не на MAIN
    // (последним открытым экраном мог быть, например, «Настройки») — если решение пришло уже
    // после первой композиции NavHost (запрос к БД асинхронный), переключаемся на него явно,
    // тем же паттерном popUpTo, что и navigateFromDrawer.
    // launchTarget — одноразовый сигнал: применили (навигация + запись вкладки) и тут же просим
    // MainActivity сбросить его в null. Иначе launchTarget?.priority ниже в composable(MAIN)
    // навсегда перебивал бы mainViewModel.lastTabPriority при каждом возврате на экран в течение
    // всей сессии Activity, даже после того как пользователь сам переключил вкладку.
    LaunchedEffect(launchTarget) {
        val target = launchTarget ?: return@LaunchedEffect
        target.priority?.let { mainViewModel.recordTab(it) }
        if (target.route != currentRoute) {
            navController.navigate(target.route) {
                popUpTo(navController.graph.id) { inclusive = true }
                launchSingleTop = true
            }
        }
        onLaunchTargetConsumed()
    }

    // Запоминаем каждый показанный экран — используется при следующем открытии из шторки,
    // если на тот момент не окажется непрочитанных «Скрытых».
    // drop(1) пропускает начальное значение currentRoute при первой композиции — иначе при
    // каждом холодном старте (startDestination всегда MAIN) эффект тут же перезаписывал бы
    // ранее сохранённый маршрут (например, «История») значением MAIN, хотя пользователь
    // туда не переходил.
    LaunchedEffect(navController) {
        snapshotFlow { currentBackStackEntry?.destination?.route }
            .filterNotNull()
            .drop(1)
            .collect { route -> mainViewModel.recordRoute(route) }
    }

    // Уход приложения в фон (переключение на другое приложение, домашний экран) —
    // открытое меню нужно закрыть, чтобы оно не осталось открытым при возврате.
    val lifecycleOwner = LocalLifecycleOwner.current
    val drawerStateHolder = rememberUpdatedState(drawerState)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                coroutineScope.launch { drawerStateHolder.value.close() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // popUpTo(graph.id, inclusive = true) полностью очищает стек навигации перед каждым
    // переходом — в нём всегда ровно один экран. Иначе «Назад» с любого вторичного экрана
    // либо возвращал бы на MAIN («Уведомления») вместо выхода из приложения, либо (если
    // чистить только до MAIN, который после первого перехода уже не в стеке) переходы
    // между самими вторичными экранами копились бы в истории.
    fun navigateFromDrawer(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
        coroutineScope.launch { drawerState.close() }
    }

    fun openFeedback() {
        navController.navigate(HushboxDestinations.FEEDBACK)
    }

    // BoxWithConstraints — чтобы знать ширину экрана и положить оверлей закрытия по тапу
    // (см. ниже) точно в область справа от бокового меню, а не поверх него самого.
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    ModalNavigationDrawer(
        modifier = Modifier.fillMaxSize(),
        drawerState = drawerState,
        gesturesEnabled = false,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.fillMaxWidth(0.8f)) {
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
                            if (processingEnabled) showDisableConfirm = true else settingsViewModel.setProcessingEnabled(true)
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
                    label = { Text(screenLabel(HushboxDestinations.MAIN)) },
                    icon = { Icon(Icons.Filled.Notifications, contentDescription = null) },
                    selected = currentRoute == HushboxDestinations.MAIN,
                    onClick = { navigateFromDrawer(HushboxDestinations.MAIN) },
                )
                NavigationDrawerItem(
                    label = { Text(screenLabel(HushboxDestinations.FAVORITES)) },
                    icon = { Icon(Icons.Filled.Star, contentDescription = null) },
                    selected = currentRoute == HushboxDestinations.FAVORITES,
                    onClick = { navigateFromDrawer(HushboxDestinations.FAVORITES) },
                )
                NavigationDrawerItem(
                    label = { Text(screenLabel(HushboxDestinations.EVENT_STATS)) },
                    icon = { Icon(Icons.Filled.BarChart, contentDescription = null) },
                    selected = currentRoute == HushboxDestinations.EVENT_STATS,
                    onClick = { navigateFromDrawer(HushboxDestinations.EVENT_STATS) },
                )
                NavigationDrawerItem(
                    label = { Text(screenLabel(HushboxDestinations.APP_RULES)) },
                    icon = { Icon(Icons.Filled.Checklist, contentDescription = null) },
                    selected = currentRoute == HushboxDestinations.APP_RULES,
                    onClick = { navigateFromDrawer(HushboxDestinations.APP_RULES) },
                )
                NavigationDrawerItem(
                    label = { Text(screenLabel(HushboxDestinations.HISTORY)) },
                    icon = { Icon(Icons.Filled.History, contentDescription = null) },
                    selected = currentRoute == HushboxDestinations.HISTORY,
                    onClick = { navigateFromDrawer(HushboxDestinations.HISTORY) },
                )
                NavigationDrawerItem(
                    label = { Text(screenLabel(HushboxDestinations.SETTINGS)) },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    selected = currentRoute == HushboxDestinations.SETTINGS,
                    onClick = { navigateFromDrawer(HushboxDestinations.SETTINGS) },
                )
                // Debug-сборка/скрытый пункт меню (docs/PLAN.md, Фаза 4 P2) — доступ к debug-экрану
                // с полным списком (приоритет/affinity/reasons всегда видимы), не для конечного пользователя.
                if (BuildConfig.DEBUG) {
                    NavigationDrawerItem(
                        label = { Text(screenLabel(HushboxDestinations.DEBUG)) },
                        icon = { Icon(Icons.Filled.BugReport, contentDescription = null) },
                        selected = currentRoute == HushboxDestinations.DEBUG,
                        onClick = { navigateFromDrawer(HushboxDestinations.DEBUG) },
                    )
                }
                NavigationDrawerItem(
                    label = { Text(screenLabel(HushboxDestinations.ABOUT)) },
                    icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                    selected = currentRoute == HushboxDestinations.ABOUT,
                    onClick = { navigateFromDrawer(HushboxDestinations.ABOUT) },
                )
            }
        },
    ) {
        NavHost(
            navController = navController,
            startDestination = startRoute,
            enterTransition = { slideInHorizontally(initialOffsetX = { it / 4 }) + fadeIn() },
            exitTransition = { fadeOut() },
            popEnterTransition = { fadeIn() },
            popExitTransition = { slideOutHorizontally(targetOffsetX = { it / 4 }) + fadeOut() },
        ) {
            composable(HushboxDestinations.MAIN) {
                HomeTabsScreen(
                    viewModel = feedViewModel,
                    initialPriority = launchTarget?.priority ?: mainViewModel.lastTabPriority,
                    onTabSelected = { priority -> mainViewModel.recordTab(priority) },
                    onMenuClick = { coroutineScope.launch { drawerState.open() } },
                )
            }
            composable(HushboxDestinations.EVENT_STATS) {
                ScreenScaffold(
                    title = screenLabel(HushboxDestinations.EVENT_STATS),
                    onMenuClick = { coroutineScope.launch { drawerState.open() } },
                ) { paddingValues ->
                    EventStatsScreen(modifier = Modifier.padding(paddingValues))
                }
            }
            composable(HushboxDestinations.APP_RULES) {
                val snackbarHostState = remember { SnackbarHostState() }
                ScreenScaffold(
                    title = screenLabel(HushboxDestinations.APP_RULES),
                    onMenuClick = { coroutineScope.launch { drawerState.open() } },
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                ) { paddingValues ->
                    RulesScreen(
                        modifier = Modifier.padding(paddingValues),
                        snackbarHostState = snackbarHostState,
                    )
                }
            }
            composable(HushboxDestinations.HISTORY) {
                val snackbarHostState = remember { SnackbarHostState() }
                ScreenScaffold(
                    title = screenLabel(HushboxDestinations.HISTORY),
                    onMenuClick = { coroutineScope.launch { drawerState.open() } },
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                ) { paddingValues ->
                    HistoryScreen(
                        modifier = Modifier.padding(paddingValues),
                        snackbarHostState = snackbarHostState,
                    )
                }
            }
            composable(HushboxDestinations.FAVORITES) {
                val snackbarHostState = remember { SnackbarHostState() }
                ScreenScaffold(
                    title = screenLabel(HushboxDestinations.FAVORITES),
                    onMenuClick = { coroutineScope.launch { drawerState.open() } },
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                ) { paddingValues ->
                    FavoritesScreen(
                        modifier = Modifier.padding(paddingValues),
                        snackbarHostState = snackbarHostState,
                    )
                }
            }
            composable(HushboxDestinations.SETTINGS) {
                SettingsScreen(
                    viewModel = settingsViewModel,
                    backupViewModel = backupViewModel,
                    onMenuClick = { coroutineScope.launch { drawerState.open() } },
                )
            }
            composable(HushboxDestinations.DEBUG) {
                ScreenScaffold(
                    title = screenLabel(HushboxDestinations.DEBUG),
                    onMenuClick = { coroutineScope.launch { drawerState.open() } },
                ) { paddingValues ->
                    NotificationListScreen(modifier = Modifier.padding(paddingValues))
                }
            }
            composable(HushboxDestinations.ABOUT) {
                ScreenScaffold(
                    title = screenLabel(HushboxDestinations.ABOUT),
                    onMenuClick = { coroutineScope.launch { drawerState.open() } },
                ) { paddingValues ->
                    AboutScreen(paddingValues = paddingValues, onFeedbackClick = { openFeedback() })
                }
            }
            composable(HushboxDestinations.FEEDBACK) {
                FeedbackScreen(
                    onMenuClick = { coroutineScope.launch { drawerState.open() } },
                    onFeedbackSent = { navController.popBackStack() },
                )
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
    // Условие завязано на targetValue (командное состояние, меняется мгновенно при вызове
    // open()/close()), а не на isOpen/currentValue (осевшее состояние, отстаёт до конца
    // анимации) — иначе тап по оверлею во время анимации открытия не находил в композиции
    // ещё не появившийся Box.
    if (drawerState.targetValue == DrawerValue.Open) {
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

    // NavController при каждой навигации переустанавливает свой OnBackPressedCallback и
    // тем самым становится самым «свежим» в диспетчере (последний добавленный обрабатывает
    // «Назад» первым) — поэтому обычный BackHandler(enabled = drawerState.isOpen), однажды
    // зарегистрированный, после первого перехода по меню перестаёт иметь приоритет и «Назад»
    // откатывает навигацию вместо закрытия меню. Регистрируем колбэк заново при каждом
    // открытии меню — тогда он гарантированно оказывается новее, чем колбэк NavController.
    // Условие — по targetValue, а не isOpen, по той же причине, что и у оверлея выше:
    // иначе «Назад», нажатая во время анимации открытия, не находила ещё не
    // зарегистрированный колбэк.
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    DisposableEffect(drawerState.targetValue, backDispatcher, lifecycleOwner) {
        if (drawerState.targetValue == DrawerValue.Open && backDispatcher != null) {
            val callback = object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    coroutineScope.launch { drawerState.close() }
                }
            }
            backDispatcher.addCallback(lifecycleOwner, callback)
            onDispose { callback.remove() }
        } else {
            onDispose { }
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
                        settingsViewModel.setProcessingEnabled(false)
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
}
