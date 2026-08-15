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
        ClassifierWeightsEntity::class,
        ClassifierWeightsPairEntity::class,
        CriticalPackageEntity::class,
        AppWhitelistRuleEntity::class,
        AppBlacklistRuleEntity::class,
    ],
    version = 30,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun notificationDao(): NotificationDao
    abstract fun notificationFeatureDao(): NotificationFeatureDao
    abstract fun notificationEventDao(): NotificationEventDao
    abstract fun appAffinityDao(): AppAffinityDao
    abstract fun classifierWeightsDao(): ClassifierWeightsDao
    abstract fun classifierWeightsPairDao(): ClassifierWeightsPairDao
    abstract fun criticalPackageDao(): CriticalPackageDao
    abstract fun appWhitelistRuleDao(): AppWhitelistRuleDao
    abstract fun appBlacklistRuleDao(): AppBlacklistRuleDao
}
