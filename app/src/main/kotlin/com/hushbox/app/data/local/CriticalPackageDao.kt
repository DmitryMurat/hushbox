package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CriticalPackageDao {

    @Query("SELECT EXISTS(SELECT 1 FROM critical_packages WHERE packageName = :packageName)")
    suspend fun contains(packageName: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM critical_packages WHERE packageName = :packageName AND appType = 'CLOCK')")
    suspend fun containsClock(packageName: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM critical_packages WHERE packageName = :packageName AND appType = 'EMERGENCY')")
    suspend fun containsEmergency(packageName: String): Boolean

    @Query("SELECT * FROM critical_packages ORDER BY packageName")
    fun observeAll(): Flow<List<CriticalPackageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CriticalPackageEntity)

    @Query("DELETE FROM critical_packages WHERE packageName = :packageName")
    suspend fun delete(packageName: String)
}
