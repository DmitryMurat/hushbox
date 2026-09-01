package com.hushbox.app.data.local

import android.database.sqlite.SQLiteDatabase as AndroidSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hushbox.app.data.local.SqlCipherNative
import java.io.File
import java.security.SecureRandom
import net.zetetic.database.sqlcipher.SQLiteDatabase as CipherSQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Инструментальный тест (нужен реальный native sqlcipher.so, поэтому не Robolectric,
 * а androidTest — запускать на устройстве/эмуляторе через `./gradlew connectedAndroidTest`).
 */
@RunWith(AndroidJUnit4::class)
class DatabaseEncryptionMigratorTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var dbFile: File
    private lateinit var passphrase: ByteArray

    @Before
    fun setUp() {
        SqlCipherNative.ensureLoaded(context)
        dbFile = File(context.cacheDir, "migrator_test_${System.nanoTime()}.db")
        deleteDbFiles(dbFile)
        passphrase = ByteArray(32)
            .also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
            .toByteArray(Charsets.UTF_8)
    }

    @After
    fun tearDown() {
        deleteDbFiles(dbFile)
    }

    @Test
    fun migratesPlaintextDatabasePreservingData() {
        createPlaintextFixture(dbFile)

        DatabaseEncryptionMigrator.migrateIfNeeded(dbFile, passphrase)

        assertTrue(dbFile.exists())
        assertFalse(isPlaintext(dbFile))

        CipherSQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            String(passphrase, Charsets.UTF_8),
            null,
            CipherSQLiteDatabase.OPEN_READONLY,
            null,
        ).use { db ->
            db.rawQuery("SELECT value FROM notes ORDER BY id", null).use { cursor ->
                val values = generateSequence { if (cursor.moveToNext()) cursor.getString(0) else null }.toList()
                assertEquals(listOf("first", "second"), values)
            }
        }
    }

    @Test
    fun doesNothingWhenDatabaseFileIsMissing() {
        DatabaseEncryptionMigrator.migrateIfNeeded(dbFile, passphrase)

        assertFalse(dbFile.exists())
    }

    @Test
    fun isNoOpOnAlreadyEncryptedDatabase() {
        createPlaintextFixture(dbFile)
        DatabaseEncryptionMigrator.migrateIfNeeded(dbFile, passphrase)
        val encryptedLength = dbFile.length()

        DatabaseEncryptionMigrator.migrateIfNeeded(dbFile, passphrase)

        assertEquals(encryptedLength, dbFile.length())
    }

    private fun createPlaintextFixture(file: File) {
        AndroidSQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, value TEXT NOT NULL)")
            db.execSQL("INSERT INTO notes (value) VALUES ('first')")
            db.execSQL("INSERT INTO notes (value) VALUES ('second')")
        }
    }

    private fun isPlaintext(file: File): Boolean {
        val expectedHeader = "SQLite format 3".toByteArray(Charsets.US_ASCII) + byteArrayOf(0)
        val header = ByteArray(expectedHeader.size)
        file.inputStream().use { it.read(header) }
        return header.contentEquals(expectedHeader)
    }

    private fun deleteDbFiles(file: File) {
        file.delete()
        File(file.parentFile, "${file.name}-wal").delete()
        File(file.parentFile, "${file.name}-shm").delete()
        File(file.parentFile, "${file.name}-journal").delete()
        File(file.parentFile, "${file.name}.pre-encryption-bak").delete()
        File(file.parentFile, "${file.name}.encrypting-tmp").delete()
    }
}
