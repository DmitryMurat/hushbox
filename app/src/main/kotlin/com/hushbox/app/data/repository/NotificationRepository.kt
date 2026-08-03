package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.NotificationFeatureEntity
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

interface NotificationRepository {
    fun observeAll(): Flow<List<NotificationEntity>>
    suspend fun upsert(entity: NotificationEntity): Long
    suspend fun recordEvent(event: NotificationEventEntity)

    /** Записывает событие по системному ключу уведомления; не создаёт запись, если она неизвестна. */
    suspend fun recordEventForKey(notificationKey: String, eventType: NotificationEventType, timestamp: Long)

    suspend fun saveFeatures(entity: NotificationFeatureEntity)
    suspend fun getFeatures(notificationId: Long): NotificationFeatureEntity?
    suspend fun getAffinity(packageName: String): AppAffinityEntity?
}

@Singleton
class NotificationRepositoryImpl @Inject constructor(
    private val notificationDao: NotificationDao,
    private val notificationEventDao: NotificationEventDao,
    private val notificationFeatureDao: NotificationFeatureDao,
    private val appAffinityDao: AppAffinityDao,
) : NotificationRepository {

    override fun observeAll(): Flow<List<NotificationEntity>> = notificationDao.observeAll()

    override suspend fun upsert(entity: NotificationEntity): Long = notificationDao.upsert(entity)

    override suspend fun recordEvent(event: NotificationEventEntity) = notificationEventDao.insert(event)

    override suspend fun recordEventForKey(notificationKey: String, eventType: NotificationEventType, timestamp: Long) {
        val notificationId = notificationDao.findIdByKey(notificationKey) ?: return
        notificationEventDao.insert(
            NotificationEventEntity(
                notificationId = notificationId,
                eventType = eventType,
                timestamp = timestamp,
            ),
        )

        // app_affinity — только задел под Фазу 3, здесь лишь собирается, в классификации не используется.
        when (eventType) {
            NotificationEventType.OPENED -> {
                val packageName = notificationDao.findPackageNameByKey(notificationKey) ?: return
                appAffinityDao.incrementOpen(packageName, timestamp)
            }
            NotificationEventType.DISMISSED -> {
                val packageName = notificationDao.findPackageNameByKey(notificationKey) ?: return
                appAffinityDao.incrementDismiss(packageName, timestamp)
            }
            else -> Unit
        }
    }

    override suspend fun saveFeatures(entity: NotificationFeatureEntity) = notificationFeatureDao.upsert(entity)

    override suspend fun getFeatures(notificationId: Long): NotificationFeatureEntity? =
        notificationFeatureDao.findFor(notificationId)

    override suspend fun getAffinity(packageName: String): AppAffinityEntity? = appAffinityDao.find(packageName)
}
