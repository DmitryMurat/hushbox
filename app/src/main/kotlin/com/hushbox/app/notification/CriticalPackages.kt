package com.hushbox.app.notification

/**
 * Пакеты, чьи оповещения всегда CRITICAL — жёсткий продуктовый оверрайд, как и
 * `hasSensitiveKeyword` в [NotificationClassifier]: события календаря и будильника нельзя
 * приглушить персонализацией/ML, даже если пользователь массово смахивает их.
 */
object CriticalPackages {
    private val PACKAGES = setOf(
        "com.google.android.calendar",
        "com.coloros.alarmclock",
        "com.google.android.deskclock",
        "com.android.deskclock",
        "com.sec.android.app.clockpackage",
        "com.oneplus.deskclock",
        "com.samsung.android.calendar",
        "com.oneplus.calendar",
        "com.android.calendar",
    )

    fun contains(packageName: String?): Boolean = packageName in PACKAGES
}
