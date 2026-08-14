package com.hushbox.app.notification

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SystemPackageResolverTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun `recognizes a preinstalled system package by FLAG_SYSTEM`() {
        installApp(packageName = "com.android.systemui", flags = ApplicationInfo.FLAG_SYSTEM)

        assertTrue(SystemPackageResolver.isSystemPackage(context, "com.android.systemui"))
    }

    @Test
    fun `recognizes a system package updated via the store by FLAG_UPDATED_SYSTEM_APP`() {
        installApp(packageName = "com.example.updatedsystem", flags = ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)

        assertTrue(SystemPackageResolver.isSystemPackage(context, "com.example.updatedsystem"))
    }

    @Test
    fun `does not treat a regular third-party app as system`() {
        installApp(packageName = "org.amnezia.vpn", flags = 0)

        assertFalse(SystemPackageResolver.isSystemPackage(context, "org.amnezia.vpn"))
    }

    @Test
    fun `returns false when the app is not installed`() {
        assertFalse(SystemPackageResolver.isSystemPackage(context, "com.example.not.installed"))
    }

    @Test
    fun `a preinstalled app with a launcher icon is not treated as system, even with FLAG_SYSTEM`() {
        installApp(packageName = "com.google.android.gm", flags = ApplicationInfo.FLAG_SYSTEM)
        addLauncherActivity(packageName = "com.google.android.gm")

        assertFalse(SystemPackageResolver.isSystemPackage(context, "com.google.android.gm"))
    }

    @Test
    fun `a preinstalled app with a launcher icon is not treated as system, even with FLAG_UPDATED_SYSTEM_APP`() {
        installApp(packageName = "com.android.chrome", flags = ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)
        addLauncherActivity(packageName = "com.android.chrome")

        assertFalse(SystemPackageResolver.isSystemPackage(context, "com.android.chrome"))
    }

    private fun addLauncherActivity(packageName: String) {
        val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setPackage(packageName)
        }
        val resolveInfo = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                this.packageName = packageName
                name = "$packageName.MainActivity"
            }
        }
        shadowOf(context.packageManager).addResolveInfoForIntent(launcherIntent, resolveInfo)
    }

    private fun installApp(packageName: String, flags: Int) {
        val appInfo = ApplicationInfo().apply {
            this.packageName = packageName
            this.flags = flags
        }
        val packageInfo = android.content.pm.PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = appInfo
        }
        shadowOf(context.packageManager).installPackage(packageInfo)
    }
}
