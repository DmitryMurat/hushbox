package com.hushbox.app.di

import android.content.Context
import androidx.room.Room
import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.ContentAffinityDao
import com.hushbox.app.data.local.SenderAffinityDao
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.ClassifierWeightsPairDao
import com.hushbox.app.data.local.CriticalPackageDao
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationFeatureDao
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import javax.inject.Singleton

/** In-memory замена [DatabaseModule] для тестов на настоящем Hilt-графе (см. MainScreenNavigationTest). */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [DatabaseModule::class])
object TestDatabaseModule {

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()

    @Provides
    fun provideNotificationDao(db: AppDatabase): NotificationDao = db.notificationDao()

    @Provides
    fun provideNotificationFeatureDao(db: AppDatabase): NotificationFeatureDao = db.notificationFeatureDao()

    @Provides
    fun provideNotificationEventDao(db: AppDatabase): NotificationEventDao = db.notificationEventDao()

    @Provides
    fun provideAppAffinityDao(db: AppDatabase): AppAffinityDao = db.appAffinityDao()

    @Provides
    fun provideContentAffinityDao(db: AppDatabase): ContentAffinityDao = db.contentAffinityDao()

    @Provides
    fun provideSenderAffinityDao(db: AppDatabase): SenderAffinityDao = db.senderAffinityDao()

    @Provides
    fun provideClassifierWeightsDao(db: AppDatabase): ClassifierWeightsDao = db.classifierWeightsDao()

    @Provides
    fun provideClassifierWeightsPairDao(db: AppDatabase): ClassifierWeightsPairDao = db.classifierWeightsPairDao()

    @Provides
    fun provideCriticalPackageDao(db: AppDatabase): CriticalPackageDao = db.criticalPackageDao()

    @Provides
    fun provideAppRuleDao(db: AppDatabase): AppRuleDao = db.appRuleDao()
}
