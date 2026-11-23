package com.hushbox.app.data.local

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
        database = createInMemoryTestDatabase()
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
    fun `seedDefaultCriticalPackages populates additional banks, ColorOS and AOSP defaults`() = runTest {
        Migrations.seedDefaultCriticalPackages(database.openHelper.writableDatabase)

        val all = dao.observeAll().first().associate { it.packageName to it.appType }
        assertEquals(CriticalAppType.BANKING, all["ru.rshb.dbo"])
        assertEquals(CriticalAppType.BANKING, all["ru.lewis.dbo"])
        assertEquals(CriticalAppType.BANKING, all["com.yandex.bank"])
        assertEquals(CriticalAppType.BANKING, all["ru.sberbank_sbbol"])
        assertEquals(CriticalAppType.BANKING, all["ru.nspk.mirpay"])
        // Топ-20: актуальный ПСБ, Новиком, «Россия», НРБанк, ЮниКредит.
        assertEquals(CriticalAppType.BANKING, all["logo.com.mbanking"])
        assertEquals(CriticalAppType.BANKING, all["com.bssys.novikomretail"])
        assertEquals(CriticalAppType.BANKING, all["ru.artsofte.russiafl"])
        assertEquals(CriticalAppType.BANKING, all["com.bifit.nrb"])
        assertEquals(CriticalAppType.BANKING, all["ru.unicredit.android"])
        assertEquals(CriticalAppType.CALENDAR, all["com.oplus.calendar"])
        assertEquals(CriticalAppType.CALENDAR, all["com.transsion.calendar"])
        assertEquals(CriticalAppType.CLOCK, all["com.transsion.deskclock"])
        assertEquals(CriticalAppType.PHONE, all["com.oplus.dialer"])
        assertEquals(CriticalAppType.PHONE, all["com.android.contacts"])
        assertEquals(CriticalAppType.PHONE, all["com.samsung.android.incallui"])
        assertEquals(CriticalAppType.PHONE, all["com.tecno.dialer"])
        assertEquals(CriticalAppType.PHONE, all["com.google.android.apps.dialer"])
        assertEquals(CriticalAppType.SMS, all["com.android.messaging"])
        assertEquals(CriticalAppType.SMS, all["com.oplus.mms"])
    }

    @Test
    fun `seedDefaultCriticalPackages populates known authenticator packages as AUTH`() = runTest {
        Migrations.seedDefaultCriticalPackages(database.openHelper.writableDatabase)

        val all = dao.observeAll().first().associate { it.packageName to it.appType }
        assertEquals(CriticalAppType.AUTH, all["com.google.android.apps.authenticator2"])
        assertEquals(CriticalAppType.AUTH, all["com.azure.authenticator"])
        assertEquals(CriticalAppType.AUTH, all["com.authy.authy"])
        assertEquals(CriticalAppType.AUTH, all["ru.yandex.key"])
        assertEquals(CriticalAppType.AUTH, all["com.beemdevelopment.aegis"])
        assertEquals(CriticalAppType.AUTH, all["com.twofasapp"])
        assertEquals(CriticalAppType.AUTH, all["com.duosecurity.duomobile"])
        assertEquals(CriticalAppType.AUTH, all["com.okta.android.auth"])
        assertEquals(CriticalAppType.AUTH, all["com.bitwarden.authenticator"])
        assertEquals(CriticalAppType.AUTH, all["proton.android.authenticator"])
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
