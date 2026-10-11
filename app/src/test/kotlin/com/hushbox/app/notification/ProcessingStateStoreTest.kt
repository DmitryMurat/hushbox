package com.hushbox.app.notification

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.R
import com.hushbox.app.boot.BootCompletedReceiver
import com.hushbox.app.data.local.flushHushboxSettingsDataStore
import com.hushbox.app.data.local.hushboxSettingsDataStore
import com.hushbox.app.data.local.processingStateStore
import com.hushbox.app.data.local.resetHushboxSettingsStorage
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ProcessingStateStoreTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun setUp() {
        context.resetHushboxSettingsStorage()
    }

    @Test
    fun `enabled defaults to true before anything was ever saved`() {
        val store = context.processingStateStore()

        assertEquals(true, store.enabled.value)
    }

    @Test
    fun `setEnabled updates the in-memory flow`() {
        val store = context.processingStateStore()

        store.setEnabled(false)

        assertEquals(false, store.enabled.value)
    }

    @Test
    fun `setEnabled mirrors the flag used by ongoing peek snooze`() {
        val store = context.processingStateStore()

        store.setEnabled(false)

        assertEquals(false, OngoingSnoozeCache(context).isProcessingEnabled())
    }

    @Test
    fun `the saved value survives recreating the store, simulating a process restart`() {
        val store = context.processingStateStore()
        store.setEnabled(false)
        context.flushHushboxSettingsDataStore()

        val recreated = context.processingStateStore()

        assertEquals(false, recreated.enabled.value)
    }

    private fun receiverEnabledState(): Int {
        val receiver = ComponentName(context, BootCompletedReceiver::class.java)
        return context.packageManager.getComponentEnabledSetting(receiver)
    }

    @Test
    fun `autostartEnabled defaults to true before anything was ever saved`() {
        val store = context.processingStateStore()

        assertEquals(true, store.autostartEnabled.value)
    }

    @Test
    fun `setAutostartEnabled updates the in-memory flow`() {
        val store = context.processingStateStore()

        store.setAutostartEnabled(true)

        assertEquals(true, store.autostartEnabled.value)
    }

    @Test
    fun `the saved autostart value survives recreating the store, simulating a process restart`() {
        val store = context.processingStateStore()
        store.setAutostartEnabled(true)
        context.flushHushboxSettingsDataStore()

        val recreated = context.processingStateStore()

        assertEquals(true, recreated.autostartEnabled.value)
    }

    @Test
    fun `setAutostartEnabled true enables the boot receiver component`() {
        val store = context.processingStateStore()

        store.setAutostartEnabled(true)

        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, receiverEnabledState())
    }

    @Test
    fun `setAutostartEnabled false disables the boot receiver component`() {
        val store = context.processingStateStore()
        store.setAutostartEnabled(true)

        store.setAutostartEnabled(false)

        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, receiverEnabledState())
    }

    @Test
    fun `syncAutostartComponentState syncs the receiver component to the saved preference`() {
        val store = context.processingStateStore()
        store.setAutostartEnabled(true)
        context.flushHushboxSettingsDataStore()

        // Симулирует переустановку приложения: android:enabled компонента сбрасывается
        // системой к значению из манифеста, а настройки остаются как есть.
        val receiver = ComponentName(context, BootCompletedReceiver::class.java)
        context.packageManager.setComponentEnabledSetting(
            receiver,
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )

        context.processingStateStore().syncAutostartComponentState()

        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, receiverEnabledState())
    }

    @Test
    fun `syncAutostartComponentState disables the receiver when preference is false after component reset to default`() {
        // После смены дефолта манифеста на enabled=true сброс компонента к DEFAULT
        // снова включает receiver — sync должен вернуть его в DISABLED по сохранённому false.
        val store = context.processingStateStore()
        store.setAutostartEnabled(false)
        context.flushHushboxSettingsDataStore()

        val receiver = ComponentName(context, BootCompletedReceiver::class.java)
        context.packageManager.setComponentEnabledSetting(
            receiver,
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )

        context.processingStateStore().syncAutostartComponentState()

        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, receiverEnabledState())
    }

    @Test
    fun `constructing the store does not touch the receiver component on its own`() {
        val store = context.processingStateStore()
        store.setAutostartEnabled(true)
        context.flushHushboxSettingsDataStore()

        val receiver = ComponentName(context, BootCompletedReceiver::class.java)
        context.packageManager.setComponentEnabledSetting(
            receiver,
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.DONT_KILL_APP,
        )

        context.processingStateStore()

        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, receiverEnabledState())
    }

    @Test
    fun `smsProcessingEnabled defaults to true before anything was ever saved`() {
        val store = context.processingStateStore()

        assertEquals(true, store.smsProcessingEnabled.value)
    }

    @Test
    fun `the saved smsProcessingEnabled value survives recreating the store, simulating a process restart`() {
        val store = context.processingStateStore()
        store.setSmsProcessingEnabled(false)
        context.flushHushboxSettingsDataStore()

        val recreated = context.processingStateStore()

        assertEquals(false, recreated.smsProcessingEnabled.value)
    }

    @Test
    fun `processRuleNotifications defaults to true before anything was ever saved`() {
        val store = context.processingStateStore()

        assertEquals(true, store.processRuleNotifications.value)
    }

    @Test
    fun `setProcessRuleNotifications updates the in-memory flow`() {
        val store = context.processingStateStore()

        store.setProcessRuleNotifications(false)

        assertEquals(false, store.processRuleNotifications.value)
    }

    @Test
    fun `the saved processRuleNotifications value survives recreating the store, simulating a process restart`() {
        val store = context.processingStateStore()
        store.setProcessRuleNotifications(false)
        context.flushHushboxSettingsDataStore()

        val recreated = context.processingStateStore()

        assertEquals(false, recreated.processRuleNotifications.value)
    }

    /**
     * До переименования тумблера в "Обработка правил" ключ назывался `ignore_allowlist_notifications`
     * с обратной полярностью (true = скрывать/гасить правила). При первом чтении после апгрейда
     * старое значение должно перенестись инвертированным в новый ключ, чтобы фактическое поведение
     * для уже сделанного пользователем выбора не изменилось молча (см. ProcessingStateStore.kt).
     */
    @Test
    fun `a legacy ignore_allowlist_notifications=true migrates to processRuleNotifications=false`() {
        runBlocking {
            context.hushboxSettingsDataStore.edit {
                it[booleanPreferencesKey("ignore_allowlist_notifications")] = true
            }
        }

        val store = context.processingStateStore()

        assertEquals(false, store.processRuleNotifications.value)
    }

    @Test
    fun `a legacy ignore_allowlist_notifications=false migrates to processRuleNotifications=true`() {
        runBlocking {
            context.hushboxSettingsDataStore.edit {
                it[booleanPreferencesKey("ignore_allowlist_notifications")] = false
            }
        }

        val store = context.processingStateStore()

        assertEquals(true, store.processRuleNotifications.value)
    }

    @Test
    fun `the migrated value is persisted so a later change to the legacy key has no further effect`() {
        runBlocking {
            context.hushboxSettingsDataStore.edit {
                it[booleanPreferencesKey("ignore_allowlist_notifications")] = true
            }
        }
        context.processingStateStore() // первое чтение — переносит инвертированное значение (false)
        context.flushHushboxSettingsDataStore()

        runBlocking {
            context.hushboxSettingsDataStore.edit {
                it[booleanPreferencesKey("ignore_allowlist_notifications")] = false
            }
        }
        val recreated = context.processingStateStore()

        assertEquals(false, recreated.processRuleNotifications.value)
    }

    @Test
    fun `without any legacy value, processRuleNotifications defaults to true`() {
        val store = context.processingStateStore()

        assertEquals(true, store.processRuleNotifications.value)
        store.setProcessRuleNotifications(true)
        context.flushHushboxSettingsDataStore()
        val persisted = runBlocking {
            context.hushboxSettingsDataStore.data.first()[booleanPreferencesKey("process_rule_notifications")]
        }
        assertEquals(true, persisted)
    }

    @Test
    fun `resolveEffectiveLanguage returns the explicit choice regardless of system locale`() {
        RuntimeEnvironment.setQualifiers("+de")

        assertEquals(LANGUAGE_RU, resolveEffectiveLanguage(LANGUAGE_RU))
        assertEquals(LANGUAGE_EN, resolveEffectiveLanguage(LANGUAGE_EN))
    }

    @Test
    fun `resolveEffectiveLanguage without a stored choice falls back to russian system locale`() {
        RuntimeEnvironment.setQualifiers("+ru")

        assertEquals(LANGUAGE_RU, resolveEffectiveLanguage(null))
    }

    @Test
    fun `resolveEffectiveLanguage without a stored choice falls back to english for any non-russian system locale`() {
        RuntimeEnvironment.setQualifiers("+de")

        assertEquals(LANGUAGE_EN, resolveEffectiveLanguage(null))
    }

    @Test
    fun `appLanguage defaults to the language resolved from system locale before anything was ever saved`() {
        RuntimeEnvironment.setQualifiers("+ru")

        val store = context.processingStateStore()

        assertEquals(LANGUAGE_RU, store.appLanguage.value)
    }

    @Test
    fun `setAppLanguage updates the in-memory flow`() {
        val store = context.processingStateStore()

        store.setAppLanguage(LANGUAGE_RU)

        assertEquals(LANGUAGE_RU, store.appLanguage.value)
    }

    @Test
    fun `the saved language survives recreating the store, simulating a process restart`() {
        val store = context.processingStateStore()
        store.setAppLanguage(LANGUAGE_RU)
        context.flushHushboxSettingsDataStore()

        val recreated = context.processingStateStore()

        assertEquals(LANGUAGE_RU, recreated.appLanguage.value)
    }

    @Test
    fun `appTheme defaults to system before anything was ever saved`() {
        val store = context.processingStateStore()

        assertEquals(THEME_SYSTEM, store.appTheme.value)
    }

    @Test
    fun `setAppTheme updates the in-memory flow`() {
        val store = context.processingStateStore()

        store.setAppTheme(THEME_DARK)

        assertEquals(THEME_DARK, store.appTheme.value)
    }

    @Test
    fun `the saved theme survives recreating the store, simulating a process restart`() {
        val store = context.processingStateStore()
        store.setAppTheme(THEME_DARK)
        context.flushHushboxSettingsDataStore()

        val recreated = context.processingStateStore()

        assertEquals(THEME_DARK, recreated.appTheme.value)
    }

    @Test
    fun `wrapContextWithAppLocale applies the saved language to the returned context's resources`() {
        val store = context.processingStateStore()
        store.setAppLanguage(LANGUAGE_RU)
        context.flushHushboxSettingsDataStore()

        val wrapped = wrapContextWithAppLocale(context)

        assertEquals(Locale.Builder().setLanguage(LANGUAGE_RU).build(), wrapped.resources.configuration.locales[0])
    }

    @Test
    fun `setAppLanguage persists before returning so wrapContextWithAppLocale sees it without flush`() {
        // Регрессия: на API 33+ LocaleManager пересоздаёт Activity сразу после setAppLanguage;
        // attachBaseContext читает DataStore без ожидания async-записи — язык должен уже быть там.
        val store = context.processingStateStore()
        store.setAppLanguage(LANGUAGE_RU)

        val wrapped = wrapContextWithAppLocale(context)

        assertEquals(Locale.Builder().setLanguage(LANGUAGE_RU).build(), wrapped.resources.configuration.locales[0])
        assertEquals("Язык приложения", wrapped.getString(R.string.settings_language_title))
    }

    @Test
    fun `setAppLanguage to English persists before returning so wrapContextWithAppLocale sees it without flush`() {
        // Симметрия en→ru: обратное переключение тоже должно быть видно attachBaseContext сразу.
        val store = context.processingStateStore()
        store.setAppLanguage(LANGUAGE_RU)
        store.setAppLanguage(LANGUAGE_EN)

        val wrapped = wrapContextWithAppLocale(context)

        assertEquals(Locale.Builder().setLanguage(LANGUAGE_EN).build(), wrapped.resources.configuration.locales[0])
        assertEquals("App language", wrapped.getString(R.string.settings_language_title))
    }

    @Test
    fun `wrapContextWithAppLocale falls back to the system locale when nothing was ever saved`() {
        RuntimeEnvironment.setQualifiers("+de")

        val wrapped = wrapContextWithAppLocale(context)

        assertEquals(Locale.Builder().setLanguage(LANGUAGE_EN).build(), wrapped.resources.configuration.locales[0])
    }

    @Test
    fun `early attachBaseContext path reads language from legacy SharedPreferences without DataStore`() {
        // Имитирует Application.attachBaseContext: applicationContext ещё null, DataStore-delegate
        // недоступен. Язык берётся из SP с тем же именем файла, что и DataStore.
        context.getSharedPreferences("hushbox_settings", Context.MODE_PRIVATE)
            .edit()
            .putString("app_language", LANGUAGE_EN)
            .commit()

        assertEquals(LANGUAGE_EN, readAppLanguageForLocaleWrap(context, applicationContext = null))
    }

    @Test
    fun `early attachBaseContext path falls back to system locale when SharedPreferences are empty`() {
        RuntimeEnvironment.setQualifiers("+de")
        context.getSharedPreferences("hushbox_settings", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        assertEquals(LANGUAGE_EN, readAppLanguageForLocaleWrap(context, applicationContext = null))
    }

    @Test
    fun `markExactAlarmPermissionNeeded sets the prompt flag once`() {
        val store = context.processingStateStore()

        store.markExactAlarmPermissionNeeded()
        store.markExactAlarmPermissionNeeded()

        assertEquals(true, store.exactAlarmPermissionNeeded.value)
    }

    @Test
    fun `dismissExactAlarmPermissionPrompt suppresses further marks until grant then revoke`() {
        val store = context.processingStateStore()
        store.markExactAlarmPermissionNeeded()

        store.dismissExactAlarmPermissionPrompt()
        store.markExactAlarmPermissionNeeded()

        assertEquals(false, store.exactAlarmPermissionNeeded.value)

        store.noteExactAlarmGranted()
        store.noteExactAlarmRevoked()

        assertEquals(true, store.exactAlarmPermissionNeeded.value)
        assertEquals(false, store.exactAlarmHadPermission.value)
    }

    @Test
    fun `exact alarm prompt flags survive recreating the store`() {
        val store = context.processingStateStore()
        store.markExactAlarmPermissionNeeded()
        context.flushHushboxSettingsDataStore()

        val recreated = context.processingStateStore()

        assertEquals(true, recreated.exactAlarmPermissionNeeded.value)
    }
}
