package com.hushbox.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import com.hushbox.app.R

/** Диплинк на экран производителя, дополняющий общий [Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS]
 * (см. MainActivity) — на части прошивок его одного недостаточно, чтобы приложение не выгружалось
 * из фона (см. текстовые подсказки onboarding_battery_hint_*). */
data class ManufacturerAutostartTarget(val intent: Intent, @StringRes val labelRes: Int)

/** Резолвит [ManufacturerAutostartTarget] для текущего производителя устройства, если для него
 * известен подходящий экран и он реально есть на этом устройстве/прошивке. */
object ManufacturerAutostart {

    fun resolve(context: Context): ManufacturerAutostartTarget? {
        val target = candidate(Build.MANUFACTURER, context.packageName) ?: return null
        return target.takeIf { context.packageManager.resolveActivity(it.intent, 0) != null }
    }

    // resolveActivity() в resolve() уже подтвердил, что экран есть на устройстве, но на части
    // прошивок это не мешает системе выбросить SecurityException/ActivityNotFoundException прямо
    // при запуске (ограничения OEM на доступ к их собственным приложениям) — в этом случае просто
    // ничего не делаем: у пользователя остаётся текстовая подсказка рядом с кнопкой.
    fun launch(context: Context, intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: SecurityException) {
        } catch (_: android.content.ActivityNotFoundException) {
        }
    }

    internal fun candidate(manufacturer: String, packageName: String): ManufacturerAutostartTarget? {
        val lower = manufacturer.lowercase()
        return when {
            // Экран «Приложение «Безопасность» → Разрешения → Автозапуск» в MIUI. Может отсутствовать
            // или иметь другой ComponentName на HyperOS — в этом случае resolveActivity() выше вернёт null.
            "xiaomi" in lower -> ManufacturerAutostartTarget(
                intent = Intent().setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity",
                ),
                labelRes = R.string.action_open_autostart_xiaomi,
            )
            // У Samsung нет отдельного экрана автозапуска — используем стандартный системный экран
            // деталей приложения, откуда до переключателя «Батарея → Без ограничений» на один тап ближе.
            "samsung" in lower -> ManufacturerAutostartTarget(
                intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null),
                ),
                labelRes = R.string.action_open_autostart_samsung,
            )
            // Экран «Диспетчер телефона → Запуск приложений» в EMUI/Magic UI.
            "huawei" in lower || "honor" in lower -> ManufacturerAutostartTarget(
                intent = Intent().setClassName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                ),
                labelRes = R.string.action_open_autostart_huawei,
            )
            else -> null
        }
    }
}
