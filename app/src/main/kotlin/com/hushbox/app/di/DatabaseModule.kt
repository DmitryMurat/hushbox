package com.hushbox.app.di

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.ContentAffinityDao
import com.hushbox.app.data.local.SenderAffinityDao
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.ClassifierWeightsPairDao
import com.hushbox.app.data.local.CriticalPackageDao
import com.hushbox.app.data.local.DatabaseEncryptionMigrator
import com.hushbox.app.data.local.DatabaseKeyProvider
import com.hushbox.app.data.local.DatabaseUnavailableException
import com.hushbox.app.data.local.Migrations
import com.hushbox.app.data.local.SqlCipherNative
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationFeatureDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideAppDatabase(
        @ApplicationContext context: Context,
        keyProvider: DatabaseKeyProvider,
    ): AppDatabase {
        if (!SqlCipherNative.ensureLoaded(context)) {
            throw DatabaseUnavailableException(
                SqlCipherNative.lastFailure ?: UnsatisfiedLinkError("libsqlcipher.so not loaded"),
            )
        }
        val passphrase = keyProvider.getOrCreatePassphrase()
        // Существующие установки хранили hushbox.db нешифрованной. Конвертация
        // выполняется один раз, до первого открытия БД самим Room.
        DatabaseEncryptionMigrator.migrateIfNeeded(context.getDatabasePath("hushbox.db"), passphrase)

        return Room.databaseBuilder(context, AppDatabase::class.java, "hushbox.db")
            .openHelperFactory(SupportOpenHelperFactory(passphrase))
            // Начиная с version = 3 любое изменение схемы обязано сопровождаться
            // Migration в Migrations.kt, чтобы сохранённые оповещения переносились,
            // а не терялись.
            .addMigrations(*Migrations.ALL)
            // На свежей установке Room создаёт таблицы сразу по Entity, минуя миграции — поэтому
            // дефолтные строки critical_packages нужно досеять и здесь.
            .addCallback(
                object : RoomDatabase.Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        Migrations.seedDefaultCriticalPackages(db)
                    }
                },
            )
            .build()
    }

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
    @Singleton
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
