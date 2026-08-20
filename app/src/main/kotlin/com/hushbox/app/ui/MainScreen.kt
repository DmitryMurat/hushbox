package com.hushbox.app.ui

import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.hushbox.app.BuildConfig
import com.hushbox.app.R
import com.hushbox.app.security.AppLockViewModel
import com.hushbox.app.ui.nav.HushboxDestination
import com.hushbox.app.ui.theme.Motion
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** Убирает верхний экран, только если под ним есть ещё хотя бы один — NavDisplay падает с
 * IllegalArgumentException на пустом backStack, а onBack может сработать повторно на стеке из
 * одного элемента (двойной вызов жеста "назад", predictive back, гонка с navigateFromDrawer,
 * где clear()+add() не атомарны). Вынесена из onBack отдельной функцией ради unit-теста. */
internal fun NavBackStack<NavKey>.popUnlessLast() {
    if (size > 1) removeLastOrNull()
}

/** Элементы backStack, с которых должна стартовать композиция, чтобы кнопка "Назад" на [this]
 * (если это подэкран, а не один из верхнеуровневых пунктов бокового меню) вела на его логического
 * родителя, а не оказывалась мёртвой ([popUnlessLast] намеренно не трогает стек из одного элемента
 * — иначе тот же класс краша, что чинили в [MainScreenBackStackTest]). Актуально при холодном
 * старте не с MAIN — например, после ввода PIN, когда [LaunchTarget.destination] восстановлен из
 * [LastScreenStore] и может указывать на любой когда-либо посещённый экран, включая подэкраны. */
internal fun HushboxDestination.withParentChain(): List<HushboxDestination> = when (this) {
    HushboxDestination.SettingsGeneral,
    HushboxDestination.SettingsNotifications,
    HushboxDestination.SettingsSecurity,
    -> listOf(HushboxDestination.Settings, this)
    HushboxDestination.Feedback -> listOf(HushboxDestination.About, this)
    else -> listOf(this)
}

/** Название экрана — используется и как подпись пункта меню, и как заголовок TopAppBar. */
@Composable
private fun screenLabel(destination: HushboxDestination): String = when (destination) {
    HushboxDestination.Main -> stringResource(R.string.screen_main)
    HushboxDestination.Statistics -> stringResource(R.string.screen_statistics)
    HushboxDestination.Rules -> stringResource(R.string.screen_rules)
    HushboxDestination.History -> stringResource(R.string.screen_history)
    HushboxDestination.Favorites -> stringResource(R.string.screen_favorites)
    HushboxDestination.Settings -> stringResource(R.string.screen_settings)
    HushboxDestination.SettingsGeneral -> stringResource(R.string.settings_general_title)
    HushboxDestination.SettingsNotifications -> stringResource(R.string.settings_notifications_title)
    HushboxDestination.SettingsSecurity -> stringResource(R.string.settings_security_title)
    HushboxDestination.Debug -> stringResource(R.string.screen_debug)
    HushboxDestination.About -> stringResource(R.string.screen_about)
    HushboxDestination.Feedback -> stringResource(R.string.screen_feedback)
}

/** Навигационный каркас: боковое меню + Navigation 3 поверх экранов, каждый из которых — либо
 * главный список с вкладками по приоритету, либо один из вспомогательных экранов. */
