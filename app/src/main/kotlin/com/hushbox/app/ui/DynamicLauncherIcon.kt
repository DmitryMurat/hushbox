package com.hushbox.app.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import java.util.concurrent.ConcurrentHashMap

/**
 * Лаунчерные значки, которые система сама перерисовывает: стрелки часов и число календаря.
 *
 * Пакет часов — обработчик [AlarmClock.ACTION_SHOW_ALARMS], пакет календаря — активность
 * с [Intent.CATEGORY_APP_CALENDAR]. Отдельный признак — метаданные `{package}.dynamic_icons`,
 * тем же ключом пользуется Launcher3. Это контракт платформы, без привязки к прошивке.
 *
 * Такой значок нельзя прогонять через [downscaleIconBitmap]: система отдаёт его уже
 * собранным, часто не в том размере, который кэширует приложение, и принудительный
 * масштаб обрезает циферблат.
 */
internal fun isDynamicLauncherIcon(context: Context, packageName: String): Boolean {
    if (packageName.isEmpty()) return false
    dynamicIconDecisions[packageName]?.let { return it }
    val dynamic = isDynamicLauncherIcon(
        packageName = packageName,
        clockPackage = clockPackage(context),
        calendarPackage = calendarPackage(context),
        dynamicIconMetadata = declaresDynamicIcons(context, packageName),
    )
    dynamicIconDecisions[packageName] = dynamic
    return dynamic
}

internal fun isDynamicLauncherIcon(
    packageName: String,
    clockPackage: String?,
    calendarPackage: String?,
    dynamicIconMetadata: Boolean,
): Boolean {
    if (packageName.isEmpty()) return false
    return packageName == clockPackage || packageName == calendarPackage || dynamicIconMetadata
}

private const val DYNAMIC_ICONS_METADATA_SUFFIX = ".dynamic_icons"

private val dynamicIconDecisions = ConcurrentHashMap<String, Boolean>()
private val resolveLock = Any()
private var clockPackageName: String? = null
private var calendarPackageName: String? = null
private var packagesResolved = false

private fun clockPackage(context: Context): String? = resolvedPackages(context).first

private fun calendarPackage(context: Context): String? = resolvedPackages(context).second

private fun resolvedPackages(context: Context): Pair<String?, String?> = synchronized(resolveLock) {
    if (!packagesResolved) {
        clockPackageName = resolvePackage(
            context,
            Intent(AlarmClock.ACTION_SHOW_ALARMS).addCategory(Intent.CATEGORY_DEFAULT),
        )
        calendarPackageName = resolvePackage(
            context,
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR),
        )
        packagesResolved = true
    }
    clockPackageName to calendarPackageName
}

private fun resolvePackage(context: Context, intent: Intent): String? {
    val packageName = runCatching {
        context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo
            ?.packageName
    }.getOrNull()
    if (packageName.isNullOrBlank() || packageName == "android") return null
    return packageName
}

/** `{package}.dynamic_icons` на приложении или на его launcher-активности. */
private fun declaresDynamicIcons(context: Context, packageName: String): Boolean {
    val pm = context.packageManager
    val key = packageName + DYNAMIC_ICONS_METADATA_SUFFIX
    val appMetadata = runCatching {
        pm.getApplicationInfo(packageName, PackageManager.GET_META_DATA).metaData
    }.getOrNull()
    if (appMetadata?.containsKey(key) == true) return true
    val component = pm.getLaunchIntentForPackage(packageName)?.component ?: return false
    val activityMetadata = runCatching {
        pm.getActivityInfo(component, PackageManager.GET_META_DATA).metaData
    }.getOrNull()
    return activityMetadata?.containsKey(key) == true
}
