package com.hushbox.app.ui

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Длительность показа снэкбара по умолчанию (с action и без) — дольше, если в системных
 *  настройках Специальных возможностей включено увеличенное "время на действие"
 *  (см. [snackbarTimeoutMillis]). */
private const val DEFAULT_SNACKBAR_TIMEOUT_MS = 5_000

/**
 * Единый вид снэкбара для всех экранов — стандартный Material3 Snackbar с action-слотом
 * (кнопка не рисуется, если [androidx.compose.material3.SnackbarVisuals.actionLabel] не задан).
 */
@Composable
fun HushboxSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        Snackbar(
            action = data.visuals.actionLabel?.let { label ->
                { TextButton(onClick = data::performAction) { Text(label) } }
            },
        ) { Text(data.visuals.message) }
    }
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
