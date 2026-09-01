package com.hushbox.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider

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
        appAffinityDao(),
        classifierWeightsDao(),
        classifierWeightsPairDao(),
        contentAffinityDao(),
    )
