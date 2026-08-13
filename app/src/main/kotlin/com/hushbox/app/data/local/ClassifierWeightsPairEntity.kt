package com.hushbox.app.data.local

import androidx.room.Entity

/**
 * Веса онлайн-классификатора, персонализированные под конкретную пару пакет+канал — расширение
 * общей ([ClassifierWeightsEntity], singleton) модели. Составной ключ, как в [AppAffinityEntity]:
 * разные каналы одного приложения ведут себя по-разному, усреднять их в одну модель нельзя.
 *
 * `updateCount` — сколько раз именно эта пара участвовала в обучении (не декрементируется ниже 0
 * при `revert`). Используется как мера доверия: при малом `updateCount` инференс сильнее опирается
 * на общую модель ([ClassifierWeightsEntity]), а не на эти веса — см. блендинг в
 * [com.hushbox.app.notification.NotificationClassifier]. Без этого одна-две коррекции новой пары
 * могли бы перевесить и переобучиться на шум.
 *
 * Новая пара сидируется копией текущей общей модели (не [ClassifierWeightsEntity.DEFAULT]), чтобы
 * первый шаг обучения отталкивался от уже накопленного общего знания, а не с нуля.
 */
@Entity(tableName = "classifier_weights_pair", primaryKeys = ["packageName", "channelId"])
data class ClassifierWeightsPairEntity(
    val packageName: String,
    val channelId: String,
    val wBias: Double,
    val wChannelImportance: Double,
    val wCategoryPrior: Double,
    val wAffinity: Double,
    val updateCount: Int,
    val updatedAt: Long,
) {
    /** Проекция в форму, которую понимают [com.hushbox.app.notification.OnlineLogisticRegression.predict]/`update`. */
    fun toWeights(): ClassifierWeightsEntity = ClassifierWeightsEntity(
        wBias = wBias,
        wChannelImportance = wChannelImportance,
        wCategoryPrior = wCategoryPrior,
        wAffinity = wAffinity,
        updatedAt = updatedAt,
    )

    fun withUpdatedWeights(updated: ClassifierWeightsEntity, updateCount: Int): ClassifierWeightsPairEntity = copy(
        wBias = updated.wBias,
        wChannelImportance = updated.wChannelImportance,
        wCategoryPrior = updated.wCategoryPrior,
        wAffinity = updated.wAffinity,
        updateCount = updateCount,
        updatedAt = updated.updatedAt,
    )

    companion object {
        /** Сидирует новую пару копией текущей общей модели — первый шаг обучения пары отталкивается
         *  от уже накопленного общего знания, а не с нуля (см. [ClassifierWeightsEntity.DEFAULT]). */
        fun seedFrom(global: ClassifierWeightsEntity, packageName: String, channelId: String): ClassifierWeightsPairEntity =
            ClassifierWeightsPairEntity(
                packageName = packageName,
                channelId = channelId,
                wBias = global.wBias,
                wChannelImportance = global.wChannelImportance,
                wCategoryPrior = global.wCategoryPrior,
                wAffinity = global.wAffinity,
                updateCount = 0,
                updatedAt = global.updatedAt,
            )
    }
}
