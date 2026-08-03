package com.hushbox.app.di

import android.content.Context
import androidx.room.Room
import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppSettingsDao
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationFeatureDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "hushbox.db")
            .fallbackToDestructiveMigration()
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
    fun provideClassifierWeightsDao(db: AppDatabase): ClassifierWeightsDao = db.classifierWeightsDao()

    @Provides
    fun provideAppSettingsDao(db: AppDatabase): AppSettingsDao = db.appSettingsDao()
}
