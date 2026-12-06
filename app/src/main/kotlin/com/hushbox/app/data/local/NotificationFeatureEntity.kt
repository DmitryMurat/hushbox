package com.hushbox.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 1:1 c [NotificationEntity]. Отдельная таблица, чтобы новые признаки классификатора
 * (Фаза 2-3) добавлялись миграцией только сюда, не трогая основную таблицу уведомлений.
 */
@Entity(
    tableName = "notification_features",
    foreignKeys = [
        ForeignKey(
            entity = NotificationEntity::class,
            parentColumns = ["id"],
            childColumns = ["notificationId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["channelId", "templateId"])],
)
data class NotificationFeatureEntity(
    @PrimaryKey val notificationId: Long,
    val appCategory: Int?,
    val channelId: String?,
    val channelImportance: Int?,
    val hasSensitiveKeyword: Boolean,
    val hourOfDay: Int,
    /** `Notification.category` совпал с CATEGORY_CALL/CATEGORY_ALARM — жёсткий CRITICAL-оверрайд в
     * [com.hushbox.app.notification.NotificationClassifier], не завязанный на конкретный пакет (см.
     * [com.hushbox.app.data.local.CriticalPackageEntity], который покрывает только известные заранее
     * дозвонщики/часы). Ловит сторонние VoIP-звонки (мессенджеры) и будильники не из seed-списка. */
    val isCallOrAlarmCategory: Boolean = false,
    /** Сырое значение `Notification.category` (например "call", "alarm", "reminder") — только для
     * экрана отладки, см. [isCallOrAlarmCategory] для решающего правила. */
    val notificationCategory: String? = null,
    /** Хеш нормализованного title+text (см. [com.hushbox.app.notification.NotificationTemplateFingerprint]).
     *  Ключ третьего уровня персонализации; `null` у строк, поставленных до миграции 38→39. */
    val templateId: String? = null,
    /** Короткая нормализованная превью-строка для debug, не второй полный текст. */
    val templatePreview: String? = null,
    /**
     * Уведомление, у которого Android выставил [android.service.notification.NotificationListenerService.Ranking.hasSensitiveContent]
     * и подменил текст заглушкой. Признак технический (не строка заглушки) и не зависит от
     * пакета. Если приложение или отправитель SMS уже фильтруется, шторка снимается как у
     * обычного уведомления. На «Сегодня» заглушка скрыта, если пакет есть в списке. В вектор
     * модели не входит.
     */
    @ColumnInfo(defaultValue = "0")
    val systemRedactedSensitive: Boolean = false,
)
