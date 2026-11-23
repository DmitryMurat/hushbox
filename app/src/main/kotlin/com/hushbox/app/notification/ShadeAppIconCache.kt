package com.hushbox.app.notification

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import com.hushbox.app.ui.AppIconDiskCache
import com.hushbox.app.ui.applyLauncherIconMask
import com.hushbox.app.ui.fitWithin
import com.hushbox.app.ui.isDynamicLauncherIcon
import com.hushbox.app.ui.toLauncherIconBitmap

/**
 * Иконка приложения для строки новых уведомлений в сводке.
 *
 * Пока постоянный статус висит в шторке, listener видит его пакет. После
 * [android.service.notification.NotificationListenerService.snoozeNotification] эта видимость
 * пропадает, а `<queries>` покрывает только пакеты с иконкой в лаунчере. VPN, Android Auto и
 * прочие статусы без лаунчера тогда не попадают в строку: PackageManager уже бросает
 * [PackageManager.NameNotFoundException]. Снимок снимается до snooze и живёт до смерти процесса.
 */
private const val LOG_TAG = "ShadeAppIconCache"

internal object ShadeAppIconCache {
    private const val MAX_ENTRIES = 32
    private const val SNAPSHOT_PX = 128

    private val cache = LruCache<String, Entry>(MAX_ENTRIES)

    data class Entry(val label: String, val bitmap: Bitmap)

    fun remember(context: Context, packageName: String, notificationIcon: Icon? = null) {
        if (packageName.isBlank()) return
        synchronized(cache) {
            if (cache.get(packageName) != null) return
        }
        // Диск Hushbox → PackageManager → smallIcon уведомления.
        val fromDisk = loadFromDiskCache(context, packageName)
        val pm = context.packageManager
        val fromPackage = fromDisk ?: try {
            val info = pm.getApplicationInfo(packageName, 0)
            val raw = pm.getApplicationIcon(info).toLauncherIconBitmap(
                targetPx = SNAPSHOT_PX,
                dynamic = isDynamicLauncherIcon(context, packageName),
            )
            // Динамический значок toLauncherIconBitmap оставляет в системном размере — так он
            // не обрезается в карточке. В кэш сводки кладём уже вписанную копию: полноразмерный
            // bitmap часов/календаря нельзя тащить в RemoteViews.
            val bitmap = raw.fitWithin(SNAPSHOT_PX)
            if (bitmap !== raw) raw.recycle()
            Entry(label = pm.getApplicationLabel(info).toString(), bitmap = bitmap)
        } catch (e: PackageManager.NameNotFoundException) {
            null
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Не удалось снять значок $packageName для сводки", e)
            null
        }
        val entry = fromPackage ?: notificationIcon.toEntry(context, packageName) ?: return
        synchronized(cache) {
            cache.put(packageName, entry)
        }
    }

    private fun loadFromDiskCache(context: Context, packageName: String): Entry? {
        if (isDynamicLauncherIcon(context, packageName)) return null
        val versionCode = AppIconDiskCache.currentVersionCode(context, packageName)
        val loaded = when {
            versionCode != null -> AppIconDiskCache.load(context, packageName, versionCode)
            else -> AppIconDiskCache.loadAny(context, packageName)
        } ?: return null
        val fitted = loaded.fitWithin(SNAPSHOT_PX)
        if (fitted !== loaded) loaded.recycle()
        val label = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        }.getOrDefault(packageName)
        return Entry(label = label, bitmap = fitted)
    }

    fun label(packageName: String): String? = synchronized(cache) { cache.get(packageName)?.label }

    fun get(packageName: String): Entry? = synchronized(cache) { cache.get(packageName) }

    fun store(packageName: String, label: String, bitmap: Bitmap) {
        synchronized(cache) {
            cache.put(packageName, Entry(label, bitmap))
        }
    }

    fun clear() {
        synchronized(cache) {
            cache.evictAll()
        }
    }
}

/**
 * Текст карточки усыплённого постоянного статуса.
 * `null` — у строки уже есть текст, а новый пост пришёл без extras: не затирать.
 * Пустые extras у новой карточки заменяются именем приложения, иначе пакет не попадёт
 * в строку иконок сводки.
 */
internal fun ongoingCardContent(
    extractedTitle: String?,
    extractedText: String?,
    existingTitle: String?,
    existingText: String?,
    packageName: String,
    appLabel: String?,
): Pair<String?, String?>? {
    if (!extractedTitle.isNullOrBlank() || !extractedText.isNullOrBlank()) {
        return extractedTitle to extractedText
    }
    if (!existingTitle.isNullOrBlank() || !existingText.isNullOrBlank()) return null
    val title = appLabel?.trim()?.takeIf { it.isNotEmpty() } ?: packageName
    if (title.isBlank()) return null
    return title to null
}

private fun Icon?.toEntry(context: Context, packageName: String): ShadeAppIconCache.Entry? {
    val icon = this ?: return null
    val drawable = try {
        icon.loadDrawable(context)
    } catch (e: PackageManager.NameNotFoundException) {
        null
    } ?: return null
    val bitmap = try {
        drawable.toBitmap(width = 128, height = 128).applyLauncherIconMask()
    } catch (e: IllegalArgumentException) {
        return null
    }
    return ShadeAppIconCache.Entry(label = packageName, bitmap = bitmap)
}
