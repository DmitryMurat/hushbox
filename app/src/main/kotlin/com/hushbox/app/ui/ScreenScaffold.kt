package com.hushbox.app.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.hushbox.app.R

/** Тег для Compose UI-тестов — TopAppBar title дублирует текст пункта drawer-меню (см. MainScreen),
 * поэтому найти его по тексту однозначно нельзя. */
const val SCREEN_TITLE_TEST_TAG = "screen_title"

/**
 * Общий каркас (TopAppBar с кнопкой меню + Scaffold) для экранов бокового меню, кроме главного —
 * у него свой bottomBar/actions, см. [NotificationsScreen].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScaffold(
    title: String,
    onMenuClick: () -> Unit,
    snackbarHost: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, modifier = Modifier.testTag(SCREEN_TITLE_TEST_TAG)) },
                navigationIcon = {
                    IconButton(onClick = onMenuClick) {
                        Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.cd_menu))
                    }
                },
            )
        },
        snackbarHost = snackbarHost,
    ) { paddingValues -> content(paddingValues) }
}
