package com.hushbox.app.notification

/** Категория пакета в таблице `critical_packages` (см. [CriticalPackageEntity][com.hushbox.app.data.local.CriticalPackageEntity]) — только для отображения/группировки, на классификацию не влияет. */
enum class CriticalAppType {
    CALENDAR,
    CLOCK,
    SMS,
    PHONE,
    BANKING,
    /** Отдельные приложения-аутентификаторы (Google/Microsoft Authenticator, Authy, Яндекс Ключ
     * и т.п.). SMS-OTP уже ловится regex'ом; этот тип нужен для push-to-approve («подтвердите вход»),
     * который иначе легко смахивается как обычный пуш. Поведение как у BANKING: жёсткий CRITICAL. */
    AUTH,
    /** Системный приёмник Cell Broadcast/WEA (штормовые/эвакуационные оповещения оператора) —
     * см. [com.hushbox.app.notification.NotificationClassifier] про то, почему это единственный
     * оверрайд, проверяемый раньше даже ручной коррекции пользователя. */
    EMERGENCY,
}
