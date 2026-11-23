package com.hushbox.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        NotificationEntity::class,
        NotificationFeatureEntity::class,
        NotificationEventEntity::class,
        AppAffinityEntity::class,
        ContentAffinityEntity::class,
        SenderAffinityEntity::class,
        ClassifierWeightsEntity::class,
        ClassifierWeightsPairEntity::class,
        CriticalPackageEntity::class,
        AppRuleEntity::class,
    ],
    version = 48,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun notificationDao(): NotificationDao
    abstract fun notificationFeatureDao(): NotificationFeatureDao
    abstract fun notificationEventDao(): NotificationEventDao
    abstract fun appAffinityDao(): AppAffinityDao
    abstract fun contentAffinityDao(): ContentAffinityDao
    abstract fun senderAffinityDao(): SenderAffinityDao
    abstract fun classifierWeightsDao(): ClassifierWeightsDao
    abstract fun classifierWeightsPairDao(): ClassifierWeightsPairDao
    abstract fun criticalPackageDao(): CriticalPackageDao
    abstract fun appRuleDao(): AppRuleDao
}
