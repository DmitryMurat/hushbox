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

    private var isAccessGranted by mutableStateOf(false)
    private var launchTarget by mutableStateOf<LaunchTarget?>(null)

    private val requestPostNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapContextWithAppLocale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        resolveLaunchTarget(intent)
        setContent {
            HushboxTheme {
                if (isAccessGranted) {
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
        lifecycleScope.launch {
            launchTarget = if (statusNotifier.hasUnreadHidden()) {
                LaunchTarget(route = HushboxDestinations.MAIN, priority = Priority.LOW)
            } else {
                LaunchTarget(
                    route = lastScreenStore.getLastRoute() ?: HushboxDestinations.MAIN,
                    priority = lastScreenStore.getLastTabPriority(),
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isAccessGranted = NotificationAccessChecker.isEnabled(this)
        if (isAccessGranted) {
            requestPostNotificationsIfNeeded()
        }
    }

    private fun requestPostNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestPostNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
