package com.hushbox.app.security

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Файл SharedPreferences исключён из Android Auto Backup ([app/src/main/res/xml/data_extraction_rules.xml],
 *  [app/src/main/res/xml/backup_rules.xml]) — иначе hash+salt 4-значного PIN и метка последней
 *  блокировки уезжают на другое устройство вместе с облачным/OEM-переносом. */
private const val PREFS_NAME = "hushbox_app_lock"
private const val KEY_LOCK_ENABLED = "lock_enabled"
private const val KEY_PIN_HASH = "pin_hash"
private const val KEY_PIN_SALT = "pin_salt"
private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
private const val KEY_LOCK_TIMEOUT_MINUTES = "lock_timeout_minutes"
private const val KEY_LAST_BACKGROUNDED_AT_MILLIS = "last_backgrounded_at_millis"
private const val KEY_FAILED_ATTEMPTS = "failed_pin_attempts"
private const val KEY_LOCKOUT_UNTIL_MILLIS = "pin_lockout_until_millis"

private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
private const val PBKDF2_ITERATIONS = 210_000
private const val PBKDF2_KEY_LENGTH_BITS = 256
private const val SALT_BYTE_LENGTH = 16

/** Столько неудачных попыток подряд ничем не ограничены (обычная опечатка не должна вызывать
 * паузу) — пауза перед следующей попыткой появляется начиная с попытки номер
 * [PIN_COOLDOWN_ATTEMPT_THRESHOLD] + 1. */
const val PIN_COOLDOWN_ATTEMPT_THRESHOLD = 5

/** Фиксированная (не растущая) пауза перед каждой попыткой сверх [PIN_COOLDOWN_ATTEMPT_THRESHOLD] —
 * без экспоненты: этого достаточно, чтобы сделать полный перебор 4-значного PIN практически
 * непригодным по времени, не рискуя случайно заблокировать владельца на часы. */
const val PIN_COOLDOWN_MILLIS = 5_000L

/** Пресеты таймаута повторной блокировки после ухода в фон (в минутах) — 0 значит "при каждом
 * открытии". Используются и в UI выбора (Настройки), и как допустимые значения [AppLockStore]. */
val LOCK_TIMEOUT_OPTIONS_MINUTES = listOf(0, 30, 60, 180, 360, 720, 1440)

const val DEFAULT_LOCK_TIMEOUT_MINUTES = 60

/**
 * Хранилище настроек блокировки приложения PIN-кодом/биометрией. Сам PIN нигде не хранится —
 * только соль и PBKDF2-хэш в обычных SharedPreferences: хэш необратим, поэтому в отличие от
 * passphrase БД (см. [com.hushbox.app.data.local.DatabaseKeyProvider]) не требует обёртки
 * Android Keystore — конфиденциальность самого PIN не зависит от того, что файл настроек
 * теоретически читаем.
 *
 * Модель угроз (осознанно): лок — от случайного взгляда / чужого телефона в руках, не от
 * forensic на рутованном устройстве. `MODE_PRIVATE` prefs с 4-значным PIN (полный перебор
 * 10 000 значений) читаются при root; Keystore-bound PIN ломал бы фоновый
 * NotificationListenerService (запись в БД без биометрии). Если модель изменится — UI уже
 * принимает `pinLength`, бэкап-код — 8 цифр через тот же SetupPinScreen.
 */
