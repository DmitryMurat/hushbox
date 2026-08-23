package com.hushbox.app.notification

import android.app.LocaleManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import com.hushbox.app.boot.BootCompletedReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private const val PREFS_NAME = "hushbox_settings"
private const val KEY_PROCESSING_ENABLED = "processing_enabled"
private const val KEY_IGNORE_ALLOWLIST_NOTIFICATIONS = "ignore_allowlist_notifications"
private const val KEY_PROCESS_RULE_NOTIFICATIONS = "process_rule_notifications"
private const val KEY_AUTOSTART_ENABLED = "autostart_enabled"
private const val KEY_SHOW_READ_NOTIFICATIONS = "show_read_notifications"
private const val KEY_APP_LANGUAGE = "app_language"
private const val KEY_APP_THEME = "app_theme"
private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"

/** Языки, доступные в переключателе на экране Настроек. */
const val LANGUAGE_RU = "ru"
const val LANGUAGE_EN = "en"

/** Варианты темы, доступные в переключателе на экране Настроек. */
const val THEME_SYSTEM = "system"
const val THEME_LIGHT = "light"
const val THEME_DARK = "dark"

/**
 * `stored` — явный выбор пользователя ("ru"/"en") или null, если он ни разу не менял язык.
 * В последнем случае язык выводится из системной локали: только "ru" даёт русский, любая другая
 * системная локаль — английский (а не resource-fallback на русский, см. HushboxApp.onCreate —
 * default-бакет res/values хранит именно русский текст).
 */
fun resolveEffectiveLanguage(stored: String?): String =
    stored ?: if (Resources.getSystem().configuration.locales[0].language == LANGUAGE_RU) LANGUAGE_RU else LANGUAGE_EN

/**
 * Оборачивает [base] в контекст с применённой локалью приложения — вызывается из
 * attachBaseContext() и Application, и MainActivity, до готовности Hilt DI, поэтому читает
 * SharedPreferences напрямую, а не через ProcessingStateStore. AppCompatDelegate здесь
 * намеренно не используется: MainActivity — обычный ComponentActivity, и статический вызов
 * AppCompatDelegate.setApplicationLocales() у него не находит контекста для применения —
 * ни системный LocaleManager, ни ресурсы Activity фактически не обновлялись.
 */
fun wrapContextWithAppLocale(base: Context): Context {
    val prefs = base.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val language = resolveEffectiveLanguage(prefs.getString(KEY_APP_LANGUAGE, null))
    return applyLocaleToContext(base, language)
}

// AppBundleLocaleChanges — ложное срабатывание: приложение не использует Play Core
// language-split (все ресурсы для всех языков идут в единственном APK/бандле).
@Suppress("AppBundleLocaleChanges")
private fun applyLocaleToContext(context: Context, language: String): Context {
    val locale = Locale.Builder().setLanguage(language).build()
    val config = Configuration(context.resources.configuration)
    config.setLocale(locale)
    return context.createConfigurationContext(config)
}

/**
 * Глобальный флаг перехвата уведомлений (боковое меню, шарик у названия) — обычный
 * SharedPreferences, а не Room-таблица: значение единственное, без связей с остальными данными,
 * читается синхронно на каждое системное уведомление в NotificationListenerService.
 */
