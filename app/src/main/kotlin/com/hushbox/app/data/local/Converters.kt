package com.hushbox.app.data.local

import androidx.room.TypeConverter
import com.hushbox.app.notification.CriticalAppType
import com.hushbox.app.notification.Priority

class Converters {
    @TypeConverter
    fun fromEventType(value: NotificationEventType): String = value.name

    @TypeConverter
    fun toEventType(value: String): NotificationEventType = NotificationEventType.valueOf(value)

    @TypeConverter
    fun fromPriority(value: Priority): String = value.name

    @TypeConverter
    fun toPriority(value: String): Priority = Priority.valueOf(value)

    @TypeConverter
    fun fromCriticalAppType(value: CriticalAppType): String = value.name

    @TypeConverter
    fun toCriticalAppType(value: String): CriticalAppType = CriticalAppType.valueOf(value)

    @TypeConverter
    fun fromRuleKind(value: RuleKind): String = value.name

    @TypeConverter
    fun toRuleKind(value: String): RuleKind = RuleKind.valueOf(value)
}
