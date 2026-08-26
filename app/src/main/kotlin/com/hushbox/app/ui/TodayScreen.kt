package com.hushbox.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.notification.Priority
import com.hushbox.app.permission.ExactAlarmPermission
import com.hushbox.app.permission.ExactAlarmPermissionDialog
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

private data class MainTab(val priority: Priority, val labelRes: Int, val icon: ImageVector)

/** Тег для точки-индикатора непрочитанных на вкладке — используется в UI-тестах. */
internal fun unreadBadgeTestTag(priority: Priority) = "unread_badge_${priority.name}"

private val TABS = listOf(
    MainTab(Priority.CRITICAL, R.string.tab_critical, Icons.Filled.Flag),
    MainTab(Priority.IMPORTANT, R.string.tab_important, Icons.AutoMirrored.Filled.Chat),
    MainTab(Priority.LOW, R.string.tab_low, Icons.Filled.VisibilityOff),
    MainTab(Priority.SYSTEM, R.string.tab_system, Icons.Filled.VerifiedUser),
)

/**
 * Фильтрация по прочитанности + группировка по приоритету для всех вкладок сразу — вынесено из
 * [TodayScreen] отдельной функцией, чтобы посчитать это один раз на composition (см. её
 * `derivedStateOf`), а не заново в каждой из вкладок [TabNotificationScreen] при каждой
 * рекомпозиции.
 */
internal fun groupNotificationsByPriority(
    notifications: List<NotificationListItem>,
    showAll: Boolean,
): Map<Priority, List<NotificationListItem>> =
    notifications.filter { showAll || !it.notification.isRead }.groupBy { it.priority }

