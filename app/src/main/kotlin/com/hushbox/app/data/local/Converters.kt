package com.hushbox.app.data.local

import androidx.room.TypeConverter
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
}
