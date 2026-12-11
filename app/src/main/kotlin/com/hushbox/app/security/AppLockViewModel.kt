package com.hushbox.app.security

import android.content.Context
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Состояние сессии блокировки приложения (см. гейт в MainActivity). [isUnlocked] живёт в памяти
 * этого ViewModel и переживает поворот экрана (обычный ViewModelStore MainActivity), но не
 * пережил бы уход процесса из памяти сам по себе — на Android процесс регулярно убивается в
 * фоне уже после onStop. Чтобы настроенный таймаут «Повторная блокировка» при этом не
 * игнорировался, момент ухода в фон дублируется в [AppLockStore.lastBackgroundedAtMillis]
 * (на диске), и стартовое значение [isUnlocked] считается по нему же, как будто процесс не
 * умирал.
 */
@HiltViewModel
class AppLockViewModel @Inject constructor(
    private val appLockStore: AppLockStore,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    val lockEnabled: StateFlow<Boolean> = appLockStore.lockEnabled
    val biometricEnabled: StateFlow<Boolean> = appLockStore.biometricEnabled
    val lockTimeoutMinutes: StateFlow<Int> = appLockStore.lockTimeoutMinutes

    private val _isUnlocked = MutableStateFlow(computeInitialUnlocked())
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    /** Кэш пробы BiometricManager. null, пока фоновый поток не вернул ответ. */
    val biometricAvailable: StateFlow<Boolean?> = BiometricAvailability.available

    init {
        BiometricAvailability.start(context)
    }

    // Момент ухода в фон (onAppBackgrounded) — используется onAppForegrounded, чтобы решить,
    // истёк ли настроенный таймаут повторной блокировки. Дублируется в AppLockStore на случай
    // смерти процесса между уходом в фон и возвратом (см. computeInitialUnlocked).
    private var backgroundedAtMillis: Long? = appLockStore.lastBackgroundedAtMillis

    /** Если блокировка выключена/PIN не задан — экран блокировки и так не покажется, состояние
     * не важно. Иначе — как будто процесс не умирал: не истёк ли таймаут с последнего ухода
     * в фон, сохранённого на диске. */
    private fun computeInitialUnlocked(): Boolean {
        if (!appLockStore.lockEnabled.value || !appLockStore.isPinSet()) return false
        val backgroundedAt = appLockStore.lastBackgroundedAtMillis ?: return false
        val timeoutMinutes = appLockStore.lockTimeoutMinutes.value
        if (timeoutMinutes == 0) return false
        val elapsedMinutes = (System.currentTimeMillis() - backgroundedAt) / 60_000
        return elapsedMinutes < timeoutMinutes
    }

    /** Сверяет PIN и при совпадении переводит сессию в разблокированное состояние. false без
     *  расходования попытки, пока действует пауза после серии неудачных попыток — см.
     *  [cooldownRemainingMillis]. PBKDF2 не на главном потоке, см. [AppLockStore.verifyPin]. */
    suspend fun verifyPin(pin: String): Boolean {
        val isCorrect = appLockStore.verifyPin(pin)
        if (isCorrect) _isUnlocked.value = true
        return isCorrect
    }

    /** Сколько миллисекунд ещё нужно подождать перед следующей попыткой ввода PIN — 0, если можно
     *  пробовать сейчас (см. [AppLockStore.cooldownRemainingMillis]). */
    fun cooldownRemainingMillis(): Long = appLockStore.cooldownRemainingMillis()

    /** Успешная биометрическая проверка (см. BiometricPrompt в MainActivity) — PIN не нужен. */
    fun markUnlockedByBiometric() {
        _isUnlocked.value = true
    }

    /** Устанавливает новый PIN (онбординг или смена в «Настройках») и сразу считает сессию
     * разблокированной — пользователь только что сам его ввёл, повторный ввод не нужен. */
    suspend fun setPin(pin: String) {
        appLockStore.setPin(pin)
        _isUnlocked.value = true
    }

    fun onAppBackgrounded(nowMillis: Long) {
        backgroundedAtMillis = nowMillis
        appLockStore.lastBackgroundedAtMillis = nowMillis
    }

    /** Вызывается при возврате в приложение — если с момента [onAppBackgrounded] прошло больше
     * настроенного таймаута (или таймаут "при каждом открытии"), сбрасывает разблокировку.
     * Источником момента ухода в фон может быть и AppLockStore — если этот ViewModel был
     * создан заново после смерти процесса, backgroundedAtMillis в памяти уже пуст. */
    fun onAppForegrounded(nowMillis: Long) {
        val backgroundedAt = backgroundedAtMillis ?: appLockStore.lastBackgroundedAtMillis ?: return
        backgroundedAtMillis = null
        appLockStore.lastBackgroundedAtMillis = null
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

    /** Тумблер «PIN-код» на экране «Настройки» — выключение стирает PIN и биометрию. */
    fun disableLock() {
        appLockStore.disableLock()
    }

    /** Тумблер «Вход по отпечатку» на экране «Настройки» — без действия, если PIN ещё не задан
     * (см. [AppLockStore.setBiometricEnabled]). */
    fun setBiometricEnabled(value: Boolean) {
        appLockStore.setBiometricEnabled(value)
    }

    fun setLockTimeoutMinutes(minutes: Int) {
        appLockStore.setLockTimeoutMinutes(minutes)
    }

    /** Уже посчитанный кэш, без нового binder. Пока проба не завершилась — false. */
    fun isBiometricAvailable(): Boolean = biometricAvailable.value == true
}