@Singleton
class AppLockStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _lockEnabled = MutableStateFlow(prefs.getBoolean(KEY_LOCK_ENABLED, false))
    val lockEnabled: StateFlow<Boolean> = _lockEnabled.asStateFlow()

    private val _biometricEnabled = MutableStateFlow(prefs.getBoolean(KEY_BIOMETRIC_ENABLED, false))
    val biometricEnabled: StateFlow<Boolean> = _biometricEnabled.asStateFlow()

    private val _lockTimeoutMinutes = MutableStateFlow(prefs.getInt(KEY_LOCK_TIMEOUT_MINUTES, DEFAULT_LOCK_TIMEOUT_MINUTES))
    val lockTimeoutMinutes: StateFlow<Int> = _lockTimeoutMinutes.asStateFlow()

    fun isPinSet(): Boolean = prefs.contains(KEY_PIN_HASH)

    /** Устанавливает новый PIN (первичная настройка или смена) и включает блокировку. Сбрасывает
     *  счётчик неудачных попыток — смена PIN не должна наследовать паузу от старого.
     *  PBKDF2 считается на [Dispatchers.Default], чтобы не фризить UI. */
    suspend fun setPin(pin: String) {
        withContext(Dispatchers.Default) {
            val salt = ByteArray(SALT_BYTE_LENGTH).also { SecureRandom().nextBytes(it) }
            val hash = hashPin(pin, salt)
            prefs.edit {
                putString(KEY_PIN_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
                putString(KEY_PIN_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
                putBoolean(KEY_LOCK_ENABLED, true)
                remove(KEY_FAILED_ATTEMPTS)
                remove(KEY_LOCKOUT_UNTIL_MILLIS)
            }
            _lockEnabled.value = true
        }
    }

    /** Сколько миллисекунд ещё нужно подождать перед следующей попыткой ввода PIN — 0, если можно
     *  пробовать сейчас (см. [PIN_COOLDOWN_ATTEMPT_THRESHOLD]/[PIN_COOLDOWN_MILLIS]). */
    fun cooldownRemainingMillis(now: Long = System.currentTimeMillis()): Long {
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL_MILLIS, 0L)
        return (lockoutUntil - now).coerceAtLeast(0L)
    }

    /** Сверяет введённый PIN с сохранённым хэшем через constant-time сравнение (см.
     *  [MessageDigest.isEqual]). false, если PIN ещё не задан или ещё действует пауза после серии
     *  неудачных попыток ([cooldownRemainingMillis]) — в этом случае попытка не расходуется и не
     *  доходит до PBKDF2. Успешная проверка сбрасывает счётчик неудачных попыток.
     *  PBKDF2 считается на [Dispatchers.Default], чтобы не фризить UI. */
    suspend fun verifyPin(pin: String, now: Long = System.currentTimeMillis()): Boolean =
        withContext(Dispatchers.Default) {
            if (cooldownRemainingMillis(now) > 0) return@withContext false
            val saltBase64 = prefs.getString(KEY_PIN_SALT, null) ?: return@withContext false
            val expectedHashBase64 = prefs.getString(KEY_PIN_HASH, null) ?: return@withContext false
            val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
            val actualHash = hashPin(pin, salt)
            val expectedHash = Base64.decode(expectedHashBase64, Base64.NO_WRAP)
            val isCorrect = MessageDigest.isEqual(actualHash, expectedHash)
            if (isCorrect) {
                prefs.edit {
                    remove(KEY_FAILED_ATTEMPTS)
                    remove(KEY_LOCKOUT_UNTIL_MILLIS)
                }
            } else {
                val attempts = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
                prefs.edit {
                    putInt(KEY_FAILED_ATTEMPTS, attempts)
                    if (attempts > PIN_COOLDOWN_ATTEMPT_THRESHOLD) {
                        putLong(KEY_LOCKOUT_UNTIL_MILLIS, now + PIN_COOLDOWN_MILLIS)
                    }
                }
            }
            isCorrect
        }

    /** Выключает блокировку и стирает PIN/биометрию — обратно к состоянию "лок не настроен". */
    fun disableLock() {
        prefs.edit {
            remove(KEY_PIN_SALT)
            remove(KEY_PIN_HASH)
            remove(KEY_LAST_BACKGROUNDED_AT_MILLIS)
            remove(KEY_FAILED_ATTEMPTS)
            remove(KEY_LOCKOUT_UNTIL_MILLIS)
            putBoolean(KEY_LOCK_ENABLED, false)
            putBoolean(KEY_BIOMETRIC_ENABLED, false)
        }
        _lockEnabled.value = false
        _biometricEnabled.value = false
    }

    /** Вход по отпечатку имеет смысл только как альтернатива уже заданному PIN. */
    fun setBiometricEnabled(value: Boolean) {
        val enabled = value && isPinSet()
        prefs.edit { putBoolean(KEY_BIOMETRIC_ENABLED, enabled) }
        _biometricEnabled.value = enabled
    }

    fun setLockTimeoutMinutes(minutes: Int) {
        prefs.edit { putInt(KEY_LOCK_TIMEOUT_MINUTES, minutes) }
        _lockTimeoutMinutes.value = minutes
    }

    /** Момент последнего ухода в фон (onStop) — хранится на диске, а не только в памяти
     * [AppLockViewModel], чтобы таймаут «Повторная блокировка» соблюдался и после того, как
     * система убила процесс в фоне (обычное дело на Android), а не только при живом процессе. */
    var lastBackgroundedAtMillis: Long?
        get() = prefs.getLong(KEY_LAST_BACKGROUNDED_AT_MILLIS, -1L).takeIf { it >= 0 }
        set(value) = prefs.edit {
            if (value == null) remove(KEY_LAST_BACKGROUNDED_AT_MILLIS) else putLong(KEY_LAST_BACKGROUNDED_AT_MILLIS, value)
        }

    private fun hashPin(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_LENGTH_BITS)
        try {
            return SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
