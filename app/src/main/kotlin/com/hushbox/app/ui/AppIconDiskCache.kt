package com.hushbox.app.ui

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.File
import java.io.FileOutputStream

/**
 * Дисковый кэш launcher-иконок: ключ — packageName + longVersionCode.
 * Каталог в filesDir (не cacheDir), чтобы значки переживали uninstall исходного приложения
 * и очистку кэша системой. На пакет хранится один файл актуальной версии — при смене
 * versionCode старые `package@*` удаляются перед записью.
 */
internal object AppIconDiskCache {
    private const val DIR_NAME = "app_icons"

    fun dir(context: Context): File = File(context.filesDir, DIR_NAME).apply { mkdirs() }

    fun fileName(packageName: String, versionCode: Long): String = "$packageName@$versionCode.png"

    fun file(context: Context, packageName: String, versionCode: Long): File =
        File(dir(context), fileName(packageName, versionCode))

    fun currentVersionCode(context: Context, packageName: String): Long? =
        runCatching {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        }.getOrNull()

    fun has(context: Context, packageName: String, versionCode: Long): Boolean =
        file(context, packageName, versionCode).isFile

    fun load(context: Context, packageName: String, versionCode: Long): Bitmap? {
        val path = file(context, packageName, versionCode)
        if (!path.isFile) return null
        return BitmapFactory.decodeFile(path.absolutePath)
    }

    /** Любой сохранённый значок пакета (после uninstall versionCode уже неизвестен). */
    fun loadAny(context: Context, packageName: String): Bitmap? {
        val prefix = "$packageName@"
        val match = dir(context).listFiles()
            ?.firstOrNull { it.isFile && it.name.startsWith(prefix) && it.name.endsWith(".png") }
            ?: return null
        return BitmapFactory.decodeFile(match.absolutePath)
    }

    fun deleteAllFor(context: Context, packageName: String) {
        val prefix = "$packageName@"
        dir(context).listFiles()
            ?.filter { it.isFile && it.name.startsWith(prefix) }
            ?.forEach { runCatching { it.delete() } }
    }

    fun put(context: Context, packageName: String, versionCode: Long, bitmap: Bitmap) {
        deleteAllFor(context, packageName)
        val target = file(context, packageName, versionCode)
        FileOutputStream(target).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }
}
