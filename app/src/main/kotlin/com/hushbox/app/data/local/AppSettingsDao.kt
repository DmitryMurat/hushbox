package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface AppSettingsDao {

    @Query("SELECT * FROM app_settings WHERE packageName = :packageName")
    suspend fun find(packageName: String): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppSettingsEntity)

    @Query("DELETE FROM app_settings WHERE packageName = :packageName")
    suspend fun clear(packageName: String)
}
