package com.hushbox.app.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hushbox.app.notification.NotificationAccessChecker
import com.hushbox.app.ui.theme.HushboxTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private var isAccessGranted by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            HushboxTheme {
                if (isAccessGranted) {
                    NotificationListScreen()
                } else {
                    PermissionScreen(
                        isAccessGranted = isAccessGranted,
                        onRequestAccess = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        isAccessGranted = NotificationAccessChecker.isEnabled(this)
    }
}
