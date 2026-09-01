package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface NotificationFeatureDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: NotificationFeatureEntity)

    @Query("SELECT * FROM notification_features WHERE notificationId = :notificationId")
    suspend fun findFor(notificationId: Long): NotificationFeatureEntity?

    /** Batch-версия [findFor] — избегает N+1 запросов при обогащении списка уведомлений признаками. */
    @Query("SELECT * FROM notification_features WHERE notificationId IN (:notificationIds)")
    suspend fun findFor(notificationIds: List<Long>): List<NotificationFeatureEntity>

    @Query("DELETE FROM notification_features")
    suspend fun deleteAll()

    /**
     * Каналы данного пакета, уже встречавшиеся в истории оповещений — источник выбора канала
     * в форме правила (см. [com.hushbox.app.data.local.AppRuleEntity]): полный список каналов
     * чужого приложения через NotificationManager недоступен без привилегий.
     */
    @Query(
        """
        SELECT DISTINCT nf.channelId FROM notification_features nf
        INNER JOIN notifications n ON n.id = nf.notificationId
        WHERE n.packageName = :packageName AND nf.channelId IS NOT NULL
        """,
    )
    suspend fun findDistinctChannelsForPackage(packageName: String): List<String>

    /** Сколько карточек этой пары пакет+канал имеют данный [templateId] (включая текущую). */
    @Query(
        """
        SELECT COUNT(*) FROM notification_features f
        INNER JOIN notifications n ON n.id = f.notificationId
        WHERE n.packageName = :packageName
          AND IFNULL(f.channelId, '') = :channelId
          AND f.templateId = :templateId
        """,
    )
    suspend fun countByTemplate(packageName: String, channelId: String, templateId: String): Int

    /** Всего уведомлений пары и сколько среди них различных ненулевых templateId. */
    @Query(
        """
        SELECT COUNT(*) AS total,
               COUNT(DISTINCT f.templateId) AS distinctTemplates
        FROM notification_features f
        INNER JOIN notifications n ON n.id = f.notificationId
        WHERE n.packageName = :packageName AND IFNULL(f.channelId, '') = :channelId
        """,
    )
    suspend fun templateUniqueness(packageName: String, channelId: String): TemplateUniquenessCounts
}
