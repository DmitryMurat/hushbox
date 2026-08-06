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

    @Query("DELETE FROM notification_features")
    suspend fun deleteAll()
}
