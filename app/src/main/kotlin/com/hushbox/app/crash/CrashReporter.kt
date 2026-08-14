package com.hushbox.app.crash

/**
 * Абстракция над крэш-репортингом — позволяет [com.hushbox.app.di.CoroutineModule] и другим
 * местам не зависеть напрямую от Firebase Crashlytics и подставлять фейк в юнит-тестах.
 */
interface CrashReporter {
    /** Отправляет необработанное (но пойманное и не уронившее процесс) исключение. */
    fun recordException(throwable: Throwable)
}
