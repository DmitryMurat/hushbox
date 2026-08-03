package com.hushbox.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Таблица-синглтон (одна строка, `id = 0`), не key-value: набор признаков фиксирован и мал —
 * типобезопасность важнее гибкости. Дефолты подобраны так, чтобы **до всякой персонализации**
 * модель вела себя как rule-based [com.hushbox.app.notification.NotificationClassifier] Фазы 2:
 * `wChannelImportance`/`wCategoryPrior` положительны, `wAffinity` = 0 (без личных данных пока нет).
 */
@Entity(tableName = "classifier_weights")
data class ClassifierWeightsEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val wBias: Double,
    val wChannelImportance: Double,
    val wCategoryPrior: Double,
    val wAffinity: Double,
    val updatedAt: Long,
) {
    companion object {
        const val SINGLETON_ID = 0

        // wBias = -1.0 калибрует порог 0.5 так, что channelImportance=DEFAULT (норм. 0.6) и
        // нейтральная категория при неизвестном канале (норм. 0.5, priorCategory=0) обе дают
        // z=0 -> IMPORTANT — ровно то же пороговое поведение, что и в rule-based Фазе 2.
        val DEFAULT = ClassifierWeightsEntity(
            wBias = -1.0,
            wChannelImportance = 2.0,
            wCategoryPrior = 1.0,
            wAffinity = 0.0,
            updatedAt = 0L,
        )
    }
}
