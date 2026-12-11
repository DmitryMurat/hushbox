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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.hushbox.app.R
import com.hushbox.app.ui.theme.HushboxButtonShape
import kotlinx.coroutines.launch

private const val PAGE_COUNT = 6
private const val PAGE_WELCOME = 0
private const val PAGE_NOTIFICATION_ACCESS = 1
private const val PAGE_POST_NOTIFICATIONS = 2
private const val PAGE_BATTERY = 3
private const val PAGE_LOCK_SETUP = 4
private const val PAGE_DONE = 5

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
    onSetPin: suspend (String) -> Unit,
    isPinAlreadySet: Boolean,
    isBiometricAvailable: Boolean?,
    onEnableBiometric: () -> Unit,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pagerState = rememberPagerState(pageCount = { PAGE_COUNT })
    val scope = rememberCoroutineScope()
    var showBiometricOfferDialog by remember { mutableStateOf(false) }
    // Диалог должен всплыть один раз — сразу после того, как PIN действительно был установлен в
    // рамках текущего прохождения онбординга (переход false → true), а не при каждом возврате на
    // эту страницу (Back), пока isPinAlreadySet остаётся true, и не сразу на первом кадре, если
    // PIN был установлен ещё до захода в онбординг (например, в предыдущей сессии) — начальное
    // значение биометрического «уже показан» синхронизировано со стартовым isPinAlreadySet,
    // иначе эффект видел бы уже true с самого начала и показывал диалог поверх экрана приветствия.
    var biometricOfferShown by remember { mutableStateOf(isPinAlreadySet) }

    fun goTo(page: Int) {
        scope.launch { pagerState.animateScrollToPage(page) }
    }

    LaunchedEffect(isPinAlreadySet, isBiometricAvailable) {
        // null — проба BiometricManager ещё на фоновом потоке. Не помечаем диалог показанным,
        // иначе ответ «железо есть» придёт слишком поздно и предложение уже не всплывёт.
        val available = isBiometricAvailable ?: return@LaunchedEffect
        if (isPinAlreadySet && !biometricOfferShown) {
            biometricOfferShown = true
            if (available) showBiometricOfferDialog = true
        }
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
                    // Необязательный шаг — SetupPinScreen без onCancel; пока PIN не задан, в нижней
                    // навигации вместо «Далее» показывается «Пропустить». Настроить PIN можно и
                    // позже, из «Настроек». После подтверждения isPinAlreadySet становится true
                    // (см. MainActivity — прокидывает AppLockViewModel.lockEnabled), подпись кнопки
                    // возвращается к «Далее», а та же страница сама переключается на подтверждение
                    // вместо повторного показа формы ввода — в т.ч. при возврате сюда кнопкой
                    // «Назад» с одной из следующих страниц.
                    PAGE_LOCK_SETUP -> if (isPinAlreadySet) {
                        PinAlreadySetPage()
                    } else {
                        SetupPinScreen(onPinConfirmed = onSetPin, titleAtTop = true)
                    }
                    PAGE_DONE -> DonePage()
                }
            }

            PageIndicator(pagerState = pagerState, modifier = Modifier.padding(vertical = 16.dp))

            OnboardingNavigationBar(
                pagerState = pagerState,
                isPinAlreadySet = isPinAlreadySet,
                onBack = { goTo(pagerState.currentPage - 1) },
                onNext = { goTo(pagerState.currentPage + 1) },
                onFinish = onFinished,
            )
        }
    }

    if (showBiometricOfferDialog) {
        AppDialog(
            onDismissRequest = { showBiometricOfferDialog = false },
            title = { Text(stringResource(R.string.onboarding_biometric_offer_title), style = MaterialTheme.typography.headlineSmall) },
            buttons = {
                TextButton(onClick = { showBiometricOfferDialog = false }) {
                    Text(stringResource(R.string.action_not_now))
                }
                TextButton(
                    onClick = {
                        onEnableBiometric()
                        showBiometricOfferDialog = false
                    },
                ) {
                    Text(stringResource(R.string.action_enable))
                }
            },
        ) {
            Text(stringResource(R.string.onboarding_biometric_offer_body))
        }
    }
}

