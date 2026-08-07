package com.hushbox.app.notification

import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class AppCategoryResolverTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun `resolves the declared category for an installed app`() {
        installApp(packageName = "com.example.social", category = ApplicationInfo.CATEGORY_SOCIAL)

        assertEquals(
            ApplicationInfo.CATEGORY_SOCIAL,
            AppCategoryResolver.resolve(context, "com.example.social"),
        )
    }

    @Test
    fun `returns CATEGORY_UNDEFINED as-is when the app declares no category`() {
        installApp(packageName = "com.example.nocategory", category = ApplicationInfo.CATEGORY_UNDEFINED)

        assertEquals(
            ApplicationInfo.CATEGORY_UNDEFINED,
            AppCategoryResolver.resolve(context, "com.example.nocategory"),
        )
    }

    @Test
    fun `returns null when the app is not installed`() {
        assertNull(AppCategoryResolver.resolve(context, "com.example.not.installed"))
    }

    @Test
    fun `caches the resolved category and stops querying PackageManager`() {
        installApp(packageName = "com.example.cached", category = ApplicationInfo.CATEGORY_SOCIAL)

        assertEquals(ApplicationInfo.CATEGORY_SOCIAL, AppCategoryResolver.resolve(context, "com.example.cached"))

        // Removing the package after the first resolve proves the second call is served from
        // cache, not PackageManager — an uncached lookup would now throw NameNotFoundException.
        shadowOf(context.packageManager).deletePackage("com.example.cached")

        assertEquals(ApplicationInfo.CATEGORY_SOCIAL, AppCategoryResolver.resolve(context, "com.example.cached"))
    }

    @Test
    fun `caches a not-installed result too`() {
        assertNull(AppCategoryResolver.resolve(context, "com.example.still.not.installed"))

        installApp(packageName = "com.example.still.not.installed", category = ApplicationInfo.CATEGORY_SOCIAL)

        // Second call still returns the cached null, even though the package now exists.
        assertNull(AppCategoryResolver.resolve(context, "com.example.still.not.installed"))
    }

    private fun installApp(packageName: String, category: Int) {
        val appInfo = ApplicationInfo().apply {
            this.packageName = packageName
            this.category = category
        }
        val packageInfo = android.content.pm.PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = appInfo
        }
        shadowOf(context.packageManager).installPackage(packageInfo)
    }
}
