package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppSettingsDao
import com.hushbox.app.data.local.AppSettingsEntity
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/** Закреплённый пользователем приоритет приложения целиком — см. [AppSettingsEntity]. */
interface AppSettingsRepository {
    suspend fun getPinnedPriority(packageName: String): Priority?
    suspend fun setPinnedPriority(packageName: String, priority: Priority, timestamp: Long)
    suspend fun clearPinnedPriority(packageName: String)
    fun observeAppSettings(): Flow<List<AppSettingsEntity>>
}

@Singleton
class AppSettingsRepositoryImpl @Inject constructor(
    private val appSettingsDao: AppSettingsDao,
) : AppSettingsRepository {

    override suspend fun getPinnedPriority(packageName: String): Priority? =
        appSettingsDao.find(packageName)?.pinnedPriority

    override suspend fun setPinnedPriority(packageName: String, priority: Priority, timestamp: Long) =
        appSettingsDao.upsert(AppSettingsEntity(packageName = packageName, pinnedPriority = priority, updatedAt = timestamp))

    override suspend fun clearPinnedPriority(packageName: String) = appSettingsDao.clear(packageName)

    override fun observeAppSettings(): Flow<List<AppSettingsEntity>> = appSettingsDao.observeAll()
}
