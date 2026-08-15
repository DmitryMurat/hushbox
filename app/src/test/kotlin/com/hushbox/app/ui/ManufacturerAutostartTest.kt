package com.hushbox.app.ui

import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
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
 * производителя (см. OnboardingScreen.BatteryOptimizationPage и SettingsScreen). candidate()
 * проверяется отдельно от resolve() — первый определяет, какой Intent в принципе подходит для
 * производителя, второй — есть ли такой экран реально на этом устройстве/прошивке.
 */
@RunWith(RobolectricTestRunner::class)
class ManufacturerAutostartTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun `candidate targets the MIUI autostart screen for Xiaomi and Redmi`() {
        val target = ManufacturerAutostart.candidate("Xiaomi", "com.hushbox.app")

        assertEquals("com.miui.securitycenter", target?.intent?.component?.packageName)
        assertEquals("com.miui.permcenter.autostart.AutoStartManagementActivity", target?.intent?.component?.className)
        assertEquals(R.string.action_open_autostart_xiaomi, target?.labelRes)
    }

    @Test
    fun `candidate targets the app details screen for Samsung`() {
        val target = ManufacturerAutostart.candidate("samsung", "com.hushbox.app")

        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, target?.intent?.action)
        assertEquals("package:com.hushbox.app", target?.intent?.data.toString())
        assertEquals(R.string.action_open_autostart_samsung, target?.labelRes)
    }

    @Test
    fun `candidate targets the Phone Manager startup screen for Huawei and Honor`() {
        val huawei = ManufacturerAutostart.candidate("HUAWEI", "com.hushbox.app")
        val honor = ManufacturerAutostart.candidate("HONOR", "com.hushbox.app")

        assertEquals("com.huawei.systemmanager", huawei?.intent?.component?.packageName)
        assertEquals(R.string.action_open_autostart_huawei, huawei?.labelRes)
        assertEquals("com.huawei.systemmanager", honor?.intent?.component?.packageName)
    }

    @Test
    fun `candidate returns null for a manufacturer with no known autostart screen`() {
        assertNull(ManufacturerAutostart.candidate("Google", "com.hushbox.app"))
    }

    @Test
    fun `resolve returns null when the candidate screen is not installed on this device`() {
        assertNull(ManufacturerAutostart.resolve(context))
    }

    @Test
    fun `resolve returns the target when the candidate screen is installed on this device`() {
        ReflectionHelpers.setStaticField(android.os.Build::class.java, "MANUFACTURER", "Xiaomi")
        val target = ManufacturerAutostart.candidate("Xiaomi", context.packageName)!!
        registerResolvable(target.intent)

        val resolved = ManufacturerAutostart.resolve(context)

        assertEquals(target.intent.component, resolved?.intent?.component)
    }

    private fun registerResolvable(intent: android.content.Intent) {
        val resolveInfo = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = intent.component!!.packageName
                name = intent.component!!.className
            }
        }
        shadowOf(context.packageManager).addResolveInfoForIntent(intent, resolveInfo)
    }
}
