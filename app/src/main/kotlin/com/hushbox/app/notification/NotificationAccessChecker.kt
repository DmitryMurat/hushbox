package com.hushbox.app.notification

import android.content.Context
import androidx.core.app.NotificationManagerCompat

object NotificationAccessChecker {
    fun isEnabled(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
}
