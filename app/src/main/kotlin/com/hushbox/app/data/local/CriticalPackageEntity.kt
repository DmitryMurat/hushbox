package com.hushbox.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.hushbox.app.notification.CriticalAppType

/**
 * Пакеты, чьи оповещения всегда CRITICAL — жёсткий продуктовый оверрайд, как и
 * `hasSensitiveKeyword` в [com.hushbox.app.notification.NotificationClassifier]: события
 * календаря, будильника и SMS/мессенджеров нельзя приглушить персонализацией/ML, даже если
 * пользователь массово смахивает их. Раньше это был захардкоженный набор в CriticalPackages —
 * перенесено в таблицу, чтобы список можно было менять без пересборки приложения.
 */
@Entity(tableName = "critical_packages")
data class CriticalPackageEntity(
    @PrimaryKey val packageName: String,
    val appType: CriticalAppType,
)
