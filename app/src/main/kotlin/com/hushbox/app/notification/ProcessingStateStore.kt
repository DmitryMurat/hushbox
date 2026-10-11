package com.hushbox.app.notification

import android.app.LocaleManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.hushbox.app.boot.BootCompletedReceiver
import com.hushbox.app.data.local.hushboxSettingsDataStore
import com.hushbox.app.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

private val KEY_PROCESSING_ENABLED = booleanPreferencesKey("processing_enabled")
private val KEY_IGNORE_ALLOWLIST_NOTIFICATIONS = booleanPreferencesKey("ignore_allowlist_notifications")
private val KEY_PROCESS_RULE_NOTIFICATIONS = booleanPreferencesKey("process_rule_notifications")
private val KEY_SMS_PROCESSING_ENABLED = booleanPreferencesKey("sms_processing_enabled")
private val KEY_AUTOSTART_ENABLED = booleanPreferencesKey("autostart_enabled")
private val KEY_APP_LANGUAGE = stringPreferencesKey("app_language")
private val KEY_APP_THEME = stringPreferencesKey("app_theme")
private val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
private val KEY_EXACT_ALARM_PERMISSION_NEEDED = booleanPreferencesKey("exact_alarm_permission_needed")
private val KEY_EXACT_ALARM_PROMPT_SUPPRESSED = booleanPreferencesKey("exact_alarm_prompt_suppressed")
private val KEY_EXACT_ALARM_HAD_PERMISSION = booleanPreferencesKey("exact_alarm_had_permission")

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
 * системная локаль — английский (default-бакет res/values — английский, см. resources.properties).
 */
fun resolveEffectiveLanguage(stored: String?): String =
    stored ?: if (Resources.getSystem().configuration.locales[0].language == LANGUAGE_RU) LANGUAGE_RU else LANGUAGE_EN

/**
 * Оборачивает [base] в контекст с применённой локалью приложения — вызывается из
 * attachBaseContext() и Application, и MainActivity, до готовности Hilt DI, поэтому читает
 * DataStore напрямую через [hushboxSettingsDataStore], а не через ProcessingStateStore.
 * AppCompatDelegate здесь намеренно не используется: MainActivity — обычный ComponentActivity,
 * и статический вызов AppCompatDelegate.setApplicationLocales() у него не находит контекста
 * для применения — ни системный LocaleManager, ни ресурсы Activity фактически не обновлялись.
 *
 * Во время [Application.attachBaseContext] у переданного [base] ещё `applicationContext == null`,
 * а делегат [preferencesDataStore] внутри ходит именно туда и падает с NPE. В этом окне читаем
 * legacy SharedPreferences с тем же именем файла (до первой миграции в DataStore ключи ещё там;
 * после миграции — пусто, и сработает [resolveEffectiveLanguage] по системе; правильный язык
 * подхватит [MainActivity.attachBaseContext], где Application уже доступен).
 */
fun wrapContextWithAppLocale(base: Context): Context {
    // Platform type: во время Application.attachBaseContext реально приходит null.
    val appCtx: Context? = base.applicationContext
    val language = readAppLanguageForLocaleWrap(base, appCtx)
    return applyLocaleToContext(base, language)
}

/**
 * Чтение языка для [wrapContextWithAppLocale]. [applicationContext] пробрасывается явно, чтобы
 * ранний путь (null) можно было покрыть юнит-тестом без Robolectric-магии над Application.
 */
