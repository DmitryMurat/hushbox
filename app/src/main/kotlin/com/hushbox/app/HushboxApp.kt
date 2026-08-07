package com.hushbox.app

import android.app.Application
import com.hushbox.app.di.AppEntryPoint
import com.hushbox.app.notification.ensureStatusChannel
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class HushboxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Применяем язык до создания любого UI (см. ProcessingStateStore.resolveAndApplyLanguage) —
        // иначе MainActivity могла бы на мгновение отрисоваться с локалью по умолчанию.
        AppEntryPoint.resolve(this).processingStateStore().resolveAndApplyLanguage()
        ensureStatusChannel(this)
        AppEntryPoint.resolve(this).statusNotifier().start()
    }
}
