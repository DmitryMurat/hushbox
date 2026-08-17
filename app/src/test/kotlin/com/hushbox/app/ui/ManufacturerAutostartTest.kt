package com.hushbox.app.ui

import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import com.hushbox.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers

/**
 * [ManufacturerAutostart] — диплинк на экран автозапуска/энергосбережения конкретного
 * производителя (см. OnboardingScreen.BatteryOptimizationPage и SettingsScreen). candidates()
 * проверяется отдельно от resolve() — первый определяет, какие Intent'ы в принципе подходят для
 * производителя, второй — какой из них реально есть на этом устройстве/прошивке.
 */
@RunWith(RobolectricTestRunner::class)
class ManufacturerAutostartTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun `candidates targets the MIUI autostart screen for Xiaomi and Redmi`() {
        val target = ManufacturerAutostart.candidates("Xiaomi", "com.hushbox.app").single()

        assertEquals("com.miui.securitycenter", target.intent.component?.packageName)
        assertEquals("com.miui.permcenter.autostart.AutoStartManagementActivity", target.intent.component?.className)
        assertEquals(R.string.action_open_autostart_xiaomi, target.labelRes)
    }

    @Test
    fun `candidates targets the app details screen for Samsung`() {
        val target = ManufacturerAutostart.candidates("samsung", "com.hushbox.app").single()

        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, target.intent.action)
        assertEquals("package:com.hushbox.app", target.intent.data.toString())
        assertEquals(R.string.action_open_autostart_samsung_fallback, target.labelRes)
    }

    @Test
    fun `candidates targets the Phone Manager startup screen for Huawei and Honor`() {
        val huawei = ManufacturerAutostart.candidates("HUAWEI", "com.hushbox.app").single()
        val honor = ManufacturerAutostart.candidates("HONOR", "com.hushbox.app").single()

        assertEquals("com.huawei.systemmanager", huawei.intent.component?.packageName)
        assertEquals(R.string.action_open_autostart_huawei, huawei.labelRes)
        assertEquals("com.huawei.systemmanager", honor.intent.component?.packageName)
    }

    @Test
    fun `candidates targets the ColorOS Startup Manager for Oppo, OnePlus and Realme, with an app details fallback`() {
        for (manufacturer in listOf("OPPO", "oneplus", "realme")) {
            val targets = ManufacturerAutostart.candidates(manufacturer, "com.hushbox.app")

            assertEquals(4, targets.size)
            assertEquals("com.coloros.safecenter", targets[0].intent.component?.packageName)
            assertEquals(
                "com.coloros.safecenter.startupapp.StartupAppListActivity",
                targets[0].intent.component?.className,
            )
            assertEquals("com.coloros.safecenter", targets[1].intent.component?.packageName)
            assertEquals("com.oppo.safe", targets[2].intent.component?.packageName)
            assertEquals(R.string.action_open_autostart_oppo, targets[0].labelRes)

            // Ни один из трёх вариантов Диспетчера автозапуска ColorOS не гарантирован (проверено:
            // на ColorOS 16 не резолвится ни один) — последним кандидатом гарантированно
            // резолвящийся общий экран приложения, как у Samsung.
            assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, targets[3].intent.action)
            assertEquals("package:com.hushbox.app", targets[3].intent.data.toString())
            assertEquals(R.string.action_open_autostart_oppo_fallback, targets[3].labelRes)
        }
    }

    @Test
    fun `candidates returns an empty list for a manufacturer with no known autostart screen`() {
        assertEquals(emptyList<ManufacturerAutostartTarget>(), ManufacturerAutostart.candidates("Google", "com.hushbox.app"))
    }

    @Test
    fun `resolve returns null when no candidate screen is installed on this device`() {
        assertNull(ManufacturerAutostart.resolve(context))
    }

    @Test
    fun `resolve returns the target when the first candidate screen is installed on this device`() {
        ReflectionHelpers.setStaticField(android.os.Build::class.java, "MANUFACTURER", "Xiaomi")
        val target = ManufacturerAutostart.candidates("Xiaomi", context.packageName).single()
        registerResolvable(target.intent)

        val resolved = ManufacturerAutostart.resolve(context)

        assertEquals(target.intent.component, resolved?.intent?.component)
    }

    @Test
    fun `resolve falls back to the second candidate when the first is not installed`() {
        ReflectionHelpers.setStaticField(android.os.Build::class.java, "MANUFACTURER", "OPPO")
        val targets = ManufacturerAutostart.candidates("OPPO", context.packageName)
        registerResolvable(targets[1].intent)

        val resolved = ManufacturerAutostart.resolve(context)

        assertEquals(targets[1].intent.component, resolved?.intent?.component)
    }

    @Test
    fun `resolve falls back to the app details screen on Oppo when no ColorOS Startup Manager variant is installed`() {
        // Реальный сценарий на ColorOS 16 (проверено на устройстве) — ни один из трёх
        // vendor-кандидатов не резолвится, остаётся только общий экран приложения.
        ReflectionHelpers.setStaticField(android.os.Build::class.java, "MANUFACTURER", "OPPO")
        val targets = ManufacturerAutostart.candidates("OPPO", context.packageName)
        val shadowPackageManager = shadowOf(context.packageManager)
        shadowPackageManager.addActivityIfNotPresent(
            android.content.ComponentName(context.packageName, "com.hushbox.app.MainActivity"),
        )
        shadowPackageManager.addIntentFilterForActivity(
            android.content.ComponentName(context.packageName, "com.hushbox.app.MainActivity"),
            IntentFilter(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                addCategory(android.content.Intent.CATEGORY_DEFAULT)
                addDataScheme("package")
            },
        )

        val resolved = ManufacturerAutostart.resolve(context)

        assertEquals(targets[3].intent.action, resolved?.intent?.action)
        assertEquals(R.string.action_open_autostart_oppo_fallback, resolved?.labelRes)
    }

    private fun registerResolvable(intent: android.content.Intent) {
        val componentName = intent.component!!
        val shadowPackageManager = shadowOf(context.packageManager)
        shadowPackageManager.addActivityIfNotPresent(componentName)
        shadowPackageManager.addIntentFilterForActivity(componentName, IntentFilter())
    }
}
