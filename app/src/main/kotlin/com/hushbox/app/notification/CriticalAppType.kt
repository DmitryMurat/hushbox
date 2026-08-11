package com.hushbox.app.notification

/** Категория пакета в таблице `critical_packages` (см. [CriticalPackageEntity][com.hushbox.app.data.local.CriticalPackageEntity]) — только для отображения/группировки, на классификацию не влияет. */
enum class CriticalAppType {
    CALENDAR,
    CLOCK,
    SMS,
    PHONE,
    BANKING,
}