@Composable
fun MainScreen(
    modifier: Modifier = Modifier,
    launchTarget: LaunchTarget? = null,
    onLaunchTargetConsumed: () -> Unit = {},
    onRequestBiometricConfirmation: (onSuccess: () -> Unit) -> Unit = { onSuccess -> onSuccess() },
    feedViewModel: NotificationFeedViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    backupViewModel: BackupViewModel = hiltViewModel(),
    lockViewModel: AppLockViewModel = hiltViewModel(),
    mainViewModel: MainViewModel = hiltViewModel(),
) {
    // Захватываем экран только на момент первой композиции: launchTarget может измениться
    // позже (см. LaunchedEffect ниже) — в back stack это должен передаваться как стартовый экран,
    // а не как повод пересоздавать backStack повторно. Родительская цепочка (withParentChain) —
    // чтобы "Назад" с подэкрана вроде SettingsGeneral вёл на Settings, а не оказывался мёртвым.
    val initialBackStack = remember { (launchTarget?.destination ?: HushboxDestination.Main).withParentChain() }
    val backStack = rememberNavBackStack(*initialBackStack.toTypedArray())
    val coroutineScope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val processingEnabled by settingsViewModel.processingEnabled.collectAsState()
    var showDisableConfirm by rememberSaveable { mutableStateOf(false) }

    val currentDestination = backStack.lastOrNull() as? HushboxDestination

    // Порядок пунктов бокового меню (см. drawerContent ниже) — задаёт направление слайда при
    // переходе между разделами: вниз по списку "вперёд" (справа), вверх "назад" (слева), вместо
    // того чтобы всегда ехать в одну сторону независимо от того, куда в меню ткнул пользователь.
    val drawerOrder = remember {
        listOfNotNull(
            HushboxDestination.Main,
            HushboxDestination.Favorites,
            HushboxDestination.Statistics,
            HushboxDestination.Rules,
            HushboxDestination.History,
            HushboxDestination.Settings,
            HushboxDestination.Debug.takeIf { BuildConfig.DEBUG },
            HushboxDestination.About,
        )
    }
    var drawerSlideForward by remember { mutableStateOf(true) }

    // Открытие из шторки (см. MainActivity.resolveLaunchTarget) может указывать не на MAIN
    // (последним открытым экраном мог быть, например, «Настройки») — если решение пришло уже
    // после первой композиции back stack (запрос к БД асинхронный), переключаемся на него явно,
    // тем же паттерном clear+add, что и navigateFromDrawer.
    // launchTarget — одноразовый сигнал: применили (навигация + запись вкладки) и тут же просим
    // MainActivity сбросить его в null. Иначе launchTarget?.priority ниже в entry(MAIN) навсегда
    // перебивал бы mainViewModel.lastTabPriority при каждом возврате на экран в течение всей
    // сессии Activity, даже после того как пользователь сам переключил вкладку.
    LaunchedEffect(launchTarget) {
        val target = launchTarget ?: return@LaunchedEffect
        target.priority?.let { mainViewModel.recordTab(it) }
        if (target.destination != currentDestination) {
            backStack.clear()
            backStack.add(target.destination)
        }
        onLaunchTargetConsumed()
    }

    // Запоминаем каждый показанный экран — используется при следующем открытии из шторки,
    // если на тот момент не окажется непрочитанных «Скрытых».
    // drop(1) пропускает начальное значение при первой композиции — иначе при каждом холодном
    // старте (startDestination всегда MAIN) эффект тут же перезаписывал бы ранее сохранённый
    // экран (например, «История») значением MAIN, хотя пользователь туда не переходил.
    LaunchedEffect(backStack) {
        snapshotFlow { backStack.lastOrNull() as? HushboxDestination }
            .filterNotNull()
            .drop(1)
            .collect { destination -> mainViewModel.recordRoute(destination.routeId) }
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

    // Штатная анимация открытия/закрытия drawerState.open()/close() показалась слишком быстрой —
    // замедляем её явным tween (стандартная material-анимация занимает порядка 250-300мс).
    suspend fun openDrawerSlowly() {
        drawerState.animateTo(DrawerValue.Open, tween(durationMillis = 450))
    }

    suspend fun closeDrawerSlowly() {
        drawerState.animateTo(DrawerValue.Closed, tween(durationMillis = 450))
    }

    // clear()+add() перед каждым переходом полностью очищает back stack — в нём всегда ровно
    // один экран. Иначе «Назад» с любого вторичного экрана либо возвращал бы на MAIN
    // («Уведомления») вместо выхода из приложения, либо переходы между самими вторичными
    // экранами копились бы в истории.
    fun navigateFromDrawer(destination: HushboxDestination) {
        val fromIndex = drawerOrder.indexOf(currentDestination)
        val toIndex = drawerOrder.indexOf(destination)
        if (fromIndex >= 0 && toIndex >= 0) {
            drawerSlideForward = toIndex >= fromIndex
        }
        backStack.clear()
        backStack.add(destination)
        coroutineScope.launch { closeDrawerSlowly() }
    }

    fun openFeedback() {
        backStack.add(HushboxDestination.Feedback)
    }

    // Порог свайпа влево для закрытия меню — свой pointerInput-детектор вместо штатного
    // gesturesEnabled (см. комментарий ниже), поэтому порог задаём сами.
    val density = LocalDensity.current
    val swipeCloseThresholdPx = with(density) { 56.dp.toPx() }

    // BoxWithConstraints — чтобы знать ширину экрана и положить оверлей закрытия по тапу
    // (см. ниже) точно в область справа от бокового меню, а не поверх него самого.
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    ModalNavigationDrawer(
        modifier = Modifier.fillMaxSize(),
        drawerState = drawerState,
        // gesturesEnabled = true оборачивает всю область ModalNavigationDrawer (включая
        // drawerContent) в anchoredDraggable-детектор жеста. Пока анимация открытия не
        // осела (currentValue ещё не догнал targetValue = Open), детектор перехватывает
        // касания как потенциальный драг — из-за этого первый тап по пункту меню сразу
        // после открытия не срабатывает (нужно подождать конец анимации). Это системное
        // поведение Material3, обхода через публичный API нет — поэтому используем
        // gesturesEnabled = false и свой pointerInput ниже: он не анимирует и не "оседает"
        // (в отличие от anchoredDraggable), а просто копит смещение и закрывает меню по
        // onDragEnd — не перехватывает down-событие, поэтому тапы по пунктам меню не страдают.
        gesturesEnabled = false,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier
                    .fillMaxWidth(0.8f)
                    .pointerInput(Unit) {
                        var dragAmount = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { dragAmount = 0f },
                            onHorizontalDrag = { _, delta -> dragAmount += delta },
                            onDragEnd = {
                                if (dragAmount < -swipeCloseThresholdPx) {
                                    coroutineScope.launch { closeDrawerSlowly() }
                                }
                            },
                        )
                    },
            ) {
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
                    label = { Text(screenLabel(HushboxDestination.Main)) },
                    icon = { Icon(Icons.Filled.Notifications, contentDescription = null) },
                    selected = currentDestination == HushboxDestination.Main,
                    onClick = { navigateFromDrawer(HushboxDestination.Main) },
                )
                NavigationDrawerItem(
                    label = { Text(screenLabel(HushboxDestination.Favorites)) },
                    icon = { Icon(Icons.Filled.Star, contentDescription = null) },
                    selected = currentDestination == HushboxDestination.Favorites,
                    onClick = { navigateFromDrawer(HushboxDestination.Favorites) },
                )
                NavigationDrawerItem(
                    label = { Text(screenLabel(HushboxDestination.Statistics)) },
                    icon = { Icon(Icons.Filled.BarChart, contentDescription = null) },
                    selected = currentDestination == HushboxDestination.Statistics,
                    onClick = { navigateFromDrawer(HushboxDestination.Statistics) },
                )
                NavigationDrawerItem(
                    label = { Text(screenLabel(HushboxDestination.Rules)) },
                    icon = { Icon(Icons.Filled.Checklist, contentDescription = null) },
                    selected = currentDestination == HushboxDestination.Rules,
                    onClick = { navigateFromDrawer(HushboxDestination.Rules) },
                )
                NavigationDrawerItem(
                    label = { Text(screenLabel(HushboxDestination.History)) },
                    icon = { Icon(Icons.Filled.History, contentDescription = null) },
                    selected = currentDestination == HushboxDestination.History,
                    onClick = { navigateFromDrawer(HushboxDestination.History) },
                )
                NavigationDrawerItem(
                    label = { Text(screenLabel(HushboxDestination.Settings)) },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    selected = currentDestination == HushboxDestination.Settings,
                    onClick = { navigateFromDrawer(HushboxDestination.Settings) },
                )
                // Debug-сборка/скрытый пункт меню (docs/PLAN.md, Фаза 4 P2) — доступ к debug-экрану
                // с полным списком (приоритет/affinity/reasons всегда видимы), не для конечного пользователя.
                if (BuildConfig.DEBUG) {
                    NavigationDrawerItem(
                        label = { Text(screenLabel(HushboxDestination.Debug)) },
                        icon = { Icon(Icons.Filled.BugReport, contentDescription = null) },
                        selected = currentDestination == HushboxDestination.Debug,
                        onClick = { navigateFromDrawer(HushboxDestination.Debug) },
                    )
                }
                NavigationDrawerItem(
                    label = { Text(screenLabel(HushboxDestination.About)) },
                    icon = { Icon(Icons.Filled.Info, contentDescription = null) },
                    selected = currentDestination == HushboxDestination.About,
                    onClick = { navigateFromDrawer(HushboxDestination.About) },
                )
            }
        },
    ) {
        NavDisplay(
            backStack = backStack,
            onBack = { backStack.popUnlessLast() },
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            transitionSpec = {
                val sign = if (drawerSlideForward) 1 else -1
                (
                    slideInHorizontally(animationSpec = Motion.screenSlideSpring(), initialOffsetX = { fullWidth -> sign * fullWidth / 4 }) +
                        fadeIn(animationSpec = Motion.softFade())
                    ) togetherWith fadeOut(animationSpec = Motion.softFade())
            },
            popTransitionSpec = {
                fadeIn(animationSpec = Motion.softFade()) togetherWith (
                    slideOutHorizontally(animationSpec = Motion.screenSlideSpring(), targetOffsetX = { it / 4 }) +
                        fadeOut(animationSpec = Motion.softFade())
                    )
            },
            entryProvider = entryProvider {
                entry<HushboxDestination.Main> {
                    NotificationsScreen(
                        viewModel = feedViewModel,
                        initialPriority = launchTarget?.priority ?: mainViewModel.lastTabPriority,
                        // launchTarget.id уникален для каждого события открытия из шторки — в
                        // отличие от initialPriority, который при двух подряд идущих открытиях на
                        // одну и ту же вкладку («Скрытые») не меняется и не заставит эффекты в
                        // NotificationsScreen (переключение страницы, скролл к началу) перезапуститься.
                        openToken = launchTarget?.id,
                        onTabSelected = { priority -> mainViewModel.recordTab(priority) },
                        onMenuClick = { coroutineScope.launch { openDrawerSlowly() } },
                    )
                }
                entry<HushboxDestination.Statistics> {
                    ScreenScaffold(
                        title = screenLabel(HushboxDestination.Statistics),
                        onMenuClick = { coroutineScope.launch { openDrawerSlowly() } },
                    ) { paddingValues ->
                        StatisticsScreen(modifier = Modifier.padding(paddingValues))
                    }
                }
                entry<HushboxDestination.Rules> {
                    val snackbarHostState = remember { SnackbarHostState() }
                    ScreenScaffold(
                        title = screenLabel(HushboxDestination.Rules),
                        onMenuClick = { coroutineScope.launch { openDrawerSlowly() } },
                        snackbarHost = { HushboxSnackbarHost(snackbarHostState) },
                    ) { paddingValues ->
                        RulesScreen(
                            modifier = Modifier.padding(paddingValues),
                            snackbarHostState = snackbarHostState,
                        )
                    }
                }
                entry<HushboxDestination.History> {
                    val snackbarHostState = remember { SnackbarHostState() }
                    ScreenScaffold(
                        title = screenLabel(HushboxDestination.History),
                        onMenuClick = { coroutineScope.launch { openDrawerSlowly() } },
                        snackbarHost = { HushboxSnackbarHost(snackbarHostState) },
                    ) { paddingValues ->
                        HistoryScreen(
                            modifier = Modifier.padding(paddingValues),
                            snackbarHostState = snackbarHostState,
                        )
                    }
                }
                entry<HushboxDestination.Favorites> {
                    val snackbarHostState = remember { SnackbarHostState() }
                    ScreenScaffold(
                        title = screenLabel(HushboxDestination.Favorites),
                        onMenuClick = { coroutineScope.launch { openDrawerSlowly() } },
                        snackbarHost = { HushboxSnackbarHost(snackbarHostState) },
                    ) { paddingValues ->
                        FavoritesScreen(
                            modifier = Modifier.padding(paddingValues),
                            snackbarHostState = snackbarHostState,
                        )
                    }
                }
                entry<HushboxDestination.Settings> {
                    SettingsScreen(
                        onOpenGeneral = { backStack.add(HushboxDestination.SettingsGeneral) },
                        onOpenNotifications = { backStack.add(HushboxDestination.SettingsNotifications) },
                        onOpenSecurity = { backStack.add(HushboxDestination.SettingsSecurity) },
                        onMenuClick = { coroutineScope.launch { openDrawerSlowly() } },
                    )
                }
                entry<HushboxDestination.SettingsGeneral> {
                    SettingsGeneralScreen(
                        viewModel = settingsViewModel,
                        backupViewModel = backupViewModel,
                        onBackClick = { backStack.popUnlessLast() },
                    )
                }
                entry<HushboxDestination.SettingsNotifications> {
                    SettingsNotificationsScreen(
                        viewModel = settingsViewModel,
                        onBackClick = { backStack.popUnlessLast() },
                    )
                }
                entry<HushboxDestination.SettingsSecurity> {
                    SettingsSecurityScreen(
                        lockViewModel = lockViewModel,
                        onRequestBiometricConfirmation = onRequestBiometricConfirmation,
                        onBackClick = { backStack.popUnlessLast() },
                    )
                }
                entry<HushboxDestination.Debug> {
                    val snackbarHostState = remember { SnackbarHostState() }
                    ScreenScaffold(
                        title = screenLabel(HushboxDestination.Debug),
                        onMenuClick = { coroutineScope.launch { openDrawerSlowly() } },
                        snackbarHost = { HushboxSnackbarHost(snackbarHostState) },
                    ) { paddingValues ->
                        DebugScreen(modifier = Modifier.padding(paddingValues), snackbarHostState = snackbarHostState)
                    }
                }
                entry<HushboxDestination.About> {
                    ScreenScaffold(
                        title = screenLabel(HushboxDestination.About),
                        onMenuClick = { coroutineScope.launch { openDrawerSlowly() } },
                    ) { paddingValues ->
                        AboutScreen(paddingValues = paddingValues, onFeedbackClick = { openFeedback() })
                    }
                }
                entry<HushboxDestination.Feedback> {
                    FeedbackScreen(
                        onBackClick = { backStack.popUnlessLast() },
                        onFeedbackSent = { backStack.popUnlessLast() },
                    )
                }
            },
        )
    }
    // Свой оверлей внутри content() не сработал бы: встроенный Scrim рисуется поверх content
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
                ) { coroutineScope.launch { closeDrawerSlowly() } },
        )
    }
    }

    // NavDisplay при каждом изменении back stack переустанавливает свой back-callback и тем
    // самым становится самым «свежим» в диспетчере (последний добавленный обрабатывает «Назад»
    // первым) — поэтому обычный BackHandler(enabled = drawerState.isOpen), однажды
    // зарегистрированный, после первого перехода по меню перестаёт иметь приоритет и «Назад»
    // откатывает навигацию вместо закрытия меню. Регистрируем колбэк заново при каждом
    // открытии меню — тогда он гарантированно оказывается новее, чем колбэк NavDisplay.
    // Условие — по targetValue, а не isOpen, по той же причине, что и у оверлея выше:
    // иначе «Назад», нажатая во время анимации открытия, не находила ещё не
    // зарегистрированный колбэк.
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    DisposableEffect(drawerState.targetValue, backDispatcher, lifecycleOwner) {
        if (drawerState.targetValue == DrawerValue.Open && backDispatcher != null) {
            val callback = object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    coroutineScope.launch { closeDrawerSlowly() }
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
