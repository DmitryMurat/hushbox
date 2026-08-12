package com.hushbox.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.hushbox.app.notification.HushboxStatusNotifier
import com.hushbox.app.notification.NotificationAccessChecker
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.wrapContextWithAppLocale
import com.hushbox.app.ui.nav.HushboxDestinations
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Extra на Intent клика по статус-уведомлению — приложение открыто из шторки, целевую вкладку/экран
 * решает [MainActivity.resolveLaunchTarget] (см. HushboxStatusNotifier). */
const val EXTRA_FROM_SHADE = "com.hushbox.app.EXTRA_FROM_SHADE"

/** Куда переключиться при открытии из шторки: маршрут (в частности MAIN) и, для MAIN — вкладка. */
data class LaunchTarget(val route: String, val priority: Priority?)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var statusNotifier: HushboxStatusNotifier
    @Inject lateinit var lastScreenStore: LastScreenStore
    @Inject lateinit var processingStateStore: ProcessingStateStore

    private var isAccessGranted by mutableStateOf(false)
    private var isPostNotificationsGranted by mutableStateOf(false)
    private var isOnboardingCompleted by mutableStateOf(false)
    private var launchTarget by mutableStateOf<LaunchTarget?>(null)

    private val requestPostNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            isPostNotificationsGranted = granted
        }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapContextWithAppLocale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        resolveLaunchTarget(intent)
        isOnboardingCompleted = processingStateStore.onboardingCompleted.value
        isPostNotificationsGranted = isPostNotificationsGrantedOrNotRequired()
        setContent {
            HushboxTheme {
                if (!isOnboardingCompleted) {
                    OnboardingScreen(
                        isNotificationAccessGranted = isAccessGranted,
                        onRequestNotificationAccess = {
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                        isPostNotificationsGranted = isPostNotificationsGranted,
                        onRequestPostNotifications = { requestPostNotificationsIfNeeded() },
                        onOpenBatteryOptimizationSettings = {
                            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        },
                        onFinished = {
                            // Онбординг мог быть запущен после debug-сброса (см.
                            // DebugOnboardingReset), который заодно выключает обработку
                            // уведомлений, как перед самым первым запуском — включаем её обратно,
                            // раз пользователь только что осознанно прошёл весь флоу настройки.
                            processingStateStore.setEnabled(true)
                            processingStateStore.setOnboardingCompleted(true)
                            isOnboardingCompleted = true
                        },
                    )
                } else if (isAccessGranted) {
                    MainScreen(launchTarget = launchTarget)
                } else {
                    PermissionScreen(
                        isAccessGranted = isAccessGranted,
                        onRequestAccess = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                    )
                }
            }
        }
    }

    // launchMode="singleTop" — тап по ongoing статус-уведомлению, пока MainActivity уже в стеке,
    // приходит сюда вместо нового onCreate; без этого при каждом тапе создавался новый инстанс.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        resolveLaunchTarget(intent)
    }

    // Открытие из шторки (тап по ongoing статус-уведомлению) — если среди сегодняшних есть
    // непрочитанные «Скрытые» (LOW), сразу открываем эту вкладку; иначе возвращаемся туда,
    // где пользователь был в прошлый раз (LastScreenStore). Обычный запуск (значок на
    // рабочем столе, переключатель приложений) EXTRA_FROM_SHADE не несёт — launchTarget
    // остаётся null, поведение по умолчанию не меняется.
    private fun resolveLaunchTarget(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_FROM_SHADE, false)) {
            launchTarget = null
            return
        }
        // Синхронная часть (SharedPreferences) резолвится сразу, ещё до setContent — иначе
        // NavHost успевает смонтироваться на MAIN («Уведомления») по умолчанию и лишь потом,
        // после асинхронного запроса ниже, перескакивает на сохранённый экран: пользователь
        // на кадр-другой видит не тот экран, который открывал в прошлый раз.
        launchTarget = LaunchTarget(
            route = lastScreenStore.getLastRoute() ?: HushboxDestinations.MAIN,
            priority = lastScreenStore.getLastTabPriority(),
        )
        // Проверка непрочитанных «Скрытых» требует похода в БД — оставляем асинхронной и,
        // если они есть, переопределяем цель на вкладку «Скрытые» уже поверх того, что решили выше.
        lifecycleScope.launch {
            if (statusNotifier.hasUnreadHidden()) {
                launchTarget = LaunchTarget(route = HushboxDestinations.MAIN, priority = Priority.LOW)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isAccessGranted = NotificationAccessChecker.isEnabled(this)
        isPostNotificationsGranted = isPostNotificationsGrantedOrNotRequired()
        // Вне онбординга (уже пройден раньше) сохраняем старое поведение — просим POST_NOTIFICATIONS
        // автоматически, как только выдан доступ к уведомлениям. Во время онбординга запрос идёт
        // только по явному тапу на соответствующем шаге (см. OnboardingScreen).
        if (isOnboardingCompleted && isAccessGranted) {
            requestPostNotificationsIfNeeded()
        }
    }

    private fun requestPostNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (!isPostNotificationsGranted) {
            requestPostNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun isPostNotificationsGrantedOrNotRequired(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }
}
