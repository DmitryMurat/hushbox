package com.hushbox.app.data.repository

import com.hushbox.app.data.local.CriticalPackageDao
import com.hushbox.app.data.local.CriticalPackageEntity
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/** Жёсткий CRITICAL-оверрайд по пакету (часы/календари/SMS) — см. [CriticalPackageEntity]. */
interface CriticalPackageRepository {
    suspend fun isCriticalPackage(packageName: String?): Boolean
    fun observeCriticalPackages(): Flow<List<CriticalPackageEntity>>
}

@Singleton
class CriticalPackageRepositoryImpl @Inject constructor(
    private val criticalPackageDao: CriticalPackageDao,
) : CriticalPackageRepository {

    override suspend fun isCriticalPackage(packageName: String?): Boolean =
        packageName != null && criticalPackageDao.contains(packageName)

    override fun observeCriticalPackages(): Flow<List<CriticalPackageEntity>> = criticalPackageDao.observeAll()
}
