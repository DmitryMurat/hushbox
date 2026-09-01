package com.hushbox.app.crash

import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.hushbox.app.BuildConfig
import javax.inject.Inject
import javax.inject.Singleton

/**
 * `crashlytics` — по требованию, а не в конструкторе: класс попадает в граф Hilt через
 * [com.hushbox.app.di.CoroutineModule.provideApplicationScope], который резолвится eagerly и в
 * тестах (HiltTestApplication), где FirebaseApp.initializeApp() не вызывался и
 * FirebaseCrashlytics.getInstance() бросает IllegalStateException.
 *
 * В debug-сборках сбор отключён по умолчанию (шумит при локальной разработке, а не при
 * использовании приложения пользователем) — включён только в release.
 */
@Singleton
class FirebaseCrashReporter @Inject constructor() : CrashReporter {

    private val crashlytics by lazy {
        FirebaseCrashlytics.getInstance().apply { setCrashlyticsCollectionEnabled(!BuildConfig.DEBUG) }
    }

    override fun recordException(throwable: Throwable) {
        crashlytics.recordException(throwable)
    }

    override fun setCustomKey(key: String, value: String) {
        crashlytics.setCustomKey(key, value)
    }

    override fun setCustomKey(key: String, value: Boolean) {
        crashlytics.setCustomKey(key, value)
    }

    override fun setCustomKey(key: String, value: Int) {
        crashlytics.setCustomKey(key, value)
    }

    override fun setCustomKey(key: String, value: Long) {
        crashlytics.setCustomKey(key, value)
    }
}
