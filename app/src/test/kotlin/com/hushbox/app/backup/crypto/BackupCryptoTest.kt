package com.hushbox.app.backup.crypto

import java.security.GeneralSecurityException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {

    @Test
    fun `round trip with the same code returns the original plaintext`() {
        val salt = BackupCrypto.generateSalt()
        val key = BackupCrypto.deriveKey("12345678", salt)
        val plaintext = "hello, hushbox".toByteArray(Charsets.UTF_8)

        val envelope = BackupCrypto.encrypt(plaintext, key, salt)

        assertArrayEquals(plaintext, BackupCrypto.decrypt(envelope, "12345678"))
        assertArrayEquals(plaintext, BackupCrypto.decrypt(envelope, key))
    }

    @Test
    fun `decrypt with the wrong code throws instead of returning garbage`() {
        val salt = BackupCrypto.generateSalt()
        val key = BackupCrypto.deriveKey("12345678", salt)
        val envelope = BackupCrypto.encrypt("secret".toByteArray(Charsets.UTF_8), key, salt)

        assertThrowsSecurityException { BackupCrypto.decrypt(envelope, "87654321") }
    }

    @Test
    fun `isEnvelope is true for encrypted data and false for plain JSON`() {
        val salt = BackupCrypto.generateSalt()
        val key = BackupCrypto.deriveKey("12345678", salt)
        val envelope = BackupCrypto.encrypt("{}".toByteArray(Charsets.UTF_8), key, salt)

        assertTrue(BackupCrypto.isEnvelope(envelope))
        assertFalse(BackupCrypto.isEnvelope("""{"schemaVersion":1}""".toByteArray(Charsets.UTF_8)))
        assertFalse(BackupCrypto.isEnvelope(ByteArray(0)))
    }

    @Test
    fun `encrypting the same plaintext twice yields different envelopes because the nonce is random`() {
        val salt = BackupCrypto.generateSalt()
        val key = BackupCrypto.deriveKey("12345678", salt)
        val plaintext = "hello".toByteArray(Charsets.UTF_8)

        val first = BackupCrypto.encrypt(plaintext, key, salt)
        val second = BackupCrypto.encrypt(plaintext, key, salt)

        assertFalse(first.contentEquals(second))
        assertArrayEquals(plaintext, BackupCrypto.decrypt(first, key))
        assertArrayEquals(plaintext, BackupCrypto.decrypt(second, key))
    }

    @Test
    fun `deriving a key from the same code and salt is deterministic`() {
        val salt = BackupCrypto.generateSalt()

        val key1 = BackupCrypto.deriveKey("12345678", salt)
        val key2 = BackupCrypto.deriveKey("12345678", salt)

        assertArrayEquals(key1.encoded, key2.encoded)
    }

    @Test
    fun `different salts produce different keys for the same code`() {
        val key1 = BackupCrypto.deriveKey("12345678", BackupCrypto.generateSalt())
        val key2 = BackupCrypto.deriveKey("12345678", BackupCrypto.generateSalt())

        assertNotEquals(key1.encoded.toList(), key2.encoded.toList())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `decrypt throws IllegalArgumentException for data that is not an envelope`() {
        BackupCrypto.decrypt("not an envelope".toByteArray(Charsets.UTF_8), "12345678")
    }

    private fun assertThrowsSecurityException(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected a GeneralSecurityException")
        } catch (e: GeneralSecurityException) {
            // ожидаемо
        }
    }
}
