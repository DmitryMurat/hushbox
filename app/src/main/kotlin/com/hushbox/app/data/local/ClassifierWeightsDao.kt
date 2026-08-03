package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface ClassifierWeightsDao {

    @Query("SELECT * FROM classifier_weights WHERE id = ${ClassifierWeightsEntity.SINGLETON_ID}")
    suspend fun get(): ClassifierWeightsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ClassifierWeightsEntity)
}
