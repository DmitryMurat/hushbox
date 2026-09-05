package com.hushbox.app.backup

import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.data.local.backupSettingsStore
import com.hushbox.app.data.local.resetHushboxBackupStorage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupSettingsStoreTest {

    private lateinit var store: BackupSettingsStore
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before
    fun setUp() {
        context.resetHushboxBackupStorage()
        store = context.backupSettingsStore()
    }

    @Test
    fun `intervalHours defaults to DEFAULT_BACKUP_INTERVAL_HOURS before any value was ever saved`() = runTest {
        assertEquals(DEFAULT_BACKUP_INTERVAL_HOURS, store.intervalHours.value)
    }

    @Test
    fun `setIntervalHours updates intervalHours`() = runTest {
        store.setIntervalHours(72)

        assertEquals(72, store.intervalHours.value)
    }

    @Test
    fun `backupEnabled defaults to false before any value was ever saved`() = runTest {
        assertFalse(store.backupEnabled.value)
    }

    @Test
    fun `setBackupEnabled updates backupEnabled`() = runTest {
        store.setBackupEnabled(true)

        assertTrue(store.backupEnabled.value)

        store.setBackupEnabled(false)

        assertFalse(store.backupEnabled.value)
    }

    @Test
    fun `setLastSnapshotAt updates lastSnapshotAt`() = runTest {
        store.setLastSnapshotAt(12345L)

        assertEquals(12345L, store.lastSnapshotAt.value)
    }

    @Test
    fun `setLastRestoredSnapshotAt updates lastRestoredSnapshotAt`() = runTest {
        store.setLastRestoredSnapshotAt(6789L)

        assertEquals(6789L, store.lastRestoredSnapshotAt.value)
    }
}
