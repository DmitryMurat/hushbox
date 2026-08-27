package com.hushbox.app.backup

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import com.hushbox.app.backup.crypto.BackupCrypto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Локальный кэш ключа шифрования снапшота настроек — сам код резервного копирования (см.
 * [BackupCrypto]) нигде не хранится, только `salt` (не секрет) и производный от кода AES-ключ,
 * обёрнутый Android Keystore (по образцу [com.hushbox.app.data.local.DatabaseKeyProvider]). Это
 * даёт [BackupSnapshotRunner] шифровать периодические снапшоты в фоне без участия пользователя —
 * при этом кэш не переживает переустановку (Keystore-ключ install-bound), поэтому после
 * переустановки расшифровка снапшота возможна только повторным вводом кода пользователем
 * (`salt` для этого едет вместе с самим файлом снапшота, см. [BackupCrypto.decrypt]).
 *
 * Файл SharedPreferences исключён из Android Auto Backup ([app/src/main/res/xml/data_extraction_rules.xml],
 * [app/src/main/res/xml/backup_rules.xml]) — обёрнутый Keystore-ключ бесполезен на другом
 * устройстве, транспортировать его нет смысла.
 *
 * `open` и `keyStore` вынесен в `by lazy` не ради расширяемости в проде — Robolectric не умеет
 * шаддить провайдер `AndroidKeyStore` (см. [com.hushbox.app.data.local.DatabaseKeyProvider], у
 * которого по той же причине нет юнит-тестов вовсе), поэтому юнит-тесты бизнес-логики поверх этого
 * класса ([BackupSnapshotRunner], [com.hushbox.app.ui.BackupViewModel]) используют лёгкий фейк —
 * `FakeBackupCodeStore` в `src/test` — который переопределяет каждый метод и никогда не трогает
 * реальный Keystore.
 */
@Singleton
open class BackupCodeStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val keyStore: KeyStore by lazy { KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) } }

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    open fun isCodeSet(): Boolean = prefs.contains(PREF_KEY_SALT) && prefs.contains(PREF_KEY_WRAPPED_KEY)

    /** Задаёт новый код (первичная настройка или смена) — полностью заменяет предыдущий `salt` и
     *  ключ, старый код для этого вводить не нужно (пользователь уже авторизован в приложении).
     *  PBKDF2 считается на [Dispatchers.Default], чтобы не фризить UI. */
    open suspend fun setCode(code: String) {
        val salt = BackupCrypto.generateSalt()
        val key = withContext(Dispatchers.Default) { BackupCrypto.deriveKey(code, salt) }
        writeWrappedKey(key)
        prefs.edit { putString(PREF_KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP)) }
    }

    /** Удаляет сохранённый код/ключ — после этого [isCodeSet] снова false. */
    open fun clearCode() {
        prefs.edit {
            remove(PREF_KEY_SALT)
            remove(PREF_KEY_WRAP_IV)
            remove(PREF_KEY_WRAPPED_KEY)
        }
    }

    /** `salt`, которым нужно снабдить конверт при следующем [BackupCrypto.encrypt] — null, если код
     *  ещё не задан. */
    open fun saltOrNull(): ByteArray? =
        prefs.getString(PREF_KEY_SALT, null)?.let { Base64.decode(it, Base64.NO_WRAP) }

    /** Разворачивает кэшированный AES-ключ через Keystore для фонового шифрования — null, если код
     *  не задан или кэш утрачен (переустановка/сброс Keystore): в этом случае [BackupSnapshotRunner]
     *  просто пропускает запись, а не падает — расшифровать всё равно можно будет только заново
     *  введённым кодом на другом устройстве. */
    open fun cachedKeyOrNull(): SecretKey? {
        val ivBase64 = prefs.getString(PREF_KEY_WRAP_IV, null) ?: return null
        val wrappedBase64 = prefs.getString(PREF_KEY_WRAPPED_KEY, null) ?: return null

        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, Base64.decode(ivBase64, Base64.NO_WRAP))
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateWrapKey(), spec)
            val raw = cipher.doFinal(Base64.decode(wrappedBase64, Base64.NO_WRAP))
            SecretKeySpec(raw, "AES")
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    private fun writeWrappedKey(key: SecretKey) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateWrapKey())
        val wrapped = cipher.doFinal(key.encoded)

        prefs.edit {
            putString(PREF_KEY_WRAP_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            putString(PREF_KEY_WRAPPED_KEY, Base64.encodeToString(wrapped, Base64.NO_WRAP))
        }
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

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val WRAP_KEY_ALIAS = "hushbox_backup_code_wrap_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_LENGTH_BITS = 128
        const val PREFS_NAME = "hushbox_backup_code_store"
        const val PREF_KEY_SALT = "salt"
        const val PREF_KEY_WRAP_IV = "wrap_iv"
        const val PREF_KEY_WRAPPED_KEY = "wrapped_key"
    }
}
