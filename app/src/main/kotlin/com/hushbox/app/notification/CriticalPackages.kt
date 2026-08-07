package com.hushbox.app.notification

/**
 * Пакеты, чьи оповещения всегда CRITICAL — жёсткий продуктовый оверрайд, как и
 * `hasSensitiveKeyword` в [NotificationClassifier]: события календаря, будильника и SMS/мессенджеров
 * нельзя приглушить персонализацией/ML, даже если пользователь массово смахивает их.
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
        "com.miui.calendar",
        "com.coloros.calendar",
        "com.sonymobile.calendar",
        "com.xiaomi.calendar",
        "com.bbk.calendar",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.oneplus.mms",
        "com.sonyericsson.conversations",
        "com.android.mms",
        "com.huawei.ohos.mms",
        "com.sonyericsson.organizer",
        "com.android.BBKClock",
        "com.lge.clock",
    )

    fun contains(packageName: String?): Boolean = packageName in PACKAGES
}
