package com.hushbox.app.security

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Состояние сессии блокировки приложения (см. гейт в MainActivity). В отличие от [AppLockStore]
 * (персистентные настройки) [isUnlocked] живёт только в памяти этого ViewModel — переживает
 * поворот экрана (обычный ViewModelStore MainActivity), но не переживает уход процесса из
 * памяти, поэтому холодный старт с включённым локом всегда начинается с экрана разблокировки.
 */
@HiltViewModel
class AppLockViewModel @Inject constructor(
    private val appLockStore: AppLockStore,
) : ViewModel() {

    val lockEnabled: StateFlow<Boolean> = appLockStore.lockEnabled
    val biometricEnabled: StateFlow<Boolean> = appLockStore.biometricEnabled

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    // Момент ухода в фон (onAppBackgrounded) — используется onAppForegrounded, чтобы решить,
    // истёк ли настроенный таймаут повторной блокировки.
    private var backgroundedAtMillis: Long? = null

    /** Сверяет PIN и при совпадении переводит сессию в разблокированное состояние. */
    fun verifyPin(pin: String): Boolean {
        val isCorrect = appLockStore.verifyPin(pin)
        if (isCorrect) _isUnlocked.value = true
        return isCorrect
    }

    /** Успешная биометрическая проверка (см. BiometricPrompt в MainActivity) — PIN не нужен. */
    fun markUnlockedByBiometric() {
        _isUnlocked.value = true
    }

    /** Устанавливает новый PIN (онбординг или смена в «Настройках») и сразу считает сессию
     * разблокированной — пользователь только что сам его ввёл, повторный ввод не нужен. */
    fun setPin(pin: String) {
        appLockStore.setPin(pin)
        _isUnlocked.value = true
    }

    fun onAppBackgrounded(nowMillis: Long) {
        backgroundedAtMillis = nowMillis
    }

    /** Вызывается при возврате в приложение — если с момента [onAppBackgrounded] прошло больше
     * настроенного таймаута (или таймаут "при каждом открытии"), сбрасывает разблокировку. */
    fun onAppForegrounded(nowMillis: Long) {
        val backgroundedAt = backgroundedAtMillis ?: return
        backgroundedAtMillis = null
        if (!_isUnlocked.value) return

        val timeoutMinutes = appLockStore.lockTimeoutMinutes.value
        val elapsedMinutes = (nowMillis - backgroundedAt) / 60_000
        if (timeoutMinutes == 0 || elapsedMinutes >= timeoutMinutes) {
            _isUnlocked.value = false
        }
    }

    fun isPinSet(): Boolean = appLockStore.isPinSet()

    /** Показывать ли [com.hushbox.app.ui.AppLockScreen] вместо остального содержимого. */
    fun shouldShowLockScreen(): Boolean = lockEnabled.value && isPinSet() && !_isUnlocked.value
}
