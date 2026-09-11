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

    /** Как [countByTemplate], но только с [postedAt] не раньше [sincePostedAt] (окно ретеншна). */
    @Query(
        """
        SELECT COUNT(*) FROM notification_features f
        INNER JOIN notifications n ON n.id = f.notificationId
        WHERE n.packageName = :packageName
          AND IFNULL(f.channelId, '') = :channelId
          AND f.templateId = :templateId
          AND n.postedAt >= :sincePostedAt
        """,
    )
    suspend fun countByTemplateSince(
        packageName: String,
        channelId: String,
        templateId: String,
        sincePostedAt: Long,
    ): Int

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

    /** Как [templateUniqueness], но только в окне [sincePostedAt]..∞ по [NotificationEntity.postedAt]. */
    @Query(
        """
        SELECT COUNT(*) AS total,
               COUNT(DISTINCT f.templateId) AS distinctTemplates
        FROM notification_features f
        INNER JOIN notifications n ON n.id = f.notificationId
        WHERE n.packageName = :packageName
          AND IFNULL(f.channelId, '') = :channelId
          AND n.postedAt >= :sincePostedAt
        """,
    )
    suspend fun templateUniquenessSince(
        packageName: String,
        channelId: String,
        sincePostedAt: Long,
    ): TemplateUniquenessCounts

    /** Все карточки с [templateId] в окне — источник для backfill [ContentAffinityEntity]. */
    @Query(
        """
        SELECT n.id AS notificationId,
               n.postedAt AS postedAt,
               n.classifiedPriority AS classifiedPriority,
               n.correctedPriority AS correctedPriority
        FROM notification_features f
        INNER JOIN notifications n ON n.id = f.notificationId
        WHERE n.packageName = :packageName
          AND IFNULL(f.channelId, '') = :channelId
          AND f.templateId = :templateId
          AND n.postedAt >= :sincePostedAt
        ORDER BY n.postedAt ASC
        """,
    )
    suspend fun findTemplateNotificationsSince(
        packageName: String,
        channelId: String,
        templateId: String,
        sincePostedAt: Long,
    ): List<TemplateNotificationRow>
    /** Как [countByTemplateSince], но только для карточек с [notifications.title] = [senderId]. */
    @Query(
        """
        SELECT COUNT(*) FROM notification_features f
        INNER JOIN notifications n ON n.id = f.notificationId
        WHERE n.packageName = :packageName
          AND IFNULL(f.channelId, '') = :channelId
          AND f.templateId = :templateId
          AND n.title = :senderId
          AND n.postedAt >= :sincePostedAt
        """,
    )
    suspend fun countByTemplateSinceForSender(
        packageName: String,
        channelId: String,
        templateId: String,
        senderId: String,
        sincePostedAt: Long,
    ): Int

    /** Как [templateUniquenessSince], scoped по отправителю (title). */
    @Query(
        """
        SELECT COUNT(*) AS total,
               COUNT(DISTINCT f.templateId) AS distinctTemplates
        FROM notification_features f
        INNER JOIN notifications n ON n.id = f.notificationId
        WHERE n.packageName = :packageName
          AND IFNULL(f.channelId, '') = :channelId
          AND n.title = :senderId
          AND n.postedAt >= :sincePostedAt
        """,
    )
    suspend fun templateUniquenessSinceForSender(
        packageName: String,
        channelId: String,
        senderId: String,
        sincePostedAt: Long,
    ): TemplateUniquenessCounts

    /** Как [findTemplateNotificationsSince], scoped по отправителю. */
    @Query(
        """
        SELECT n.id AS notificationId,
               n.postedAt AS postedAt,
               n.classifiedPriority AS classifiedPriority,
               n.correctedPriority AS correctedPriority
        FROM notification_features f
        INNER JOIN notifications n ON n.id = f.notificationId
        WHERE n.packageName = :packageName
          AND IFNULL(f.channelId, '') = :channelId
          AND f.templateId = :templateId
          AND n.title = :senderId
          AND n.postedAt >= :sincePostedAt
        ORDER BY n.postedAt ASC
        """,
    )
    suspend fun findTemplateNotificationsSinceForSender(
        packageName: String,
        channelId: String,
        templateId: String,
        senderId: String,
        sincePostedAt: Long,
    ): List<TemplateNotificationRow>
}
