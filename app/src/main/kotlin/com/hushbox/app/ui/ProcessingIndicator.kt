package com.hushbox.app.ui

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset

/** Состояние зелёного/красного индикатора перехвата уведомлений в TopAppBar. */
data class ProcessingIndicatorState(
    val enabled: Boolean,
    val onClick: () -> Unit,
)

/** Пробрасывается из [MainScreen], чтобы индикатор был в правом верхнем углу на всех экранах
 * без дублирования параметров в каждом [ScreenScaffold]. */
val LocalProcessingIndicator = staticCompositionLocalOf<ProcessingIndicatorState?> { null }

/** Тег для Compose UI-тестов — эмодзи 🟢/🔴 в дереве не всегда стабильны для поиска. */
const val PROCESSING_INDICATOR_TEST_TAG = "processing_indicator"

/** Зелёный/красный шарик — состояние перехвата уведомлений. Тап выключения требует
 * подтверждения (необратимо теряет входящие, пока пользователь не включит обратно),
 * тап включения применяется сразу.
 *
 * [IconButton] + [NotificationFilterBarHorizontalPadding] — тот же горизонтальный центр, что у
 * кнопки фильтра на экране «История» ([NotificationFilterBar]). */
@Composable
internal fun ProcessingIndicatorTopBarAction(
    state: ProcessingIndicatorState,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = state.onClick,
        modifier = modifier
            .testTag(PROCESSING_INDICATOR_TEST_TAG)
            .padding(end = NotificationFilterBarHorizontalPadding)
            .offset { IntOffset(12, 0) },
    ) {
        Text(text = if (state.enabled) "🟢" else "🔴")
    }
}

/** actions-слот TopAppBar — рисует индикатор, если [LocalProcessingIndicator] задан. */
@Composable
internal fun ProcessingIndicatorTopBarActions(modifier: Modifier = Modifier) {
    LocalProcessingIndicator.current?.let { state ->
        ProcessingIndicatorTopBarAction(state = state, modifier = modifier)
    }
}