internal fun readAppLanguageForLocaleWrap(base: Context, applicationContext: Context?): String {
    if (applicationContext == null) {
        val legacy = base.getSharedPreferences("hushbox_settings", Context.MODE_PRIVATE)
            .getString(KEY_APP_LANGUAGE.name, null)
        return resolveEffectiveLanguage(legacy)
    }
    return runBlocking {
        val prefs = applicationContext.hushboxSettingsDataStore.data.first()
        resolveEffectiveLanguage(prefs[KEY_APP_LANGUAGE])
    }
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
 * Глобальный флаг перехвата уведомлений (боковое меню, шарик у названия) — Jetpack DataStore
 * Preferences, а не Room-таблица: значение единственное, без связей с остальными данными,
 * читается синхронно на каждое системное уведомление в NotificationListenerService.
 * Горячие поля ([enabled], [processRuleNotifications] и др.) — [MutableStateFlow], инициализируются
 * из DataStore в конструкторе; запись обновляет flow сразу и персистит асинхронно.
 */
@Singleton
class ProcessingStateStore @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val dataStore = context.hushboxSettingsDataStore
    private val initialPrefs = runBlocking { dataStore.data.first() }

    private val _enabled = MutableStateFlow(initialPrefs[KEY_PROCESSING_ENABLED] ?: true)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    init {
        // Дубль для peek-snooze постоянных статусов до открытия DataStore на холодном старте listener-а.
        OngoingSnoozeCache(context).setProcessingEnabled(_enabled.value)
    }

    fun setEnabled(value: Boolean) {
        _enabled.value = value
        OngoingSnoozeCache(context).setProcessingEnabled(value)
        scope.launch { dataStore.edit { it[KEY_PROCESSING_ENABLED] = value } }
    }

    // Тумблер "Обработка правил" на экране Настроек — true: уведомления из белого и чёрного
    // списков форсируют/скрывают приоритет и видны в "Истории"; false: гейтятся везде, как будто
    // правил нет. По умолчанию включено. Полярность обратная старому `ignore_allowlist_notifications`
    // (там true значило "скрывать/гасить") — при первом чтении после апгрейда переносим старое
    // значение инвертированным, чтобы фактическое поведение для уже сделанного пользователем
    // выбора не изменилось молча.
    private val _processRuleNotifications = MutableStateFlow(readInitialProcessRuleNotifications(initialPrefs))
    val processRuleNotifications: StateFlow<Boolean> = _processRuleNotifications.asStateFlow()

    fun setProcessRuleNotifications(value: Boolean) {
        _processRuleNotifications.value = value
        scope.launch { dataStore.edit { it[KEY_PROCESS_RULE_NOTIFICATIONS] = value } }
    }

    private fun readProcessRuleNotificationsFromPrefs(prefs: Preferences): Boolean {
        if (prefs.contains(KEY_PROCESS_RULE_NOTIFICATIONS)) {
            return prefs[KEY_PROCESS_RULE_NOTIFICATIONS] ?: true
        }
        return if (prefs.contains(KEY_IGNORE_ALLOWLIST_NOTIFICATIONS)) {
            !(prefs[KEY_IGNORE_ALLOWLIST_NOTIFICATIONS] ?: true)
        } else {
            true
        }
    }

    private fun readInitialProcessRuleNotifications(prefs: Preferences): Boolean {
        val migrated = readProcessRuleNotificationsFromPrefs(prefs)
        if (!prefs.contains(KEY_PROCESS_RULE_NOTIFICATIONS)) {
            scope.launch { dataStore.edit { it[KEY_PROCESS_RULE_NOTIFICATIONS] = migrated } }
        }
        return migrated
    }

    // Тумблер «Обработка SMS»: независимые веса по отправителям. По умолчанию включено —
    // после обновления со старой версии (ключа нет) сразу включаем новый путь, без молчаливого
    // сохранения «весь SMS = CRITICAL».
    private val _smsProcessingEnabled = MutableStateFlow(readInitialSmsProcessingEnabled(initialPrefs))
    val smsProcessingEnabled: StateFlow<Boolean> = _smsProcessingEnabled.asStateFlow()

    fun setSmsProcessingEnabled(value: Boolean) {
        _smsProcessingEnabled.value = value
        scope.launch { dataStore.edit { it[KEY_SMS_PROCESSING_ENABLED] = value } }
    }

    private fun readSmsProcessingEnabledFromPrefs(prefs: Preferences): Boolean =
        prefs[KEY_SMS_PROCESSING_ENABLED] ?: true

    private fun readInitialSmsProcessingEnabled(prefs: Preferences): Boolean {
        val value = readSmsProcessingEnabledFromPrefs(prefs)
        if (!prefs.contains(KEY_SMS_PROCESSING_ENABLED)) {
            scope.launch { dataStore.edit { it[KEY_SMS_PROCESSING_ENABLED] = value } }
        }
        return value
    }

    /** Перечитывает in-memory StateFlow из DataStore — для изоляции Robolectric-тестов после сброса prefs. */
    internal fun reloadFromDataStore() {
        val prefs = runBlocking { dataStore.data.first() }
        _enabled.value = prefs[KEY_PROCESSING_ENABLED] ?: true
        OngoingSnoozeCache(context).setProcessingEnabled(_enabled.value)
        _processRuleNotifications.value = readProcessRuleNotificationsFromPrefs(prefs)
        _smsProcessingEnabled.value = readSmsProcessingEnabledFromPrefs(prefs)
        _autostartEnabled.value = prefs[KEY_AUTOSTART_ENABLED] ?: true
        explicitAppLanguage = prefs.contains(KEY_APP_LANGUAGE)
        _appLanguage.value = resolveEffectiveLanguage(prefs[KEY_APP_LANGUAGE])
        _appTheme.value = prefs[KEY_APP_THEME] ?: THEME_SYSTEM
        _onboardingCompleted.value = prefs[KEY_ONBOARDING_COMPLETED] ?: false
        _exactAlarmPermissionNeeded.value = prefs[KEY_EXACT_ALARM_PERMISSION_NEEDED] ?: false
        exactAlarmPromptSuppressed = prefs[KEY_EXACT_ALARM_PROMPT_SUPPRESSED] ?: false
        _exactAlarmHadPermission.value = prefs[KEY_EXACT_ALARM_HAD_PERMISSION] ?: false
    }

    // Тумблер "Автозапуск" на экране Настроек. По умолчанию включено, как и сам BootCompletedReceiver
    // в манифесте — состояние компонента синхронизируется при каждом запуске (см. syncAutostartComponentState),
    // т.к. переустановка приложения сбрасывает android:enabled компонента к значению из манифеста,
    // даже если настройки были восстановлены через backup.
    private val _autostartEnabled = MutableStateFlow(initialPrefs[KEY_AUTOSTART_ENABLED] ?: true)
    val autostartEnabled: StateFlow<Boolean> = _autostartEnabled.asStateFlow()

    /**
     * Синхронизирует включённость [BootCompletedReceiver] с сохранённым значением тумблера —
     * переустановка приложения сбрасывает `android:enabled` компонента к значению из манифеста
     * (включено), даже если настройки были восстановлены через backup. Раньше вызывалось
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
        _autostartEnabled.value = value
        scope.launch { dataStore.edit { it[KEY_AUTOSTART_ENABLED] = value } }
        applyAutostartComponentState(value)
    }

    // Хранимое значение — null, пока пользователь ни разу не выбрал язык явно (тогда язык
    // выводится из системной локали, см. resolveEffectiveLanguage). "ru"/"en" — явный выбор
    // пользователя в Настройках, с этого момента всегда побеждает системную локаль.
    private var explicitAppLanguage = initialPrefs.contains(KEY_APP_LANGUAGE)
    private val _appLanguage = MutableStateFlow(resolveEffectiveLanguage(initialPrefs[KEY_APP_LANGUAGE]))
    val appLanguage: StateFlow<String> = _appLanguage.asStateFlow()

    /** true, если пользователь хотя бы раз явно выбирал язык в Настройках — в отличие от
     *  [appLanguage], которое всегда возвращает эффективное (в т.ч. выведенное из системной
     *  локали) значение. Нужен [com.hushbox.app.data.repository.BackupRepository], чтобы не
     *  переносить в бэкап язык, который пользователь никогда не выбирал явно. */
    fun hasExplicitAppLanguage(): Boolean = explicitAppLanguage

    /** Явный выбор языка на экране Настроек — запоминается (с этого момента всегда побеждает
     * системную локаль) и синхронизируется с системным per-app language (API 33+), чтобы он
     * совпадал с тем, что показывает «Настройки → Приложения → Язык». Визуально интерфейс
     * обновляется после пересоздания Activity — вызывающая сторона сама зовёт
     * activity.recreate() сразу после этого вызова (до API 33), а на API 33+ recreate делает
     * LocaleManager; MainActivity.attachBaseContext подхватит новое значение через
     * wrapContextWithAppLocale. Запись в DataStore синхронная: иначе recreate/LocaleManager
     * успевает прочитать старый язык и снова накатить английский поверх выбора. */
    fun setAppLanguage(language: String) {
        explicitAppLanguage = true
        _appLanguage.value = language
        runBlocking { dataStore.edit { it[KEY_APP_LANGUAGE] = language } }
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
    private val _appTheme = MutableStateFlow(initialPrefs[KEY_APP_THEME] ?: THEME_SYSTEM)
    val appTheme: StateFlow<String> = _appTheme.asStateFlow()

    fun setAppTheme(theme: String) {
        _appTheme.value = theme
        scope.launch { dataStore.edit { it[KEY_APP_THEME] = theme } }
    }

    // Экран первого запуска (см. ui.OnboardingScreen). Пока false — MainActivity показывает
    // онбординг вместо обычного флоу PermissionScreen/MainScreen.
    private val _onboardingCompleted = MutableStateFlow(initialPrefs[KEY_ONBOARDING_COMPLETED] ?: false)
    val onboardingCompleted: StateFlow<Boolean> = _onboardingCompleted.asStateFlow()

    fun setOnboardingCompleted(value: Boolean) {
        _onboardingCompleted.value = value
        scope.launch { dataStore.edit { it[KEY_ONBOARDING_COMPLETED] = value } }
    }

    // Диалог «Будильники и напоминания» после фонового fallback на неточный alarm (см.
    // ExactAlarmPermission.setExactAndAllowWhileIdleOrFallback). needed — показать в MainScreen;
    // suppressed — пользователь нажал «Отмена», больше не спрашиваем, пока снова не выдадут
    // и не отзовут; hadPermission — видели выдачу, чтобы отличить отзыв от «никогда не было».
    private val _exactAlarmPermissionNeeded =
        MutableStateFlow(initialPrefs[KEY_EXACT_ALARM_PERMISSION_NEEDED] ?: false)
    val exactAlarmPermissionNeeded: StateFlow<Boolean> = _exactAlarmPermissionNeeded.asStateFlow()

    private var exactAlarmPromptSuppressed =
        initialPrefs[KEY_EXACT_ALARM_PROMPT_SUPPRESSED] ?: false

    private val _exactAlarmHadPermission =
        MutableStateFlow(initialPrefs[KEY_EXACT_ALARM_HAD_PERMISSION] ?: false)
    val exactAlarmHadPermission: StateFlow<Boolean> = _exactAlarmHadPermission.asStateFlow()

    /** Фоновый планировщик ушёл в неточный fallback — попросить разрешение, если не suppress. */
    fun markExactAlarmPermissionNeeded() {
        if (exactAlarmPromptSuppressed || _exactAlarmPermissionNeeded.value) return
        _exactAlarmPermissionNeeded.value = true
        scope.launch { dataStore.edit { it[KEY_EXACT_ALARM_PERMISSION_NEEDED] = true } }
    }

    /** Пользователь закрыл диалог без выдачи — не спамить, пока не будет grant→revoke. */
    fun dismissExactAlarmPermissionPrompt() {
        _exactAlarmPermissionNeeded.value = false
        exactAlarmPromptSuppressed = true
        scope.launch {
            dataStore.edit {
                it[KEY_EXACT_ALARM_PERMISSION_NEEDED] = false
                it[KEY_EXACT_ALARM_PROMPT_SUPPRESSED] = true
            }
        }
    }

    /** Разрешение снова есть — сбрасываем prompt и запоминаем, что когда-то выдавали. */
    fun noteExactAlarmGranted() {
        _exactAlarmPermissionNeeded.value = false
        exactAlarmPromptSuppressed = false
        _exactAlarmHadPermission.value = true
        scope.launch {
            dataStore.edit {
                it[KEY_EXACT_ALARM_PERMISSION_NEEDED] = false
                it[KEY_EXACT_ALARM_PROMPT_SUPPRESSED] = false
                it[KEY_EXACT_ALARM_HAD_PERMISSION] = true
            }
        }
    }

    /** Было выдано, сейчас отозвано — снова показать диалог. */
    fun noteExactAlarmRevoked() {
        exactAlarmPromptSuppressed = false
        _exactAlarmHadPermission.value = false
        _exactAlarmPermissionNeeded.value = true
        scope.launch {
            dataStore.edit {
                it[KEY_EXACT_ALARM_PROMPT_SUPPRESSED] = false
                it[KEY_EXACT_ALARM_HAD_PERMISSION] = false
                it[KEY_EXACT_ALARM_PERMISSION_NEEDED] = true
            }
        }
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
