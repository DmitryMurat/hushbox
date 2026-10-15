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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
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
import com.hushbox.app.permission.ExactAlarmPermission
import com.hushbox.app.permission.ExactAlarmPermissionDialog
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
    HushboxDestination.SettingsQuietMode,
    HushboxDestination.SettingsWidgets,
    HushboxDestination.SettingsSecurity,
    -> listOf(HushboxDestination.Settings, this)
    HushboxDestination.Feedback -> listOf(HushboxDestination.About, this)
    else -> listOf(this)
}

/** Название экрана — используется и как подпись пункта меню, и как заголовок TopAppBar. */
@Composable
internal fun screenLabel(destination: HushboxDestination): String = when (destination) {
    HushboxDestination.Main -> stringResource(R.string.screen_today)
    HushboxDestination.Statistics -> stringResource(R.string.screen_statistics)
    HushboxDestination.Rules -> stringResource(R.string.screen_rules)
    HushboxDestination.History -> stringResource(R.string.screen_history)
    HushboxDestination.Favorites -> stringResource(R.string.screen_favorites)
    HushboxDestination.Settings -> stringResource(R.string.screen_settings)
    HushboxDestination.SettingsGeneral -> stringResource(R.string.settings_general_title)
    HushboxDestination.SettingsNotifications -> stringResource(R.string.settings_notifications_title)
    HushboxDestination.SettingsQuietMode -> stringResource(R.string.settings_quiet_mode_title)
    HushboxDestination.SettingsWidgets -> stringResource(R.string.settings_widgets_title)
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
    settingsQuietModeViewModel: SettingsQuietModeViewModel = hiltViewModel(),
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
    val exactAlarmPermissionNeeded by settingsViewModel.exactAlarmPermissionNeeded.collectAsState()
    var showDisableConfirm by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    val currentDestination = backStack.lastOrNull() as? HushboxDestination
    // State, а не значение: entryProvider кэшируется вместе с NavEntry, а .value читается
    // уже внутри композиции TodayScreen при каждом кадре.
    val currentLaunchTarget = rememberUpdatedState(launchTarget)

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
    // launchTarget — одноразовый сигнал: применили (навигация + запись вкладки + notifyShadeOpen)
    // и тут же просим MainActivity сбросить его в null. Иначе при каждом возврате на MAIN в течение
    // сессии Activity захваченный параметром priority перебивал бы выбранную пользователем вкладку.
    // Сам тап по шторке TodayScreen читает из snapshot-полей MainViewModel: NavDisplay кэширует
    // NavEntry и не обновляет лямбду контента, пока не сменится back stack.
    LaunchedEffect(launchTarget) {
        val target = launchTarget ?: return@LaunchedEffect
        target.priority?.let { mainViewModel.recordTab(it) }
        // Пишем сигнал в ViewModel до consume: NavDisplay кэширует NavEntry по back stack и
        // не подхватит новый launchTarget параметром, а snapshot-поля MainViewModel читаются
        // уже внутри композиции TodayScreen.
        mainViewModel.notifyShadeOpen(target.priority, target.id)
        if (target.destination != currentDestination) {
            backStack.clear()
            backStack.add(target.destination)
        }
        // Явно запоминаем целевой экран: при открытии из шторки на MAIN back stack часто уже
        // содержит Main (initialBackStack), навигация выше пропускается, а LaunchedEffect(backStack)
        // с drop(1) маршрут не перезаписывает — иначе после прочтения всех «Скрытых» (когда
        // resolveUnreadOverride перестаёт маскировать LastScreenStore) следующее открытие из
        // шторки уводило на устаревший экран вроде «Настройки».
        mainViewModel.recordRoute(target.destination.routeId)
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

    // Штатная анимация open()/close() слишком быстрая (~250-300 мс). Кастомный tween(450)
    // есть только у deprecated animateTo — у open/close AnimationSpec уже внутренний.
    @Suppress("DEPRECATION")
    suspend fun openDrawerSlowly() {
        drawerState.animateTo(DrawerValue.Open, tween(durationMillis = 450))
    }

    @Suppress("DEPRECATION")
    suspend fun closeDrawerSlowly() {
        drawerState.animateTo(DrawerValue.Closed, tween(durationMillis = 450))
    }

    // clear()+add() перед каждым переходом полностью очищает back stack — в нём всегда ровно
    // один экран. Иначе «Назад» с любого вторичного экрана либо возвращал бы на MAIN
    // («Сегодня») вместо выхода из приложения, либо переходы между самими вторичными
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
            MainDrawerContent(
                currentDestination = currentDestination,
                onNavigate = ::navigateFromDrawer,
                swipeCloseThresholdPx = swipeCloseThresholdPx,
                onSwipeClose = { coroutineScope.launch { closeDrawerSlowly() } },
            )
        },
    ) {
        CompositionLocalProvider(
            LocalProcessingIndicator provides ProcessingIndicatorState(
                enabled = processingEnabled,
                onClick = {
                    if (processingEnabled) showDisableConfirm = true else settingsViewModel.setProcessingEnabled(true)
                },
            ),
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
                mainScreenNavEntries(
                    backStack = backStack,
                    launchTarget = currentLaunchTarget,
                    feedViewModel = feedViewModel,
                    settingsViewModel = settingsViewModel,
                    settingsQuietModeViewModel = settingsQuietModeViewModel,
                    backupViewModel = backupViewModel,
                    lockViewModel = lockViewModel,
                    mainViewModel = mainViewModel,
                    onRequestBiometricConfirmation = onRequestBiometricConfirmation,
                    onOpenDrawer = { coroutineScope.launch { openDrawerSlowly() } },
                    onOpenFeedback = ::openFeedback,
                )
            },
        )
        }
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
        DisableProcessingConfirmDialog(
            onConfirm = {
                settingsViewModel.setProcessingEnabled(false)
                showDisableConfirm = false
            },
            onDismiss = { showDisableConfirm = false },
        )
    }

    if (exactAlarmPermissionNeeded) {
        ExactAlarmPermissionDialog(
            reason = stringResource(R.string.exact_alarm_reason_revoked),
            onConfirm = {
                context.startActivity(ExactAlarmPermission.settingsIntent(context))
            },
            onDismiss = { settingsViewModel.dismissExactAlarmPermissionPrompt() },
        )
    }
}
