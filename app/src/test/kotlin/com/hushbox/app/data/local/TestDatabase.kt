package com.hushbox.app.data.local

import com.hushbox.app.data.local.resetHushboxRetentionStorage
import com.hushbox.app.data.local.retentionStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.notification.ContentTemplatePromoter
import com.hushbox.app.notification.RetentionStore

/**
 * In-memory [AppDatabase] для DAO-тестов. Room's default invalidation-tracker executor — реальный
 * фоновый поток, способный пережить Robolectric-песочницу теста; принудительно синхронные
 * query/transaction executor'ы устраняют эту гонку.
 */
fun createInMemoryTestDatabase(): AppDatabase =
    Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext(),
        AppDatabase::class.java,
    ).allowMainThreadQueries()
        .setQueryExecutor(Runnable::run)
        .setTransactionExecutor(Runnable::run)
        .build()

/** Тестовый [com.hushbox.app.data.repository.ClassifierDataRepositoryImpl] с полным набором DAO. */
fun AppDatabase.classifierDataRepository() =
    com.hushbox.app.data.repository.ClassifierDataRepositoryImpl(
        notificationFeatureDao(),
        notificationEventDao(),
        appAffinityDao(),
        classifierWeightsDao(),
        classifierWeightsPairDao(),
        contentAffinityDao(),
        senderAffinityDao(),
    )

/** [ContentTemplatePromoter] с дефолтным ретеншном 30 дней для тестов feedback/шаблонов. */
fun AppDatabase.contentTemplatePromoter(): ContentTemplatePromoter {
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    context.resetHushboxRetentionStorage()
    return ContentTemplatePromoter(classifierDataRepository(), context.retentionStore())
}
