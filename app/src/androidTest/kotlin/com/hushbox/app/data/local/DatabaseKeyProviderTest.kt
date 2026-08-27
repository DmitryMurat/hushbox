package com.hushbox.app.data.local

import android.content.Context
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Инструментальный тест (нужен настоящий AndroidKeyStore, поэтому не Robolectric, а androidTest —
 * запускать на устройстве/эмуляторе через `./gradlew connectedAndroidTest`), по образцу
 * [DatabaseEncryptionMigratorTest].
 */
@RunWith(AndroidJUnit4::class)
class DatabaseKeyProviderTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() {
        // Изолируем тесты друг от друга — иначе passphrase, сохранённый одним тестовым методом,
        // "просочился" бы в следующий как уже существующий (идемпотентная ветка getOrCreatePassphrase).
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun getOrCreatePassphraseIsIdempotentAcrossInstances() {
        val first = DatabaseKeyProvider(context).getOrCreatePassphrase()
        val second = DatabaseKeyProvider(context).getOrCreatePassphrase()

        assertTrue(first.contentEquals(second))
    }

    @Test
    fun getOrCreatePassphraseIsIdempotentOnTheSameInstance() {
        val provider = DatabaseKeyProvider(context)

        val first = provider.getOrCreatePassphrase()
        val second = provider.getOrCreatePassphrase()

        assertTrue(first.contentEquals(second))
    }

    @Test
    fun wrappedPassphraseStoredInPrefsIsNotThePlaintextPassphrase() {
        val passphrase = DatabaseKeyProvider(context).getOrCreatePassphrase()

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val wrappedBase64 = prefs.getString(PREF_KEY_CIPHERTEXT, null)
        assertTrue("wrapped_passphrase must be present after getOrCreatePassphrase()", wrappedBase64 != null)

        val wrappedBytes = Base64.decode(wrappedBase64, Base64.NO_WRAP)
        // Реально зашифровано Keystore-ключом (AES/GCM), а не сохранено в открытом виде — сырые
        // байты из SharedPreferences не совпадают байт-в-байт с самим passphrase.
        assertNotEquals(String(passphrase, Charsets.UTF_8), String(wrappedBytes, Charsets.ISO_8859_1))
        assertTrue(!wrappedBytes.contentEquals(passphrase))
    }

    @Test
    fun keyLostFlagIsNotSetForACleanInstall() {
        // Нет обёрнутого passphrase вовсе — обычная первая установка, не перенос.
        assertEquals(false, DatabaseKeyProvider(context).consumeKeyLostFlag())
    }

    @Test
    fun keyLostFlagIsRaisedOnceWhenTheWrappedPassphraseCannotBeDecrypted() {
        // Имитируем облачный/OEM-перенос: обёрнутый passphrase «приехал» с другого устройства,
        // а Keystore-ключ на этом устройстве другой — расшифровка падает AEADBadTagException.
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(PREF_KEY_IV, Base64.encodeToString(ByteArray(12), Base64.NO_WRAP))
            .putString(PREF_KEY_CIPHERTEXT, Base64.encodeToString(ByteArray(48) { 0x7 }, Base64.NO_WRAP))
            .commit()

        val provider = DatabaseKeyProvider(context)
        assertTrue("first call after a failed decrypt must report the key as lost", provider.consumeKeyLostFlag())
        assertEquals("flag is one-shot — cleared after being consumed", false, provider.consumeKeyLostFlag())
    }

    @Test
    fun generatedPassphraseIsA64CharacterHexStringEncodedAsUtf8() {
        val passphrase = DatabaseKeyProvider(context).getOrCreatePassphrase()

        // PASSPHRASE_BYTE_LENGTH = 32 случайных байта -> toHex() даёт 64 hex-символа,
        // которые как UTF-8 (только ASCII-цифры/буквы) занимают ровно 64 байта.
        assertEquals(64, passphrase.size)
        val hex = String(passphrase, Charsets.UTF_8)
        assertEquals(64, hex.length)
        assertTrue(hex.matches(Regex("[0-9a-f]{64}")))
    }

    private companion object {
        const val PREFS_NAME = "hushbox_db_key_store"
        const val PREF_KEY_IV = "wrap_iv"
        const val PREF_KEY_CIPHERTEXT = "wrapped_passphrase"
    }
}