/**
 * Экран «Сегодня» (маршрут [com.hushbox.app.ui.nav.HushboxDestination.Main]): 4 вкладки,
 * каждая показывает уведомления, отфильтрованные по приоритету.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    viewModel: NotificationFeedViewModel,
    initialPriority: Priority?,
    // Уникален для каждого события открытия из шторки (см. MainActivity.LaunchTarget.id) — в
    // отличие от initialPriority, не совпадает у двух подряд идущих открытий на одну и ту же
    // вкладку, поэтому именно по нему (а не по initialPriority) ключуются эффекты ниже.
    openToken: Any? = null,
    onTabSelected: (Priority) -> Unit = {},
    onMenuClick: () -> Unit,
) {
    val initialPage = remember(initialPriority) {
        initialPriority?.let { priority -> TABS.indexOfFirst { it.priority == priority } }?.takeIf { it >= 0 } ?: 0
    }
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { TABS.size })
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    // Повторный тап по статус-уведомлению (onNewIntent, экран уже открыт) меняет initialPriority
    // на уже существующем composable — rememberPagerState берёт initialPage только при первом
    // создании, поэтому переключаем страницу явно. Ключ включает openToken: если два открытия
    // подряд ведут на одну и ту же вкладку (initialPriority не меняется), эффект всё равно должен
    // перезапуститься.
    LaunchedEffect(initialPriority, openToken) {
        val targetPage = initialPriority
            ?.let { priority -> TABS.indexOfFirst { it.priority == priority } }
            ?.takeIf { it >= 0 }
        if (targetPage != null) {
            pagerState.scrollToPage(targetPage)
        }
    }
    // Запоминаем последнюю выбранную вкладку (свайп или тап по NavigationBar) — используется
    // при следующем открытии из шторки, если на тот момент нет непрочитанных «Скрытых».
    // drop(1) пропускает начальное значение currentPage при первой композиции — иначе на
    // обычном запуске (initialPage всегда 0 = Критичные) эффект тут же перезаписывал бы
    // сохранённую вкладку значением "Критичные", хотя пользователь её не выбирал.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .drop(1)
            .collect { page -> onTabSelected(TABS[page].priority) }
    }
    // Начальное состояние переключателя в TopAppBar берётся из тумблера «Видимость прочитанных»
    // на экране «Настройки» (по умолчанию выключен — видно только непрочитанное); переключатель
    // открывает/скрывает уже прочитанные, независимо от настройки, до следующего открытия экрана —
    // общий для всех четырёх вкладок.
    val showReadNotificationsSetting by viewModel.showReadNotifications.collectAsState()
    var showAll by remember { mutableStateOf(showReadNotificationsSetting) }
    val notificationsState by viewModel.notifications.collectAsState()
    val isLoading = notificationsState is LoadState.Loading
    // Считаем фильтрацию по приоритету/прочитанности один раз на все 4 вкладки, а не заново в
    // каждой из них при каждой рекомпозиции (HorizontalPager с beyondViewportPageCount = 1 держит
    // 3 страницы скомпонованными одновременно) — derivedStateOf кеширует результат, пока не
    // изменится notificationsState или showAll. Внутри лямбды читаем notificationsState (а не
    // вынесенный локальный val) — иначе derivedStateOf, будучи создан один раз через remember без
    // ключей, замкнётся на первое (пустое, Loading) значение и никогда не пересчитается.
    val context = LocalContext.current
    var snoozeDialogItem by remember { mutableStateOf<NotificationListItem?>(null) }
    var showExactAlarmPermissionDialog by remember { mutableStateOf(false) }
    val snoozeRemovedMessage = stringResource(R.string.msg_snooze_removed)
    val snoozeSetMessage = stringResource(R.string.msg_snooze_set)
    val undoLabel = stringResource(R.string.action_undo)
    val notificationsByPriority by remember {
        derivedStateOf { groupNotificationsByPriority(notificationsState.valueOrNull().orEmpty(), showAll) }
    }
    // Отдельный LazyListState на каждую вкладку (а не общий rememberLazyListState() по умолчанию
    // внутри NotificationCardList) — нужен, чтобы вкладка «Скрытые» могла быть проскроллена к
    // началу списка снаружи (см. ScrollToTopOnOpenEffect ниже), не завися от того, скомпонована
    // ли она сейчас.
    val listStates = remember { TABS.associate { it.priority to LazyListState() } }
    // Счётчик непрочитанных для точки на вкладке — считаем от полного списка, а не от
    // notificationsByPriority, чтобы точка не зависела от переключателя showAll в TopAppBar.
    val unreadCounts by remember {
        derivedStateOf {
            notificationsState.valueOrNull().orEmpty().filter { !it.notification.isRead }.groupingBy { it.priority }.eachCount()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.screen_today), modifier = Modifier.testTag(SCREEN_TITLE_TEST_TAG)) },
                navigationIcon = {
                    IconButton(onClick = onMenuClick) {
                        Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.cd_menu))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.markAllRead(TABS[pagerState.currentPage].priority) }) {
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
                        icon = {
                            BadgedBox(badge = {
                                if ((unreadCounts[tab.priority] ?: 0) > 0) {
                                    Box(
                                        modifier = Modifier
                                            .testTag(unreadBadgeTestTag(tab.priority))
                                            .offset(x = 5.dp, y = (-7).dp)
                                            .size(11.dp)
                                            .background(
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                shape = CircleShape,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Badge(
                                            modifier = Modifier.size(8.dp),
                                            containerColor = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }) {
                                Icon(tab.icon, contentDescription = stringResource(tab.labelRes))
                            }
                        },
                        label = { Text(stringResource(tab.labelRes)) },
                    )
                }
            }
        },
        // snackbarHost НЕ передаётся в штатный слот Scaffold — тот кладёт его в отдельную зону над
        // контентом и над bottomBar (NavigationBar), из-за чего снэкбар зависает заметно выше, чем
        // нужно. Рисуем его сами поверх контента, прижатым к низу content-зоны (сразу над
        // NavigationBar) — вариант позиционирования для экранов со своим нижним переключателем
        // вкладок (см. HushboxSnackbarHost).
    ) { paddingValues ->
        Box(modifier = Modifier.padding(paddingValues).fillMaxSize()) {
            HorizontalPager(
                state = pagerState,
                // Свайп между вкладками отключён — он конфликтовал со свайпом бокового меню
                // (ModalNavigationDrawer.gesturesEnabled). Переключение — через NavigationBar снизу.
                userScrollEnabled = false,
                // Соседние вкладки остаются скомпонованными, чтобы переключение по NavigationBar не
                // пересобирало страницу (и не запускало заново загрузку иконок/лейблов) во время анимации.
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val pagePriority = TABS[page].priority
                // Открытие вкладки (при старте экрана или переключением снизу) может застать
                // список проскролленным вниз с прошлого раза, пока сверху появились новые
                // непрочитанные — подскрольнуть к ним, но никогда не скроллить вниз, если их нет.
                ScrollUpToUnreadAboveFocusEffect(
                    listState = listStates.getValue(pagePriority),
                    isCurrentPage = pagerState.currentPage == page,
                    items = { notificationsByPriority[pagePriority] },
                    isUnread = { item -> !item.notification.isRead },
                )
                TabNotificationScreen(
                    items = notificationsByPriority[pagePriority] ?: emptyList(),
                    showAll = showAll,
                    emptyStateIcon = TABS[page].icon,
                    isLoading = isLoading,
                    listState = listStates.getValue(pagePriority),
                    snackbarHostState = snackbarHostState,
                    onCardClick = { item -> viewModel.markRead(item) },
                    onReclassify = { item, priority -> viewModel.correctPriority(item, priority) },
                    onRevertCorrection = { snapshot -> viewModel.revertCorrection(snapshot) },
                    onDelete = { item -> viewModel.delete(item) },
                    onRestore = { notification -> viewModel.restore(notification) },
                    onAddToFavorites = { item -> viewModel.addToFavorites(item) },
                    onRemoveFromFavorites = { item -> viewModel.removeFromFavorites(item) },
                    onSnooze = { item ->
                        // Уже отложенное уведомление открываем без проверки — там только просмотр
                        // даты/времени и отмена, новый точный будильник при этом не создаётся.
                        if (item.notification.snoozedUntil != null || ExactAlarmPermission.isGranted(context)) {
                            snoozeDialogItem = item
                        } else {
                            showExactAlarmPermissionDialog = true
                        }
                    },
                )
            }
            HushboxSnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
            )
        }
    }

    snoozeDialogItem?.let { item ->
        SnoozeDialog(
            existingSnoozedUntil = item.notification.snoozedUntil,
            onDismiss = { snoozeDialogItem = null },
            onConfirm = { until ->
                viewModel.snooze(item, until)
                snoozeDialogItem = null
                coroutineScope.showUndoSnackbar(snackbarHostState, context, snoozeSetMessage, undoLabel) {
                    viewModel.cancelSnooze(item)
                }
            },
            onCancelSnooze = {
                val until = item.notification.snoozedUntil
                viewModel.cancelSnooze(item)
                snoozeDialogItem = null
                if (until != null) {
                    coroutineScope.showUndoSnackbar(snackbarHostState, context, snoozeRemovedMessage, undoLabel) {
                        viewModel.snooze(item, until)
                    }
                }
            },
        )
    }

    if (showExactAlarmPermissionDialog) {
        ExactAlarmPermissionDialog(
            reason = stringResource(R.string.exact_alarm_reason_snooze),
            onConfirm = {
                context.startActivity(ExactAlarmPermission.settingsIntent(context))
                showExactAlarmPermissionDialog = false
            },
            onDismiss = { showExactAlarmPermissionDialog = false },
        )
    }
}
