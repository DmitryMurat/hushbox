package com.hushbox.app.ui

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Длительность показа снэкбара по умолчанию (с action и без) — дольше, если в системных
 *  настройках Специальных возможностей включено увеличенное "время на действие"
 *  (см. [snackbarTimeoutMillis]). */
private const val DEFAULT_SNACKBAR_TIMEOUT_MS = 5_000

/** Порог горизонтального смещения (в dp), после которого отпускание пальца закрывает снэкбар
 *  свайпом, а не возвращает его на место (см. [SwipeDismissSnackbar]). */
private val SWIPE_DISMISS_THRESHOLD_DP = 96.dp

/** Порог скорости флика (px/с) — быстрый короткий свайп закрывает снэкбар даже без прохождения
 *  [SWIPE_DISMISS_THRESHOLD_DP]. */
private const val SWIPE_DISMISS_VELOCITY_THRESHOLD = 1_000f

/** Тег для UI-тестов — сам draggable-модификатор висит на [Snackbar], а не на его тексте, для
 *  свайпа в тестах нужно адресоваться именно к нему (границы текста уже границ снэкбара). */
const val SWIPE_DISMISS_SNACKBAR_TEST_TAG = "swipe_dismiss_snackbar"

/**
 * Единый вид снэкбара для всех экранов — стандартный Material3 Snackbar с action-слотом
 * (кнопка не рисуется, если [androidx.compose.material3.SnackbarVisuals.actionLabel] не задан),
 * который также можно закрыть горизонтальным свайпом (см. [SwipeDismissSnackbar]).
 */
@Composable
fun HushboxSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        SwipeDismissSnackbar(data)
    }
}

/** Оборачивает стандартный Snackbar горизонтальным drag-жестом: свайп дальше [SWIPE_DISMISS_THRESHOLD_DP]
 *  или быстрее [SWIPE_DISMISS_VELOCITY_THRESHOLD] закрывает снэкбар (эквивалент [SnackbarData.dismiss]),
 *  иначе карточка пружинно возвращается на место. Для undo-снэкбаров свайп равносилен истечению
 *  таймаута — откат не выполняется (см. [runUndoSnackbar]), это осознанное «не хочу это видеть». */
@Composable
private fun SwipeDismissSnackbar(data: SnackbarData) {
    val offsetX = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val dismissThresholdPx = with(LocalDensity.current) { SWIPE_DISMISS_THRESHOLD_DP.toPx() }

    // Новое сообщение всегда должно появляться по центру, даже если предыдущее было смахнуто
    // наполовину.
    LaunchedEffect(data) { offsetX.snapTo(0f) }

    Snackbar(
        modifier = Modifier
            .testTag(SWIPE_DISMISS_SNACKBAR_TEST_TAG)
            .offset { IntOffset(offsetX.value.roundToInt(), 0) }
            .graphicsLayer { alpha = 1f - (abs(offsetX.value) / dismissThresholdPx).coerceIn(0f, 1f) }
            .draggable(
                orientation = Orientation.Horizontal,
                state = rememberDraggableState { delta ->
                    scope.launch { offsetX.snapTo(offsetX.value + delta) }
                },
                // onDragStopped уже suspend с CoroutineScope-ресивером — отдельный launch не нужен.
                onDragStopped = { velocity ->
                    if (abs(offsetX.value) > dismissThresholdPx || abs(velocity) > SWIPE_DISMISS_VELOCITY_THRESHOLD) {
                        data.dismiss()
                    } else {
                        offsetX.animateTo(0f, spring())
                    }
                },
            ),
        action = data.visuals.actionLabel?.let { label ->
            { TextButton(onClick = data::performAction) { Text(label) } }
        },
    ) { Text(data.visuals.message) }
}

/** Показывает обычное информационное сообщение (без action) ровно [snackbarTimeoutMillis] —
 *  та же длительность и та же логика замены текущего снэкбара, что и у [showUndoSnackbar]. */
fun CoroutineScope.showTimedSnackbar(snackbarHostState: SnackbarHostState, context: Context, message: String) {
    launch { runTimedSnackbar(snackbarHostState, context, message) }
}

/** Suspend-версия [showTimedSnackbar] — для мест, где снэкбар уже показывается внутри
 *  LaunchedEffect/корутины и отдельный CoroutineScope не нужен. Названа иначе, а не как
 *  перегрузка [showTimedSnackbar]: вызов одноимённой suspend-функции изнутри launch с неявным
 *  CoroutineScope-ресивером резолвился бы в саму себя же — бесконечная рекурсия launch. */
suspend fun runTimedSnackbar(snackbarHostState: SnackbarHostState, context: Context, message: String) {
    snackbarHostState.currentSnackbarData?.dismiss()
    withTimeoutOrNull(snackbarTimeoutMillis(context)) {
        snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Indefinite)
    }
}

/**
 * Показывает снэкбар с возможностью отменить последнее действие над уведомлением (удаление,
 * реклассификация, избранное — см. NotificationCardListScaffold). Если в этот момент уже показан
 * другой такой снэкбар — он сразу закрывается новым, без ожидания в очереди: действие, которое он
 * предлагал отменить, уже применено к БД в момент вызова и остаётся в силе, откат для него просто
 * становится недоступен.
 */
fun CoroutineScope.showUndoSnackbar(
    snackbarHostState: SnackbarHostState,
    context: Context,
    message: String,
    actionLabel: String,
    undo: suspend () -> Unit,
) {
    launch { runUndoSnackbar(snackbarHostState, context, message, actionLabel, undo) }
}

/** Та же логика, что и [showUndoSnackbar], но как suspend-функция — для случаев, когда перед
 *  показом снэкбара сперва нужно дождаться результата самого действия (например, удаления: снимок
 *  для отмены собирается только после того, как оно фактически произошло, см. NotificationCardListScaffold). */
internal suspend fun runUndoSnackbar(
    snackbarHostState: SnackbarHostState,
    context: Context,
    message: String,
    actionLabel: String,
    undo: suspend () -> Unit,
) {
    snackbarHostState.currentSnackbarData?.dismiss()
    val result = withTimeoutOrNull(snackbarTimeoutMillis(context)) {
        snackbarHostState.showSnackbar(message = message, actionLabel = actionLabel, duration = SnackbarDuration.Indefinite)
    }
    if (result == SnackbarResult.ActionPerformed) {
        undo()
    }
}

private fun snackbarTimeoutMillis(context: Context): Long {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return DEFAULT_SNACKBAR_TIMEOUT_MS.toLong()
    val accessibilityManager = context.getSystemService(AccessibilityManager::class.java)
    val recommended = accessibilityManager?.getRecommendedTimeoutMillis(
        DEFAULT_SNACKBAR_TIMEOUT_MS,
        AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS,
    ) ?: DEFAULT_SNACKBAR_TIMEOUT_MS
    return recommended.toLong()
}
