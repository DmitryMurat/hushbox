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
import com.hushbox.app.notification.NotificationAccessChecker
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.wrapContextWithAppLocale
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.AndroidEntryPoint

/** Extra на Intent клика по статус-уведомлению — какую вкладку открыть (см. HushboxStatusNotifier). */
const val EXTRA_TARGET_PRIORITY = "com.hushbox.app.EXTRA_TARGET_PRIORITY"

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private var isAccessGranted by mutableStateOf(false)
    private var targetPriority by mutableStateOf<Priority?>(null)

    private val requestPostNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapContextWithAppLocale(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        targetPriority = extractTargetPriority(intent)
        setContent {
            HushboxTheme {
                if (isAccessGranted) {
                    MainScreen(initialPriority = targetPriority)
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
        targetPriority = extractTargetPriority(intent)
    }

    private fun extractTargetPriority(intent: Intent): Priority? =
        intent.getStringExtra(EXTRA_TARGET_PRIORITY)?.let { runCatching { Priority.valueOf(it) }.getOrNull() }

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
