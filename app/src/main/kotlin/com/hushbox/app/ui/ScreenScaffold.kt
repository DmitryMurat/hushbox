package com.hushbox.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R

/** Тег для Compose UI-тестов — TopAppBar title дублирует текст пункта drawer-меню (см. MainScreen),
 * поэтому найти его по тексту однозначно нельзя. */
const val SCREEN_TITLE_TEST_TAG = "screen_title"

/**
 * Общий каркас (TopAppBar с кнопкой меню + Scaffold) для экранов бокового меню, кроме главного —
 * у него свой bottomBar/actions, см. [NotificationsScreen].
 *
 * [showBackArrow] переключает иконку навигации с гамбургера на стрелку «Назад» — для экранов,
 * на которые переходят не из бокового меню, а с другого экрана (push, см. подэкраны «Настроек»).
 * Клик по обеим иконкам ведёт на один и тот же [onMenuClick] — какое действие он выполняет
 * (открыть меню или уйти назад), решает вызывающая сторона.
 *
 * [actions] — дополнительные кнопки справа в TopAppBar; индикатор обработки рисуется после них.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScaffold(
    title: String,
    onMenuClick: () -> Unit,
    showBackArrow: Boolean = false,
    snackbarHost: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, modifier = Modifier.testTag(SCREEN_TITLE_TEST_TAG)) },
                navigationIcon = {
                    IconButton(onClick = onMenuClick) {
                        if (showBackArrow) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                        } else {
                            Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.cd_menu))
                        }
                    }
                },
                actions = {
                    actions()
                    ProcessingIndicatorTopBarActions()
                },
            )
        },
        // snackbarHost НЕ передаётся в штатный слот Scaffold — тот кладёт его в отдельную зону над
        // контентом (и над bottomBar, если есть), из-за чего снэкбар зависает заметно выше, чем
        // положено. Вместо этого рисуем его сами поверх контента, прижатым к низу с тем же отступом
        // 16dp, что и на экране "Обратная связь" (см. FeedbackScreen) — единообразно на всех экранах,
        // использующих этот общий каркас.
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize()) {
            content(paddingValues)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(16.dp),
            ) {
                snackbarHost()
            }
        }
    }
}
