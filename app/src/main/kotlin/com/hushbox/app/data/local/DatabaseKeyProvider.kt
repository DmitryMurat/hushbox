package com.hushbox.app.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Хранит passphrase для шифрования БД (SQLCipher): сам passphrase живёт только
 * в зашифрованном виде в SharedPreferences, а ключ, которым он обёрнут, никогда
 * не покидает Android Keystore (AndroidKeyStore provider, AES/GCM).
 */
@Singleton
class DatabaseKeyProvider @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /**
     * Возвращает passphrase БД в виде байтов (UTF-8 hex-строка), пригодный для
     * передачи в SupportOpenHelperFactory. При первом вызове генерирует новый
     * случайный passphrase и сохраняет его обёрнутым Keystore-ключом.
     */
    @Synchronized
    fun getOrCreatePassphrase(): ByteArray {
        val existing = readWrappedPassphrase()
        if (existing != null) return existing

        val passphraseHex = ByteArray(PASSPHRASE_BYTE_LENGTH).also { SecureRandom().nextBytes(it) }.toHex()
        val passphraseBytes = passphraseHex.toByteArray(Charsets.UTF_8)
        writeWrappedPassphrase(passphraseBytes)
        return passphraseBytes
    }

    private fun readWrappedPassphrase(): ByteArray? {
        val ivBase64 = prefs.getString(PREF_KEY_IV, null) ?: return null
        val ciphertextBase64 = prefs.getString(PREF_KEY_CIPHERTEXT, null) ?: return null

        // Ключ-обёртка живёт только в AndroidKeyStore и никогда не переживает переустановку —
        // если этот зашифрованный passphrase всё же попал на новую установку в обход
        // data_extraction_rules.xml (сторонний бэкап/перенос данных ОЕМ), расшифровать его
        // новым ключом невозможно (AEADBadTagException). Считаем это отсутствием сохранённого
        // passphrase, а не падением — сама БД тоже нечитаема без старого ключа и будет
        // пересоздана заново с новым passphrase.
        return try {
            val cipher = newWrapCipher()
            val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, Base64.decode(ivBase64, Base64.NO_WRAP))
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateWrapKey(), spec)
            cipher.doFinal(Base64.decode(ciphertextBase64, Base64.NO_WRAP))
        } catch (_: GeneralSecurityException) {
            prefs.edit {
                remove(PREF_KEY_IV)
                remove(PREF_KEY_CIPHERTEXT)
                // Обёрнутый passphrase был, но не расшифровался — Keystore-ключ утрачен, то есть
                // это новое устройство/установка (облачный/OEM-перенос в обход
                // data_extraction_rules.xml). БД пересоздаётся пустой; флаг читает старт приложения,
                // чтобы вернуть пользователя в онбординг (см. [consumeKeyLostFlag] /
                // AppEntryPoint.startBackgroundWork) — иначе восстановленный `hushbox_settings`
                // покажет «всё настроено» поверх пустой БД и невыданного разрешения listener'а.
                putBoolean(PREF_KEY_DB_KEY_LOST, true)
            }
            deleteStaleDatabaseFiles()
            null
        }
    }

    /**
     * Разрешает passphrase (при кросс-девайс переносе именно здесь фиксируется утрата ключа,
     * удаляются stale-файлы БД и ставится флаг), затем возвращает и сбрасывает этот флаг.
     * `true` — БД пришлось пересоздать с нуля на этом запуске.
     */
    @Synchronized
    fun consumeKeyLostFlag(): Boolean {
        getOrCreatePassphrase()
        val lost = prefs.getBoolean(PREF_KEY_DB_KEY_LOST, false)
        if (lost) prefs.edit { remove(PREF_KEY_DB_KEY_LOST) }
        return lost
    }

    // Сама SQLCipher-БД зашифрована утраченным passphrase — новый passphrase её не откроет,
    // и без удаления файла Room упадёт уже на открытии БД вместо этого места.
    private fun deleteStaleDatabaseFiles() {
        listOf("hushbox.db", "hushbox.db-wal", "hushbox.db-shm").forEach { name ->
            context.getDatabasePath(name).delete()
        }
    }

    private fun writeWrappedPassphrase(passphraseBytes: ByteArray) {
        val cipher = newWrapCipher()
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateWrapKey())
        val ciphertext = cipher.doFinal(passphraseBytes)

        prefs.edit {
            putString(PREF_KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            putString(PREF_KEY_CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
        }
    }

    /**
     * Провайдер задан явно. `Cipher.getInstance(transformation)` без него перебирает все
     * зарегистрированные Spi (`Cipher.tryCombinations` → `Provider$Service.newInstance`) —
     * на главном потоке это ANR, даже когда ключ уже лежит в AndroidKeyStore.
     *
     * На ColorOS у провайдера AndroidKeyStore есть ключи, но нет AES/GCM — запрос падает
     * с NoSuchAlgorithmException. Шифр тогда берём у AndroidKeyStoreBCWorkaround: он
     * принимает ключи Keystore и тоже не сканирует остальные провайдеры.
     */
    private fun newWrapCipher(): Cipher =
        try {
            Cipher.getInstance(TRANSFORMATION, ANDROID_KEY_STORE)
        } catch (_: GeneralSecurityException) {
            Cipher.getInstance(TRANSFORMATION, KEYSTORE_CIPHER_PROVIDER)
        }

    private fun getOrCreateWrapKey(): SecretKey {
        keyStore.getKey(WRAP_KEY_ALIAS, null)?.let { return it as SecretKey }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        val spec = KeyGenParameterSpec.Builder(
            WRAP_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val KEYSTORE_CIPHER_PROVIDER = "AndroidKeyStoreBCWorkaround"
        const val WRAP_KEY_ALIAS = "hushbox_db_wrap_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_LENGTH_BITS = 128
        const val PASSPHRASE_BYTE_LENGTH = 32
        const val PREFS_NAME = "hushbox_db_key_store"
        const val PREF_KEY_IV = "wrap_iv"
        const val PREF_KEY_CIPHERTEXT = "wrapped_passphrase"
        const val PREF_KEY_DB_KEY_LOST = "db_key_lost_on_restore"
    }
}
