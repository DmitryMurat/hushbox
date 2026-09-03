package com.hushbox.app.data.repository

import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.CriticalPackageEntity
import com.hushbox.app.data.local.createInMemoryTestDatabase
import com.hushbox.app.notification.CriticalAppType
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CriticalPackageRepositoryImplTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: CriticalPackageRepositoryImpl

    @Before
    fun setUp() {
        database = createInMemoryTestDatabase()
        repository = CriticalPackageRepositoryImpl(database.criticalPackageDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `lookup returns type for known packages and null otherwise`() = runTest {
        database.criticalPackageDao().upsert(CriticalPackageEntity("com.bank", CriticalAppType.BANKING))
        database.criticalPackageDao().upsert(CriticalPackageEntity("com.clock", CriticalAppType.CLOCK))
        database.criticalPackageDao().upsert(CriticalPackageEntity("com.wea", CriticalAppType.EMERGENCY))

        assertEquals(CriticalAppType.BANKING, repository.lookup("com.bank"))
        assertEquals(CriticalAppType.CLOCK, repository.lookup("com.clock"))
        assertEquals(CriticalAppType.EMERGENCY, repository.lookup("com.wea"))
        assertNull(repository.lookup("com.unknown"))
        assertNull(repository.lookup(null))
    }

    @Test
    fun `isClock and isEmergency are derived from a single lookup`() = runTest {
        database.criticalPackageDao().upsert(CriticalPackageEntity("com.clock", CriticalAppType.CLOCK))
        database.criticalPackageDao().upsert(CriticalPackageEntity("com.wea", CriticalAppType.EMERGENCY))
        database.criticalPackageDao().upsert(CriticalPackageEntity("com.sms", CriticalAppType.SMS))

        assertTrue(repository.isClockPackage("com.clock"))
        assertFalse(repository.isClockPackage("com.wea"))
        assertFalse(repository.isClockPackage("com.sms"))

        assertTrue(repository.isEmergencyPackage("com.wea"))
        assertFalse(repository.isEmergencyPackage("com.clock"))
        assertFalse(repository.isEmergencyPackage("com.sms"))

        // В таблице — любой тип, включая CLOCK/EMERGENCY (гейт сам исключает их из CRITICAL).
        assertTrue(repository.isCriticalPackage("com.clock"))
        assertTrue(repository.isCriticalPackage("com.sms"))
        assertFalse(repository.isCriticalPackage("com.unknown"))
    }
}