@Composable
private fun OnboardingNavigationBar(
    pagerState: PagerState,
    isPinAlreadySet: Boolean,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onFinish: () -> Unit,
) {
    // На шаге установки PIN, пока код ещё не задан, кнопка продвижения вперёд — это «Пропустить»;
    // после установки PIN (или если он уже был) — обычное «Далее».
    val forwardLabelRes = if (
        pagerState.currentPage == PAGE_LOCK_SETUP && !isPinAlreadySet
    ) {
        R.string.action_skip
    } else {
        R.string.action_next
    }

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
            Button(onClick = onNext, shape = HushboxButtonShape) {
                Text(stringResource(forwardLabelRes))
            }
        } else {
            Button(onClick = onFinish, shape = HushboxButtonShape) {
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
    body: String? = null,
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
        if (body != null) {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
        content()
    }
}

@Composable
private fun WelcomePage() {
    OnboardingPageScaffold(
        title = stringResource(R.string.onboarding_welcome_title),
        body = stringResource(R.string.onboarding_welcome_body, stringResource(R.string.onboarding_title)),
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
            Button(onClick = onRequestAccess, shape = HushboxButtonShape) {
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
            Button(onClick = onRequestPermission, shape = HushboxButtonShape) {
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
    val appName = stringResource(R.string.onboarding_title)
    OnboardingPageScaffold(title = stringResource(R.string.onboarding_battery_title)) {
        // Каждый абзац описывает кнопку сразу под ним, а не всё сразу одним длинным текстом
        // сверху — иначе на устройствах с обеими кнопками (общие настройки батареи + автозапуск
        // производителя) вторая кнопка может не помещаться на экран страницы онбординга.
        Text(
            text = stringResource(R.string.onboarding_battery_body, appName),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(onClick = onOpenSettings, shape = HushboxButtonShape) {
            Text(stringResource(R.string.action_open_battery_settings))
        }

        // Кнопка автозапуска есть только если для производителя этого устройства resolveActivity()
        // подтвердил наличие экрана — на прошивках, где его нет (см. ManufacturerAutostart), кнопки
        // не будет, и подсказка ниже остаётся единственным (ручным) способом.
        val hint = manufacturerHint(appName, hasButton = manufacturerAutostartTarget != null)
        if (hint != null) {
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (manufacturerAutostartTarget != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { onOpenManufacturerAutostart(manufacturerAutostartTarget.intent) },
                shape = HushboxButtonShape,
            ) {
                Text(stringResource(manufacturerAutostartTarget.labelRes))
            }
        }
    }
}

// Когда кнопка автозапуска показана (hasButton), подсказка описывает именно то, что откроется
// по нажатию, и что сделать на этом экране — а не дублирует независимый путь вручную, который
// нужен только когда кнопки нет (resolveActivity() не подтвердил экран на этом устройстве/прошивке).
@Composable
private fun manufacturerHint(appName: String, hasButton: Boolean): String? {
    val manufacturer = Build.MANUFACTURER.lowercase()
    val resId = when {
        "xiaomi" in manufacturer ->
            if (hasButton) R.string.onboarding_battery_hint_xiaomi_button else R.string.onboarding_battery_hint_xiaomi_manual
        "samsung" in manufacturer ->
            if (hasButton) R.string.onboarding_battery_hint_samsung_button else R.string.onboarding_battery_hint_samsung_manual
        "huawei" in manufacturer || "honor" in manufacturer ->
            if (hasButton) R.string.onboarding_battery_hint_huawei_button else R.string.onboarding_battery_hint_huawei_manual
        "oppo" in manufacturer || "oneplus" in manufacturer || "realme" in manufacturer ->
            if (hasButton) R.string.onboarding_battery_hint_oppo_button else R.string.onboarding_battery_hint_oppo_manual
        else -> return null
    }
    return stringResource(resId, appName)
}

@Composable
private fun PinAlreadySetPage() {
    OnboardingPageScaffold(
        title = stringResource(R.string.onboarding_pin_already_set_title),
        body = stringResource(R.string.onboarding_pin_already_set_body),
    )
}

@Composable
private fun DonePage() {
    OnboardingPageScaffold(
        title = stringResource(R.string.onboarding_done_title),
        body = stringResource(R.string.onboarding_done_body, stringResource(R.string.onboarding_title)),
    )
}
