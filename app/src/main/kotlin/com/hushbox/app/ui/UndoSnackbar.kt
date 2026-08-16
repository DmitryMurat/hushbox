package com.hushbox.app.ui

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Длительность окна "Отменить" по умолчанию — дольше, если в системных настройках Специальных
 *  возможностей включено увеличенное "время на действие" (см. [undoTimeoutMillis]). */
private const val DEFAULT_UNDO_TIMEOUT_MS = 5_000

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
    val result = withTimeoutOrNull(undoTimeoutMillis(context)) {
        snackbarHostState.showSnackbar(message = message, actionLabel = actionLabel, duration = SnackbarDuration.Indefinite)
    }
    if (result == SnackbarResult.ActionPerformed) {
        undo()
    }
}

private fun undoTimeoutMillis(context: Context): Long {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return DEFAULT_UNDO_TIMEOUT_MS.toLong()
    val accessibilityManager = context.getSystemService(AccessibilityManager::class.java)
    val recommended = accessibilityManager?.getRecommendedTimeoutMillis(
        DEFAULT_UNDO_TIMEOUT_MS,
        AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS,
    ) ?: DEFAULT_UNDO_TIMEOUT_MS
    return recommended.toLong()
}
