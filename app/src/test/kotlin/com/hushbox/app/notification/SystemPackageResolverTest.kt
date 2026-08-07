package com.hushbox.app.notification

import android.content.pm.ApplicationInfo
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
