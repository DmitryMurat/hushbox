package com.hushbox.app.data.repository

import com.hushbox.app.data.local.CriticalPackageDao
import com.hushbox.app.data.local.CriticalPackageEntity
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/** Жёсткий CRITICAL-оверрайд по пакету (календари/SMS/телефон/банки) — см. [CriticalPackageEntity].
 * Часы обрабатываются отдельно через [isClockPackage] — их уведомления всегда SYSTEM, а не CRITICAL.
 * Emergency (Cell Broadcast/WEA) — отдельно через [isEmergencyPackage]: это единственный тип, который
 * должен побеждать даже ручную коррекцию пользователя, см. [com.hushbox.app.notification.NotificationClassifier]. */
interface CriticalPackageRepository {
    suspend fun isCriticalPackage(packageName: String?): Boolean
    suspend fun isClockPackage(packageName: String?): Boolean
    suspend fun isEmergencyPackage(packageName: String?): Boolean
    fun observeCriticalPackages(): Flow<List<CriticalPackageEntity>>
}

@Singleton
class CriticalPackageRepositoryImpl @Inject constructor(
    private val criticalPackageDao: CriticalPackageDao,
) : CriticalPackageRepository {

    override suspend fun isCriticalPackage(packageName: String?): Boolean =
        packageName != null && criticalPackageDao.contains(packageName)

    override suspend fun isClockPackage(packageName: String?): Boolean =
        packageName != null && criticalPackageDao.containsClock(packageName)

    override suspend fun isEmergencyPackage(packageName: String?): Boolean =
        packageName != null && criticalPackageDao.containsEmergency(packageName)

    override fun observeCriticalPackages(): Flow<List<CriticalPackageEntity>> = criticalPackageDao.observeAll()
}
