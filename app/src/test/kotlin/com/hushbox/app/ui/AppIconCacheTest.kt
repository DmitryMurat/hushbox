package com.hushbox.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** [AppIconCache.label]/[AppIconCache.peekLabel] — кэш лейблов, от которого зависят
 * фильтрация и сортировка в [rememberFilteredSortedApps]. Имена пакетов в тестах уникальны
 * (см. [uniquePackageName]), т.к. кэш — статический singleton и переживает соседние тесты. */
@RunWith(RobolectricTestRunner::class)
class AppIconCacheTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun uniquePackageName(suffix: String) = "com.unit.test.$suffix.${System.nanoTime()}"

    @Test
    fun `peekLabel returns null before label has been resolved`() {
        assertNull(AppIconCache.peekLabel(uniquePackageName("unresolved")))
    }

    @Test
    fun `label falls back to the package name when the package is not installed`() = runTest {
        val packageName = uniquePackageName("missing")

        val label = AppIconCache.label(context, packageName)

        assertEquals(packageName, label)
    }

    @Test
    fun `label caches the resolved value so peekLabel can read it afterwards`() = runTest {
        val packageName = uniquePackageName("cached")

        val label = AppIconCache.label(context, packageName)

        assertEquals(label, AppIconCache.peekLabel(packageName))
    }

    @Test
    fun `label resolves the real application label for an installed package`() = runTest {
        val label = AppIconCache.label(context, context.packageName)

        assertEquals(label, AppIconCache.peekLabel(context.packageName))
    }

    @Test
    fun `label reuses the cached value instead of resolving twice`() = runTest {
        val packageName = uniquePackageName("reused")

        val first = AppIconCache.label(context, packageName)
        val second = AppIconCache.label(context, packageName)

        assertEquals(first, second)
        assertEquals(first, AppIconCache.peekLabel(packageName))
    }

    @Test
    fun `isInstalled is true for the app under test and false for a missing package`() = runTest {
        val missing = uniquePackageName("gone")

        assertEquals(true, AppIconCache.isInstalled(context, context.packageName))
        assertEquals(false, AppIconCache.isInstalled(context, missing))
        assertEquals(false, AppIconCache.peekInstalled(missing))
    }

    /** Legacy-режим Robolectric не растеризует [android.graphics.Path], поэтому маска проверяется в NATIVE. */
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `applyLauncherIconMask clears a square corner and keeps the center`() {
        val source = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.RED)

        val masked = source.applyLauncherIconMask()

        assertEquals(Color.TRANSPARENT, masked.getPixel(0, 0))
        assertEquals(Color.RED, masked.getPixel(50, 50))
        assertTrue(source.isRecycled)
        assertEquals(false, masked.isRecycled)
    }

    @Test
    fun `dynamic launcher bitmap keeps its own size and is not recycled`() {
        val source = Bitmap.createBitmap(300, 180, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.BLUE)
        val drawable = BitmapDrawable(context.resources, source)

        val result = drawable.toLauncherIconBitmap(targetPx = 64, dynamic = true)

        assertEquals(300, result.width)
        assertEquals(180, result.height)
        assertEquals(false, source.isRecycled)
        assertEquals(false, result.isRecycled)
        assertTrue(result !== source)
    }

    @Test
    fun `fitWithin keeps aspect ratio and does not recycle the source`() {
        val source = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)

        val fitted = source.fitWithin(40)

        assertEquals(40, fitted.width)
        assertEquals(20, fitted.height)
        assertEquals(false, source.isRecycled)
        assertTrue(fitted !== source)
    }

    @Test
    fun `fitWithin returns the same bitmap when it already fits`() {
        val source = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)

        val fitted = source.fitWithin(40)

        assertEquals(source, fitted)
        assertEquals(false, source.isRecycled)
    }

    @Test
    fun `downscaleIconBitmap shrinks a large bitmap to the requested size`() {
        val source = android.graphics.Bitmap.createBitmap(256, 256, android.graphics.Bitmap.Config.ARGB_8888)

        val scaled = downscaleIconBitmap(source, sizePx = 64)

        assertEquals(64, scaled.width)
        assertEquals(64, scaled.height)
        assertEquals(true, source.isRecycled)
    }

    @Test
    fun `downscaleIconBitmap returns the same bitmap when already the target size`() {
        val source = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)

        val scaled = downscaleIconBitmap(source, sizePx = 64)

        assertEquals(source, scaled)
        assertEquals(false, source.isRecycled)
    }

    @Test
    fun `icon returns null for a missing package and peeks as missing afterwards`() = runTest {
        val missing = uniquePackageName("no-icon")

        assertNull(AppIconCache.icon(context, missing))
        assertNull(AppIconCache.peekIcon(missing))
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `icon falls back to disk cache when the package is no longer installed`() = runTest {
        val packageName = uniquePackageName("disk-fallback")
        val stored = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.MAGENTA) }
        AppIconDiskCache.put(context, packageName, versionCode = 42L, bitmap = stored)

        val icon = AppIconCache.icon(context, packageName)

        assertNotNull(icon)
        assertNotNull(AppIconCache.peekIcon(packageName))
        val blocking = AppIconCache.bitmapBlocking(context, packageName)
        assertNotNull(blocking)
        assertEquals(Color.MAGENTA, blocking!!.getPixel(32, 32))
    }
}
