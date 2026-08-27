package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ClassifierWeightsDao {

    @Query("SELECT * FROM classifier_weights WHERE id = ${ClassifierWeightsEntity.SINGLETON_ID}")
    suspend fun get(): ClassifierWeightsEntity?

    /** Flow-наблюдение за синглтоном весов — для [com.hushbox.app.notification.NotificationEnricher],
     *  чтобы revert/restore обновляли EnrichmentContext без побочной эмиссии affinity/pair. */
    @Query("SELECT * FROM classifier_weights WHERE id = ${ClassifierWeightsEntity.SINGLETON_ID}")
    fun observe(): Flow<ClassifierWeightsEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ClassifierWeightsEntity)
}
