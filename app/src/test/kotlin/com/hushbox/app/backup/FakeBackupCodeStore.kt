package com.hushbox.app.backup

import android.content.Context
import com.hushbox.app.backup.crypto.BackupCrypto
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Тестовый двойник [BackupCodeStore] — хранит соль и производный ключ в памяти вместо
 * Keystore-обёртки, потому что Robolectric не умеет шаддить провайдер `AndroidKeyStore` (см.
 * докстринг [BackupCodeStore]). Переопределяет каждый открытый метод, поэтому ни разу не
 * обращается к реальному Keystore/`prefs` из суперкласса — переданный [context] нужен только
 * формально, суперконструктору, но фактически не используется.
 */
class FakeBackupCodeStore(context: Context) : BackupCodeStore(context) {

    private var salt: ByteArray? = null
    private var key: SecretKey? = null

    override fun isCodeSet(): Boolean = salt != null && key != null

    override suspend fun setCode(code: String) {
        val newSalt = BackupCrypto.generateSalt()
        salt = newSalt
        key = withContext(Dispatchers.Default) { BackupCrypto.deriveKey(code, newSalt) }
    }

    override fun clearCode() {
        salt = null
        key = null
    }

    override fun saltOrNull(): ByteArray? = salt

    override fun cachedKeyOrNull(): SecretKey? = key
}
