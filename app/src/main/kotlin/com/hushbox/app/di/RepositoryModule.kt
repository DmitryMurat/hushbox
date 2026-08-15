package com.hushbox.app.di

import com.hushbox.app.data.repository.AppBlacklistRuleRepository
import com.hushbox.app.data.repository.AppBlacklistRuleRepositoryImpl
import com.hushbox.app.data.repository.AppWhitelistRuleRepository
import com.hushbox.app.data.repository.AppWhitelistRuleRepositoryImpl
import com.hushbox.app.data.repository.BackupRepository
import com.hushbox.app.data.repository.BackupRepositoryImpl
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.ClassifierDataRepositoryImpl
import com.hushbox.app.data.repository.CriticalPackageRepository
import com.hushbox.app.data.repository.CriticalPackageRepositoryImpl
import com.hushbox.app.data.repository.FeedbackRepository
import com.hushbox.app.data.repository.FeedbackRepositoryImpl
import com.hushbox.app.data.repository.NotificationEventRepository
import com.hushbox.app.data.repository.NotificationEventRepositoryImpl
import com.hushbox.app.data.repository.NotificationRepository
import com.hushbox.app.data.repository.NotificationRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindNotificationRepository(impl: NotificationRepositoryImpl): NotificationRepository

    @Binds
    @Singleton
    abstract fun bindNotificationEventRepository(impl: NotificationEventRepositoryImpl): NotificationEventRepository

    @Binds
    @Singleton
    abstract fun bindClassifierDataRepository(impl: ClassifierDataRepositoryImpl): ClassifierDataRepository

    @Binds
    @Singleton
    abstract fun bindAppWhitelistRuleRepository(impl: AppWhitelistRuleRepositoryImpl): AppWhitelistRuleRepository

    @Binds
    @Singleton
    abstract fun bindAppBlacklistRuleRepository(impl: AppBlacklistRuleRepositoryImpl): AppBlacklistRuleRepository

    @Binds
    @Singleton
    abstract fun bindCriticalPackageRepository(impl: CriticalPackageRepositoryImpl): CriticalPackageRepository

    @Binds
    @Singleton
    abstract fun bindFeedbackRepository(impl: FeedbackRepositoryImpl): FeedbackRepository

    @Binds
    @Singleton
    abstract fun bindBackupRepository(impl: BackupRepositoryImpl): BackupRepository
}
