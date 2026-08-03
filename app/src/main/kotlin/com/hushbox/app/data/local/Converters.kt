package com.hushbox.app.data.local

import androidx.room.TypeConverter

class Converters {
    @TypeConverter
    fun fromEventType(value: NotificationEventType): String = value.name

    @TypeConverter
    fun toEventType(value: String): NotificationEventType = NotificationEventType.valueOf(value)
}
