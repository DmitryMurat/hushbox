package com.hushbox.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.hushbox.app.notification.CriticalAppType

/**
 * Пакеты с особой, не-ML обработкой уведомлений. Для CALENDAR/SMS/PHONE/BANKING/AUTH — жёсткий CRITICAL-оверрайд,
 * как и `hasSensitiveKeyword` в [com.hushbox.app.notification.NotificationClassifier]: события
 * календаря и SMS/звонков нельзя приглушить персонализацией/ML, даже если пользователь массово
 * смахивает их. Для CLOCK — наоборот, уведомления всегда уходят в SYSTEM (см.
 * [com.hushbox.app.data.repository.CriticalPackageRepository.isClockPackage]), а не в CRITICAL, и не
 * гейтятся тумблером "Обрабатывать критичные". Раньше это был захардкоженный набор в
 * CriticalPackages — перенесено в таблицу, чтобы список можно было менять без пересборки приложения.
 */
@Entity(tableName = "critical_packages")
data class CriticalPackageEntity(
    @PrimaryKey val packageName: String,
    val appType: CriticalAppType,
)
