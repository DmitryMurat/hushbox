package com.hushbox.app.data.repository

import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationEventEntity
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

interface NotificationRepository {
    fun observeAll(): Flow<List<NotificationEntity>>
    suspend fun upsert(entity: NotificationEntity): Long
    suspend fun recordEvent(event: NotificationEventEntity)
}

@Singleton
class NotificationRepositoryImpl @Inject constructor(
    private val notificationDao: NotificationDao,
    private val notificationEventDao: NotificationEventDao,
) : NotificationRepository {

    override fun observeAll(): Flow<List<NotificationEntity>> = notificationDao.observeAll()

    override suspend fun upsert(entity: NotificationEntity): Long = notificationDao.upsert(entity)

    override suspend fun recordEvent(event: NotificationEventEntity) = notificationEventDao.insert(event)
}
