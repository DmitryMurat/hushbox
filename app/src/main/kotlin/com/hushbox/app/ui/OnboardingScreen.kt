package com.hushbox.app.ui

import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import kotlinx.coroutines.launch

private const val PAGE_COUNT = 5
private const val PAGE_WELCOME = 0
private const val PAGE_NOTIFICATION_ACCESS = 1
private const val PAGE_POST_NOTIFICATIONS = 2
private const val PAGE_BATTERY = 3
private const val PAGE_DONE = 4

/**
 * Экран первого запуска — пошагово знакомит с приложением и запрашивает нужные доступы.
 * Показывается, пока [ProcessingStateStore.onboardingCompleted] не выставлен в true
 * (см. MainActivity), после чего уступает место обычному флоу PermissionScreen/MainScreen.
 */
@Composable
fun OnboardingScreen(
    isNotificationAccessGranted: Boolean,
    onRequestNotificationAccess: () -> Unit,
    isPostNotificationsGranted: Boolean,
    onRequestPostNotifications: () -> Unit,
    onOpenBatteryOptimizationSettings: () -> Unit,
    manufacturerAutostartTarget: ManufacturerAutostartTarget?,
    onOpenManufacturerAutostart: (Intent) -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pagerState = rememberPagerState(pageCount = { PAGE_COUNT })
    val scope = rememberCoroutineScope()

    fun goTo(page: Int) {
        scope.launch { pagerState.animateScrollToPage(page) }
    }

    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f),
            ) { page ->
                when (page) {
                    PAGE_WELCOME -> WelcomePage()
                    PAGE_NOTIFICATION_ACCESS -> NotificationAccessPage(
                        isGranted = isNotificationAccessGranted,
                        onRequestAccess = onRequestNotificationAccess,
                    )
                    PAGE_POST_NOTIFICATIONS -> PostNotificationsPage(
                        isGranted = isPostNotificationsGranted,
                        onRequestPermission = onRequestPostNotifications,
                    )
                    PAGE_BATTERY -> BatteryOptimizationPage(
                        onOpenSettings = onOpenBatteryOptimizationSettings,
                        manufacturerAutostartTarget = manufacturerAutostartTarget,
                        onOpenManufacturerAutostart = onOpenManufacturerAutostart,
                    )
                    PAGE_DONE -> DonePage()
                }
            }

            PageIndicator(pagerState = pagerState, modifier = Modifier.padding(vertical = 16.dp))

            OnboardingNavigationBar(
                pagerState = pagerState,
                onBack = { goTo(pagerState.currentPage - 1) },
                onNext = { goTo(pagerState.currentPage + 1) },
                onFinish = onFinished,
            )
        }
    }
}

@Composable
private fun OnboardingNavigationBar(
    pagerState: PagerState,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onFinish: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        if (pagerState.currentPage > 0) {
            TextButton(onClick = onBack) {
                Text(stringResource(R.string.action_back))
            }
        } else {
            Spacer(modifier = Modifier.size(1.dp))
        }

        if (pagerState.currentPage < PAGE_COUNT - 1) {
            Button(onClick = onNext) {
                Text(stringResource(R.string.action_next))
            }
        } else {
            Button(onClick = onFinish) {
                Text(stringResource(R.string.action_finish_onboarding))
            }
        }
    }
}

@Composable
private fun PageIndicator(pagerState: PagerState, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
    ) {
        repeat(PAGE_COUNT) { index ->
            val isSelected = index == pagerState.currentPage
            Box(
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .size(if (isSelected) 10.dp else 8.dp)
                    .clip(CircleShape)
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
            )
        }
    }
}

@Composable
private fun OnboardingPageScaffold(
    title: String,
    body: String,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Top,
        horizontalAlignment = Alignment.Start,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(24.dp))
        content()
    }
}

@Composable
private fun WelcomePage() {
    OnboardingPageScaffold(
        title = stringResource(R.string.onboarding_welcome_title),
        body = stringResource(R.string.onboarding_welcome_body, stringResource(R.string.app_name)),
    )
}

@Composable
private fun NotificationAccessPage(isGranted: Boolean, onRequestAccess: () -> Unit) {
    OnboardingPageScaffold(
        title = stringResource(R.string.onboarding_notification_access_title),
        body = if (isGranted) {
            stringResource(R.string.permission_granted_text)
        } else {
            stringResource(R.string.onboarding_notification_access_body)
        },
    ) {
        if (!isGranted) {
            Button(onClick = onRequestAccess) {
                Text(stringResource(R.string.action_open_access_settings))
            }
        }
    }
}

@Composable
private fun PostNotificationsPage(isGranted: Boolean, onRequestPermission: () -> Unit) {
    OnboardingPageScaffold(
        title = stringResource(R.string.onboarding_post_notifications_title),
        body = if (isGranted) {
            stringResource(R.string.onboarding_post_notifications_granted_body)
        } else {
            stringResource(R.string.onboarding_post_notifications_body)
        },
    ) {
        if (!isGranted) {
            Button(onClick = onRequestPermission) {
                Text(stringResource(R.string.action_grant_permission))
            }
        }
    }
}

@Composable
private fun BatteryOptimizationPage(
    onOpenSettings: () -> Unit,
    manufacturerAutostartTarget: ManufacturerAutostartTarget?,
    onOpenManufacturerAutostart: (Intent) -> Unit,
) {
    val appName = stringResource(R.string.app_name)
    OnboardingPageScaffold(
        title = stringResource(R.string.onboarding_battery_title),
        body = stringResource(R.string.onboarding_battery_body, appName) + manufacturerHint(appName),
    ) {
        Button(onClick = onOpenSettings) {
            Text(stringResource(R.string.action_open_battery_settings))
        }
        // Кнопка есть только если для производителя этого устройства resolveActivity() подтвердил
        // наличие экрана — на прошивках, где его нет (см. ManufacturerAutostart), кнопки не будет,
        // и остаётся только текстовая подсказка выше (manufacturerHint) как единственный путь.
        if (manufacturerAutostartTarget != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Button(onClick = { onOpenManufacturerAutostart(manufacturerAutostartTarget.intent) }) {
                Text(stringResource(manufacturerAutostartTarget.labelRes))
            }
        }
    }
}

@Composable
private fun manufacturerHint(appName: String): String {
    val manufacturer = Build.MANUFACTURER.lowercase()
    val resId = when {
        "xiaomi" in manufacturer -> R.string.onboarding_battery_hint_xiaomi
        "samsung" in manufacturer -> R.string.onboarding_battery_hint_samsung
        "huawei" in manufacturer || "honor" in manufacturer -> R.string.onboarding_battery_hint_huawei
        else -> null
    } ?: return ""
    return "\n\n" + stringResource(resId, appName)
}

@Composable
private fun DonePage() {
    OnboardingPageScaffold(
        title = stringResource(R.string.onboarding_done_title),
        body = stringResource(R.string.onboarding_done_body, stringResource(R.string.app_name)),
    )
}
