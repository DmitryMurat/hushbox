package com.hushbox.app.notification

/** Категория пакета в таблице `critical_packages` (см. [CriticalPackageEntity][com.hushbox.app.data.local.CriticalPackageEntity]) — только для отображения/группировки, на классификацию не влияет. */
enum class CriticalAppType {
    CALENDAR,
    CLOCK,
    SMS,
    PHONE,
    BANKING,
    /** Системный приёмник Cell Broadcast/WEA (штормовые/эвакуационные оповещения оператора) —
     * см. [com.hushbox.app.notification.NotificationClassifier] про то, почему это единственный
     * оверрайд, проверяемый раньше даже ручной коррекции пользователя. */
    EMERGENCY,
}
