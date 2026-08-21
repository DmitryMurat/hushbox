package com.hushbox.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hushbox.app.BuildConfig
import com.hushbox.app.R
import com.hushbox.app.ui.nav.HushboxDestination

/**
 * Содержимое бокового меню [MainScreen] — индикатор перехвата уведомлений и пункты навигации.
 * Debug-пункт меню виден только в debug-сборке (см. [BuildConfig.DEBUG]) — доступ к экрану
 * отладки с полным списком (приоритет/affinity/reasons всегда видимы), не для конечного
 * пользователя (docs/PLAN.md, Фаза 4 P2).
 *
 * [swipeCloseThresholdPx]/[onSwipeClose] — свой pointerInput-детектор свайпа влево вместо
 * штатного `gesturesEnabled` на [androidx.compose.material3.ModalNavigationDrawer] (см. комментарий
 * у вызывающей стороны в [MainScreen] про конфликт с анимацией открытия Material3).
 */
@Composable
internal fun MainDrawerContent(
    currentDestination: HushboxDestination?,
    processingEnabled: Boolean,
    onProcessingIndicatorClick: () -> Unit,
    onNavigate: (HushboxDestination) -> Unit,
    swipeCloseThresholdPx: Float,
    onSwipeClose: () -> Unit,
) {
    ModalDrawerSheet(
        modifier = Modifier
            .fillMaxWidth(0.8f)
            .pointerInput(Unit) {
                var dragAmount = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dragAmount = 0f },
                    onHorizontalDrag = { _, delta -> dragAmount += delta },
                    onDragEnd = {
                        if (dragAmount < -swipeCloseThresholdPx) onSwipeClose()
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
                modifier = Modifier.clickable(onClick = onProcessingIndicatorClick),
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
            onClick = { onNavigate(HushboxDestination.Main) },
        )
        NavigationDrawerItem(
            label = { Text(screenLabel(HushboxDestination.Favorites)) },
            icon = { Icon(Icons.Filled.Star, contentDescription = null) },
            selected = currentDestination == HushboxDestination.Favorites,
            onClick = { onNavigate(HushboxDestination.Favorites) },
        )
        NavigationDrawerItem(
            label = { Text(screenLabel(HushboxDestination.Statistics)) },
            icon = { Icon(Icons.Filled.BarChart, contentDescription = null) },
            selected = currentDestination == HushboxDestination.Statistics,
            onClick = { onNavigate(HushboxDestination.Statistics) },
        )
        NavigationDrawerItem(
            label = { Text(screenLabel(HushboxDestination.Rules)) },
            icon = { Icon(Icons.Filled.Checklist, contentDescription = null) },
            selected = currentDestination == HushboxDestination.Rules,
            onClick = { onNavigate(HushboxDestination.Rules) },
        )
        NavigationDrawerItem(
            label = { Text(screenLabel(HushboxDestination.History)) },
            icon = { Icon(Icons.Filled.History, contentDescription = null) },
            selected = currentDestination == HushboxDestination.History,
            onClick = { onNavigate(HushboxDestination.History) },
        )
        NavigationDrawerItem(
            label = { Text(screenLabel(HushboxDestination.Settings)) },
            icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
            selected = currentDestination == HushboxDestination.Settings,
            onClick = { onNavigate(HushboxDestination.Settings) },
        )
        if (BuildConfig.DEBUG) {
            NavigationDrawerItem(
                label = { Text(screenLabel(HushboxDestination.Debug)) },
                icon = { Icon(Icons.Filled.BugReport, contentDescription = null) },
                selected = currentDestination == HushboxDestination.Debug,
                onClick = { onNavigate(HushboxDestination.Debug) },
            )
        }
        NavigationDrawerItem(
            label = { Text(screenLabel(HushboxDestination.About)) },
            icon = { Icon(Icons.Filled.Info, contentDescription = null) },
            selected = currentDestination == HushboxDestination.About,
            onClick = { onNavigate(HushboxDestination.About) },
        )
    }
}