@Singleton
class ProcessingStateStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_PROCESSING_ENABLED, true))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_PROCESSING_ENABLED, value) }
        _enabled.value = value
    }

    // Тумблер "Обработка правил" на экране Настроек — true: уведомления из белого и чёрного
    // списков форсируют/скрывают приоритет и видны в "Истории"; false: гейтятся везде, как будто
    // правил нет. По умолчанию включено. Полярность обратная старому `ignore_allowlist_notifications`
    // (там true значило "скрывать/гасить") — при первом чтении после апгрейда переносим старое
    // значение инвертированным, чтобы фактическое поведение для уже сделанного пользователем
    // выбора не изменилось молча.
    private val _processRuleNotifications = MutableStateFlow(readInitialProcessRuleNotifications())
    val processRuleNotifications: StateFlow<Boolean> = _processRuleNotifications.asStateFlow()

    fun setProcessRuleNotifications(value: Boolean) {
        prefs.edit { putBoolean(KEY_PROCESS_RULE_NOTIFICATIONS, value) }
        _processRuleNotifications.value = value
    }

    private fun readInitialProcessRuleNotifications(): Boolean {
        if (prefs.contains(KEY_PROCESS_RULE_NOTIFICATIONS)) {
            return prefs.getBoolean(KEY_PROCESS_RULE_NOTIFICATIONS, true)
        }
        val migrated = if (prefs.contains(KEY_IGNORE_ALLOWLIST_NOTIFICATIONS)) {
            !prefs.getBoolean(KEY_IGNORE_ALLOWLIST_NOTIFICATIONS, true)
        } else {
            true
        }
        prefs.edit { putBoolean(KEY_PROCESS_RULE_NOTIFICATIONS, migrated) }
        return migrated
    }

    // Тумблер "Автозапуск" на экране Настроек. По умолчанию выключено, как и сам BootCompletedReceiver
    // в манифесте — состояние компонента синхронизируется при каждом запуске (см. init), т.к.
    // переустановка приложения сбрасывает android:enabled компонента к значению из манифеста,
    // даже если SharedPreferences были восстановлены через backup.
    private val _autostartEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTOSTART_ENABLED, false))
    val autostartEnabled: StateFlow<Boolean> = _autostartEnabled.asStateFlow()

    /**
     * Синхронизирует включённость [BootCompletedReceiver] с сохранённым значением тумблера —
     * переустановка приложения сбрасывает `android:enabled` компонента к значению из манифеста
     * (выключено), даже если SharedPreferences были восстановлены через backup. Раньше вызывалось
     * из `init{}` этого класса, но `ProcessingStateStore` — Hilt-синглтон, который могут первым
     * тронуть и на главном потоке (например, member-injection в `MainActivity.onCreate()`, если
     * это происходит раньше фонового прогрева в `HushboxApp.onCreate()`) — синхронный PackageManager
     * IPC в конструкторе блокировал бы главный поток прямо перед первым кадром. Теперь вызывается
     * явно из [com.hushbox.app.di.startBackgroundWork], которая уже гарантированно уходит в фоновую
     * корутину.
     */
    fun syncAutostartComponentState() {
        applyAutostartComponentState(_autostartEnabled.value)
    }

    fun setAutostartEnabled(value: Boolean) {
        prefs.edit { putBoolean(KEY_AUTOSTART_ENABLED, value) }
        _autostartEnabled.value = value
        applyAutostartComponentState(value)
    }

    // Тумблер "Видимость прочитанных" на экране Настроек. По умолчанию выключено — Screen.MAIN
    // открывается с показом только новых уведомлений; включение задаёт для него дефолт "показывать всё".
    private val _showReadNotifications = MutableStateFlow(prefs.getBoolean(KEY_SHOW_READ_NOTIFICATIONS, false))
    val showReadNotifications: StateFlow<Boolean> = _showReadNotifications.asStateFlow()

    fun setShowReadNotifications(value: Boolean) {
        prefs.edit { putBoolean(KEY_SHOW_READ_NOTIFICATIONS, value) }
        _showReadNotifications.value = value
    }

    // Хранимое значение — null, пока пользователь ни разу не выбрал язык явно (тогда язык
    // выводится из системной локали, см. resolveEffectiveLanguage). "ru"/"en" — явный выбор
    // пользователя в Настройках, с этого момента всегда побеждает системную локаль.
    private val _appLanguage = MutableStateFlow(resolveEffectiveLanguage(prefs.getString(KEY_APP_LANGUAGE, null)))
    val appLanguage: StateFlow<String> = _appLanguage.asStateFlow()

    /** true, если пользователь хотя бы раз явно выбирал язык в Настройках — в отличие от
     *  [appLanguage], которое всегда возвращает эффективное (в т.ч. выведенное из системной
     *  локали) значение. Нужен [com.hushbox.app.data.repository.BackupRepository], чтобы не
     *  переносить в бэкап язык, который пользователь никогда не выбирал явно. */
    fun hasExplicitAppLanguage(): Boolean = prefs.contains(KEY_APP_LANGUAGE)

    /** Явный выбор языка на экране Настроек — запоминается (с этого момента всегда побеждает
     * системную локаль) и синхронизируется с системным per-app language (API 33+), чтобы он
     * совпадал с тем, что показывает «Настройки → Приложения → Язык». Визуально интерфейс
     * обновляется после пересоздания Activity — вызывающая сторона (MainScreen) сама зовёт
     * activity.recreate() сразу после этого вызова, а MainActivity.attachBaseContext подхватит
     * новое значение через wrapContextWithAppLocale. */
    fun setAppLanguage(language: String) {
        prefs.edit { putString(KEY_APP_LANGUAGE, language) }
        _appLanguage.value = language
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales =
                LocaleList.forLanguageTags(language)
        }
    }

    /** Application-контекст, обёрнутый в текущий выбранный язык — в отличие от [context]
     * (закешированного при старте процесса в HushboxApp.attachBaseContext), берёт актуальное
     * значение [appLanguage] на момент вызова. Нужен там, где строки ресурсов резолвятся вне
     * жизненного цикла Activity — например, в статус-уведомлении шторки, которое иначе оставалось
     * бы на старом языке до перезапуска приложения. */
    fun localizedContext(): Context = applyLocaleToContext(context, _appLanguage.value)

    // Тема приложения на экране Настроек — THEME_SYSTEM (по умолчанию) следует системной теме,
    // THEME_LIGHT/THEME_DARK фиксируют выбор явно (см. HushboxTheme/MainActivity).
    private val _appTheme = MutableStateFlow(prefs.getString(KEY_APP_THEME, THEME_SYSTEM) ?: THEME_SYSTEM)
    val appTheme: StateFlow<String> = _appTheme.asStateFlow()

    fun setAppTheme(theme: String) {
        prefs.edit { putString(KEY_APP_THEME, theme) }
        _appTheme.value = theme
    }

    // Экран первого запуска (см. ui.OnboardingScreen). Пока false — MainActivity показывает
    // онбординг вместо обычного флоу PermissionScreen/MainScreen.
    private val _onboardingCompleted = MutableStateFlow(prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false))
    val onboardingCompleted: StateFlow<Boolean> = _onboardingCompleted.asStateFlow()

    fun setOnboardingCompleted(value: Boolean) {
        prefs.edit { putBoolean(KEY_ONBOARDING_COMPLETED, value) }
        _onboardingCompleted.value = value
    }

    private fun applyAutostartComponentState(enabled: Boolean) {
        val receiver = ComponentName(context, BootCompletedReceiver::class.java)
        context.packageManager.setComponentEnabledSetting(
            receiver,
            if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            },
            PackageManager.DONT_KILL_APP,
        )
    }
}
