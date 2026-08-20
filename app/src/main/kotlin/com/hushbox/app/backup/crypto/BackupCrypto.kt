package com.hushbox.app.backup.crypto

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Шифрование снапшота настроек (см. [com.hushbox.app.backup.BackupSnapshotSerializer]) кодом,
 * который помнит пользователь, а не Keystore-ключом — в отличие от passphrase БД
 * ([com.hushbox.app.data.local.DatabaseKeyProvider]), этот файл должен расшифровываться и после
 * переустановки/переноса на новое устройство, где старый Keystore-ключ недоступен.
 *
 * Конверт: `MAGIC (5 байт)` → `salt (16 байт)` → `GCM nonce (12 байт)` → `ciphertext+tag`. `salt`
 * кладётся в сам файл открытым текстом (это не секрет — без кода бесполезен), чтобы расшифровка
 * не зависела от локального состояния [com.hushbox.app.backup.BackupCodeStore].
 */
object BackupCrypto {

    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 210_000
    private const val AES_KEY_LENGTH_BITS = 256
    private const val SALT_BYTE_LENGTH = 16
    private const val GCM_NONCE_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private val MAGIC = byteArrayOf('H'.code.toByte(), 'B'.code.toByte(), 'B'.code.toByte(), 'K'.code.toByte(), 1)

    /** Код резервного копирования состоит только из цифр — см. [com.hushbox.app.ui.PinEntryComponents]. */
    const val BACKUP_CODE_LENGTH = 8

    fun generateSalt(): ByteArray = ByteArray(SALT_BYTE_LENGTH).also { SecureRandom().nextBytes(it) }

    fun deriveKey(code: String, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(code.toCharArray(), salt, PBKDF2_ITERATIONS, AES_KEY_LENGTH_BITS)
        val raw = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        return SecretKeySpec(raw, "AES")
    }

    /** true, если файл начинается с конверта [BackupCrypto] — иначе это старый(до-шифровальный)
     *  plaintext JSON, который нужно читать напрямую без расшифровки. */
    fun isEnvelope(data: ByteArray): Boolean =
        data.size >= MAGIC.size && data.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    /** Шифрует [plaintext] заданным ключом и упаковывает конверт вместе с [salt], которым этот
     *  ключ был получен — [salt] нужен только при расшифровке по коду ([decrypt]), сам [key]
     *  сюда не попадает. */
    fun encrypt(plaintext: ByteArray, key: SecretKey, salt: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val nonce = ByteArray(GCM_NONCE_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, nonce))
        val ciphertext = cipher.doFinal(plaintext)
        return MAGIC + salt + nonce + ciphertext
    }

    /** Разбирает конверт, полученный из [encrypt], и расшифровывает его введённым пользователем
     *  [code] — [salt] для передерева ключа берётся из самого файла, а не из локального стора.
     *  Бросает [GeneralSecurityException] (в частности `AEADBadTagException`) при неверном коде,
     *  [IllegalArgumentException] если [data] не является конвертом [BackupCrypto]. */
    @Throws(GeneralSecurityException::class)
    fun decrypt(data: ByteArray, code: String): ByteArray {
        val salt = envelopeSalt(data)
        return decrypt(data, deriveKey(code, salt))
    }

    /** Тот же разбор конверта, но с уже готовым ключом (кэш [com.hushbox.app.backup.BackupCodeStore]
     *  на том же устройстве) — без пересчёта PBKDF2 по коду. */
    @Throws(GeneralSecurityException::class)
    fun decrypt(data: ByteArray, key: SecretKey): ByteArray {
        require(isEnvelope(data)) { "Not a BackupCrypto envelope" }
        var offset = MAGIC.size + SALT_BYTE_LENGTH
        val nonce = data.copyOfRange(offset, offset + GCM_NONCE_LENGTH_BYTES).also { offset += GCM_NONCE_LENGTH_BYTES }
        val ciphertext = data.copyOfRange(offset, data.size)

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, nonce))
        return cipher.doFinal(ciphertext)
    }

    private fun envelopeSalt(data: ByteArray): ByteArray {
        require(isEnvelope(data)) { "Not a BackupCrypto envelope" }
        return data.copyOfRange(MAGIC.size, MAGIC.size + SALT_BYTE_LENGTH)
    }
}
