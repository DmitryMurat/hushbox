package com.hushbox.app.data.repository

import com.hushbox.app.data.local.CriticalPackageDao
import com.hushbox.app.data.local.CriticalPackageEntity
import com.hushbox.app.notification.CriticalAppType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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

/**
 * Список редко меняется (десяток-другой предустановленных пакетов, засеянных миграцией) и в рантайме
 * приложения вообще не пишется — единственная точка записи в `critical_packages` сейчас это
 * SQL-миграция схемы, а не код репозитория. Поэтому кэш здесь — простейший вариант: ленивая
 * однократная загрузка на первое обращение, без write-through (писать некуда) и без риска
 * устаревания (писателя, который мог бы разойтись с кэшем, не существует).
 */
@Singleton
class CriticalPackageRepositoryImpl @Inject constructor(
    private val criticalPackageDao: CriticalPackageDao,
) : CriticalPackageRepository {

    @Volatile private var cache: List<CriticalPackageEntity>? = null

    private suspend fun allPackages(): List<CriticalPackageEntity> =
        cache ?: criticalPackageDao.observeAll().first().also { cache = it }

    override suspend fun isCriticalPackage(packageName: String?): Boolean =
        packageName != null && allPackages().any { it.packageName == packageName }

    override suspend fun isClockPackage(packageName: String?): Boolean =
        packageName != null && allPackages().any { it.packageName == packageName && it.appType == CriticalAppType.CLOCK }

    override suspend fun isEmergencyPackage(packageName: String?): Boolean =
        packageName != null && allPackages().any { it.packageName == packageName && it.appType == CriticalAppType.EMERGENCY }

    override fun observeCriticalPackages(): Flow<List<CriticalPackageEntity>> = criticalPackageDao.observeAll()
}
