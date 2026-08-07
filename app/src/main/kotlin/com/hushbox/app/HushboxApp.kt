package com.hushbox.app

import android.app.Application
import android.content.Context
import com.hushbox.app.di.AppEntryPoint
import com.hushbox.app.notification.ensureStatusChannel
import com.hushbox.app.notification.wrapContextWithAppLocale
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class HushboxApp : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(wrapContextWithAppLocale(base))
    }

    override fun onCreate() {
        super.onCreate()
        ensureStatusChannel(this)
        AppEntryPoint.resolve(this).statusNotifier().start()
    }
}
