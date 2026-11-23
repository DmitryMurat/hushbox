package com.hushbox.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppIconDiskCacheTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun uniquePackage(suffix: String) = "com.unit.test.disk.$suffix.${System.nanoTime()}"

    private fun solidBitmap(color: Int = Color.RED): Bitmap =
        Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).also { it.eraseColor(color) }

    @Test
    fun `put then has and load return the same pixels`() {
        val packageName = uniquePackage("roundtrip")
        val original = solidBitmap(Color.BLUE)

        AppIconDiskCache.put(context, packageName, versionCode = 10L, bitmap = original)

        assertTrue(AppIconDiskCache.has(context, packageName, 10L))
        val loaded = AppIconDiskCache.load(context, packageName, 10L)
        assertNotNull(loaded)
        assertEquals(Color.BLUE, loaded!!.getPixel(16, 16))
    }

    @Test
    fun `put for a new version deletes the previous file`() {
        val packageName = uniquePackage("upgrade")
        AppIconDiskCache.put(context, packageName, 1L, solidBitmap(Color.RED))
        AppIconDiskCache.put(context, packageName, 2L, solidBitmap(Color.GREEN))

        assertFalse(AppIconDiskCache.has(context, packageName, 1L))
        assertTrue(AppIconDiskCache.has(context, packageName, 2L))
        assertNull(AppIconDiskCache.load(context, packageName, 1L))
        assertEquals(Color.GREEN, AppIconDiskCache.load(context, packageName, 2L)!!.getPixel(16, 16))
    }

    @Test
    fun `rollback to an older versionCode replaces the newer file`() {
        val packageName = uniquePackage("rollback")
        AppIconDiskCache.put(context, packageName, 5L, solidBitmap(Color.RED))
        AppIconDiskCache.put(context, packageName, 3L, solidBitmap(Color.YELLOW))

        assertFalse(AppIconDiskCache.has(context, packageName, 5L))
        assertTrue(AppIconDiskCache.has(context, packageName, 3L))
        assertEquals(Color.YELLOW, AppIconDiskCache.load(context, packageName, 3L)!!.getPixel(16, 16))
    }

    @Test
    fun `loadAny finds leftover icon after package is gone`() {
        val packageName = uniquePackage("leftover")
        AppIconDiskCache.put(context, packageName, 7L, solidBitmap(Color.CYAN))

        val loaded = AppIconDiskCache.loadAny(context, packageName)
        assertNotNull(loaded)
        assertEquals(Color.CYAN, loaded!!.getPixel(16, 16))
    }

    @Test
    fun `loadAny returns null when nothing was stored`() {
        assertNull(AppIconDiskCache.loadAny(context, uniquePackage("empty")))
    }

    @Test
    fun `deleteAllFor removes every version file for the package`() {
        val packageName = uniquePackage("wipe")
        AppIconDiskCache.put(context, packageName, 1L, solidBitmap())
        // Искусственно оставить второй файл с другим version (put обычно чистит).
        val orphan = AppIconDiskCache.file(context, packageName, 99L)
        orphan.outputStream().use { out ->
            solidBitmap(Color.BLACK).compress(Bitmap.CompressFormat.PNG, 100, out)
        }

        AppIconDiskCache.deleteAllFor(context, packageName)

        assertFalse(AppIconDiskCache.has(context, packageName, 1L))
        assertFalse(AppIconDiskCache.has(context, packageName, 99L))
        assertNull(AppIconDiskCache.loadAny(context, packageName))
    }
}
