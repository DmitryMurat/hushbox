package com.hushbox.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ClassifierWeightsPairDao {

    @Query("SELECT * FROM classifier_weights_pair WHERE packageName = :packageName AND channelId = :channelId")
    suspend fun get(packageName: String, channelId: String): ClassifierWeightsPairEntity?

    @Query("SELECT * FROM classifier_weights_pair")
    fun observeAll(): Flow<List<ClassifierWeightsPairEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ClassifierWeightsPairEntity)

    @Query("DELETE FROM classifier_weights_pair")
    suspend fun deleteAll()

    /** Используется при откате коррекции приоритета ([com.hushbox.app.notification.ClassifierFeedbackUseCase.revertCorrection])
     *  для пары, у которой до коррекции строки весов вообще не было — восстанавливает именно
     *  отсутствие строки (пара ещё не обучена), а не только что засеянную от общей модели. */
    @Query("DELETE FROM classifier_weights_pair WHERE packageName = :packageName AND channelId = :channelId")
    suspend fun deleteFor(packageName: String, channelId: String)

    /** Ретеншн (см. [com.hushbox.app.notification.NotificationRetentionRunner]). */
    @Query("DELETE FROM classifier_weights_pair WHERE updatedAt < :threshold")
    suspend fun deleteOlderThan(threshold: Long): Int
}
