package com.hushbox.app.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.notification.CriticalAppType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CriticalPackageDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var dao: CriticalPackageDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries()
            // Room's default invalidation-tracker executor is a real background thread that can
            // outlive the test's Robolectric sandbox; forcing it synchronous avoids that race.
            .setQueryExecutor(Runnable::run)
            .setTransactionExecutor(Runnable::run)
            .build()
        dao = database.criticalPackageDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `contains is false for a package that was never inserted`() = runTest {
        assertFalse(dao.contains("com.example.other"))
    }

    @Test
    fun `upsert then contains round-trips a package`() = runTest {
        dao.upsert(CriticalPackageEntity("com.google.android.calendar", CriticalAppType.CALENDAR))

        assertTrue(dao.contains("com.google.android.calendar"))
        assertFalse(dao.contains("com.example.other"))
    }

    @Test
    fun `delete removes a previously inserted package`() = runTest {
        dao.upsert(CriticalPackageEntity("com.android.mms", CriticalAppType.SMS))
        dao.delete("com.android.mms")

        assertFalse(dao.contains("com.android.mms"))
    }

    @Test
    fun `observeAll reflects inserted rows with their type`() = runTest {
        dao.upsert(CriticalPackageEntity("com.android.deskclock", CriticalAppType.CLOCK))
        dao.upsert(CriticalPackageEntity("com.google.android.apps.messaging", CriticalAppType.SMS))

        val all = dao.observeAll().first()
        assertEquals(2, all.size)
        assertEquals(CriticalAppType.CLOCK, all.first { it.packageName == "com.android.deskclock" }.appType)
        assertEquals(CriticalAppType.SMS, all.first { it.packageName == "com.google.android.apps.messaging" }.appType)
    }

    @Test
    fun `seedDefaultCriticalPackages populates the known calendar, clock and SMS packages`() = runTest {
        Migrations.seedDefaultCriticalPackages(database.openHelper.writableDatabase)

        assertTrue(dao.contains("com.google.android.calendar"))
        assertTrue(dao.contains("com.coloros.alarmclock"))
        assertTrue(dao.contains("com.google.android.apps.messaging"))
        assertFalse(dao.contains("com.example.other"))
    }

    @Test
    fun `seedDefaultCriticalPackages populates known dialer packages as PHONE`() = runTest {
        Migrations.seedDefaultCriticalPackages(database.openHelper.writableDatabase)

        assertTrue(dao.contains("com.google.android.dialer"))
        val all = dao.observeAll().first()
        assertEquals(CriticalAppType.PHONE, all.first { it.packageName == "com.google.android.dialer" }.appType)
    }

    @Test
    fun `containsClock is true only for a CLOCK package, not other types`() = runTest {
        dao.upsert(CriticalPackageEntity("com.android.deskclock", CriticalAppType.CLOCK))
        dao.upsert(CriticalPackageEntity("com.google.android.calendar", CriticalAppType.CALENDAR))

        assertTrue(dao.containsClock("com.android.deskclock"))
        assertFalse(dao.containsClock("com.google.android.calendar"))
        assertFalse(dao.containsClock("com.example.other"))
    }

    @Test
    fun `containsEmergency is true only for an EMERGENCY package, not other types`() = runTest {
        dao.upsert(CriticalPackageEntity("com.android.cellbroadcastreceiver", CriticalAppType.EMERGENCY))
        dao.upsert(CriticalPackageEntity("com.google.android.calendar", CriticalAppType.CALENDAR))

        assertTrue(dao.containsEmergency("com.android.cellbroadcastreceiver"))
        assertFalse(dao.containsEmergency("com.google.android.calendar"))
        assertFalse(dao.containsEmergency("com.example.other"))
    }

    @Test
    fun `seedDefaultCriticalPackages populates the known cell broadcast receiver packages as EMERGENCY`() = runTest {
        Migrations.seedDefaultCriticalPackages(database.openHelper.writableDatabase)

        assertTrue(dao.containsEmergency("com.android.cellbroadcastreceiver"))
        assertTrue(dao.containsEmergency("com.google.android.cellbroadcastreceiver"))
    }

    @Test
    fun `seedDefaultCriticalPackages is idempotent when called twice`() = runTest {
        // INSERT OR IGNORE — вызов сида дважды (например, при гонке между Callback.onCreate и
        // Migration) не должен падать на конфликте PK или дублировать строки.
        Migrations.seedDefaultCriticalPackages(database.openHelper.writableDatabase)
        val countAfterFirstSeed = dao.observeAll().first().size

        Migrations.seedDefaultCriticalPackages(database.openHelper.writableDatabase)

        assertEquals(countAfterFirstSeed, dao.observeAll().first().size)
    }
}
