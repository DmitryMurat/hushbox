package com.hushbox.app

import android.app.Application
import com.hushbox.app.di.AppEntryPoint
import com.hushbox.app.notification.ensureStatusChannel
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class HushboxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ensureStatusChannel(this)
        AppEntryPoint.resolve(this).statusNotifier().start()
    }
}
