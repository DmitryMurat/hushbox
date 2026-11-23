package com.hushbox.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Размер кэшируемой иконки в dp — чуть выше карточки (40 dp), с запасом под плотность. */
internal const val APP_ICON_CACHE_SIZE_DP = 64

/**
 * PackageManager.getApplicationIcon()/getApplicationLabel() — синхронные binder-вызовы с
 * декодированием drawable, которые раньше выполнялись прямо в remember{} на композиции карточки.
 * HorizontalPager по умолчанию не держит соседние страницы заранее скомпонованными, поэтому
 * каждое переключение вкладки заново вызывало их для всех видимых карточек на главном потоке —
 * отсюда подтормаживание при свайпе. Кэш живёт дольше composable и переживает пересоздание страниц.
 *
 * Иконки кладутся уже даунскейленными до [APP_ICON_CACHE_SIZE_DP] — полноразмерный launcher-icon
 * в кэше не нужен (карточки/фильтры показывают 24–40 dp). LRU не заводим: объём — сотни пакетов.
 *
 * Диск ([AppIconDiskCache]): память → файл `package@versionCode` → PackageManager; при успехе PM
 * пишем на диск. Удалённое приложение — `loadAny` с диска вместо заглушки. Динамические значки
 * (часы/календарь) на диск не сохраняем.
 */
object AppIconCache {
    private val bitmaps = ConcurrentHashMap<String, Bitmap>()
    private val imageBitmaps = ConcurrentHashMap<String, ImageBitmap>()
    private val cachedVersions = ConcurrentHashMap<String, Long>()
    // ConcurrentHashMap не допускает null-значения (несмотря на nullable тип параметра в Kotlin —
    // это ограничение самого java.util.concurrent.ConcurrentHashMap), поэтому пакеты без иконки
    // (например, уже удалённые и без файла на диске) кэшируются отдельным сетом.
    private val missingIcons = ConcurrentHashMap.newKeySet<String>()
    private val labels = ConcurrentHashMap<String, String>()
    private val installed = ConcurrentHashMap<String, Boolean>()

    fun peekIcon(packageName: String): ImageBitmap? = imageBitmaps[packageName]

    fun peekLabel(packageName: String): String? = labels[packageName]

    fun peekInstalled(packageName: String): Boolean? = installed[packageName]

    suspend fun icon(context: Context, packageName: String): ImageBitmap? {
        resolve(context, packageName) ?: return null
        return imageBitmaps[packageName]
    }

    /**
     * Тот же значок, что и [icon], но как [Bitmap] — для RemoteViews / NotificationCompat.largeIcon.
     * Не отдаёт владение: вызывающая сторона не должна recycle'ить результат.
     */
    suspend fun bitmap(context: Context, packageName: String): Bitmap? = resolve(context, packageName)

    /**
     * Синхронный вариант [bitmap] для BroadcastReceiver / RemoteViews, где нет корутины.
     * Binder/IO — на вызывающем потоке; звать с фонового.
     */
    fun bitmapBlocking(context: Context, packageName: String): Bitmap? {
        if (packageName.isBlank()) return null
        bitmaps[packageName]?.let { return it }
        if (shouldSkipAsMissing(context, packageName)) return null
        return resolveOnIo(context, packageName, AppIconDiskCache.currentVersionCode(context, packageName))
    }

    /**
     * Гарантирует файл на диске для текущей версии пакета (вызов при ingest уведомления).
     * No-op, если файл уже есть, пакет dynamic или приложение недоступно.
     */
    suspend fun ensureDiskIcon(context: Context, packageName: String) = withContext(Dispatchers.IO) {
        if (packageName.isBlank()) return@withContext
        if (isDynamicLauncherIcon(context, packageName)) return@withContext
        val versionCode = AppIconDiskCache.currentVersionCode(context, packageName) ?: return@withContext
        if (AppIconDiskCache.has(context, packageName, versionCode)) {
            // Подтянуть в память, если ещё нет или версия устарела.
            rememberFromDiskIfNeeded(context, packageName, versionCode)
            return@withContext
        }
        val sizePx = iconSizePx(context)
        val loaded = loadFromPackageManager(context, packageName, sizePx, dynamic = false)
            ?: return@withContext
        runCatching { AppIconDiskCache.put(context, packageName, versionCode, loaded) }
        putInMemory(packageName, loaded, versionCode)
        missingIcons.remove(packageName)
        installed[packageName] = true
    }

    private suspend fun resolve(context: Context, packageName: String): Bitmap? {
        if (packageName.isBlank()) return null
        // Память — источник правды до следующего ensureDiskIcon (ingest сменит версию).
        bitmaps[packageName]?.let { return it }
        if (shouldSkipAsMissing(context, packageName)) return null
        return withContext(Dispatchers.IO) {
            resolveOnIo(context, packageName, AppIconDiskCache.currentVersionCode(context, packageName))
        }
    }

    /**
     * Negative-cache не вечный: приложение могли переустановить после miss, либо на диск
     * успели положить снимок. Если пакет снова виден PackageManager'у или есть файл — сбрасываем
     * флаг и даём [resolveOnIo] ещё одну попытку.
     */
    private fun shouldSkipAsMissing(context: Context, packageName: String): Boolean {
        if (!missingIcons.contains(packageName)) return false
        val installedNow = runCatching {
            context.packageManager.getApplicationInfo(packageName, 0)
            true
        }.getOrDefault(false)
        if (installedNow || AppIconDiskCache.loadAny(context, packageName) != null) {
            missingIcons.remove(packageName)
            return false
        }
        return true
    }

    private fun resolveOnIo(context: Context, packageName: String, versionCode: Long?): Bitmap? {
        val dynamic = isDynamicLauncherIcon(context, packageName)
        // Установлен и версия известна — сначала диск для этой версии (кроме dynamic).
        if (versionCode != null && !dynamic) {
            AppIconDiskCache.load(context, packageName, versionCode)?.let { fromDisk ->
                putInMemory(packageName, fromDisk, versionCode)
                missingIcons.remove(packageName)
                installed[packageName] = true
                return fromDisk
            }
        }
        // Кэша нет — тянем из приложения напрямую.
        val sizePx = iconSizePx(context)
        val fromPm = loadFromPackageManager(context, packageName, sizePx, dynamic)
        if (fromPm != null) {
            if (versionCode != null && !dynamic) {
                // Сбой диска не должен лишать UI живого значка из PackageManager.
                runCatching { AppIconDiskCache.put(context, packageName, versionCode, fromPm) }
            }
            putInMemory(packageName, fromPm, versionCode)
            missingIcons.remove(packageName)
            installed[packageName] = true
            return fromPm
        }
        // Приложение недоступно — любой файл на диске (последняя известная версия).
        if (!dynamic) {
            AppIconDiskCache.loadAny(context, packageName)?.let { leftover ->
                putInMemory(packageName, leftover, versionCode = null)
                missingIcons.remove(packageName)
                installed[packageName] = false
                return leftover
            }
        }
        missingIcons.add(packageName)
        installed[packageName] = false
        return null
    }

    private fun rememberFromDiskIfNeeded(context: Context, packageName: String, versionCode: Long) {
        if (bitmaps[packageName] != null && cachedVersions[packageName] == versionCode) return
        AppIconDiskCache.load(context, packageName, versionCode)?.let { fromDisk ->
            putInMemory(packageName, fromDisk, versionCode)
            missingIcons.remove(packageName)
        }
    }

    private fun putInMemory(packageName: String, bitmap: Bitmap, versionCode: Long?) {
        bitmaps[packageName] = bitmap
        imageBitmaps[packageName] = bitmap.asImageBitmap()
        if (versionCode != null) {
            cachedVersions[packageName] = versionCode
        } else {
            cachedVersions.remove(packageName)
        }
    }

    /**
     * Через [android.content.pm.ApplicationInfo], не через String-overload getApplicationIcon:
     * у пакетов без явного icon resource (в т.ч. в Robolectric shadow) String-путь бросает
     * NameNotFoundException, а ApplicationInfo отдаёт дефолтный drawable.
     */
    private fun loadFromPackageManager(
        context: Context,
        packageName: String,
        sizePx: Int,
        dynamic: Boolean,
    ): Bitmap? = runCatching {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(packageName, 0)
        pm.getApplicationIcon(info).toLauncherIconBitmap(targetPx = sizePx, dynamic = dynamic)
    }.getOrNull()

    suspend fun label(context: Context, packageName: String): String {
        labels[packageName]?.let { return it }
        return withContext(Dispatchers.IO) {
            val resolved = runCatching {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
            }.getOrDefault(packageName)
            labels[packageName] = resolved
            resolved
        }
    }

    /** Есть ли пакет на устройстве (с учётом package visibility). Удалённые приложения —
     *  `false`; результат кэшируется. */
    suspend fun isInstalled(context: Context, packageName: String): Boolean {
        installed[packageName]?.let { return it }
        return withContext(Dispatchers.IO) {
            val present = runCatching {
                context.packageManager.getApplicationInfo(packageName, 0)
                true
            }.getOrDefault(false)
            installed[packageName] = present
            present
        }
    }

    private fun iconSizePx(context: Context): Int =
        (APP_ICON_CACHE_SIZE_DP * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
}

/**
 * Готовит значок к показу. Обычный — уменьшает до [targetPx] и обрезает маской лаунчера.
 * Динамический (часы, календарь) оставляет в системном размере: принудительный масштаб
 * режет уже собранный циферблат. Исходный bitmap системы не recycle'ится.
 */
internal fun Drawable.toLauncherIconBitmap(
    targetPx: Int,
    dynamic: Boolean,
    resize: Boolean = true,
): Bitmap {
    val source = toBitmap()
    if (dynamic) {
        val config = source.config ?: Bitmap.Config.ARGB_8888
        return source.copy(config, false) ?: source
    }
    val sized = if (resize) downscaleIconBitmap(source, targetPx) else source
    return sized.applyLauncherIconMask()
}

/**
 * Уменьшает bitmap так, чтобы большая сторона стала не больше [maxPx], пропорции сохраняются.
 * Исходник не recycle'ится: им может владеть кэш. Уже влезающий возвращается как есть.
 *
 * Для строки сводки в шторке. Полноразмерный значок часов или календаря в RemoteViews
 * не проходит в binder-транзакцию: `notify` бросает TransactionTooLargeException, коллектор
 * сводки на этом умирает, и счётчик новых больше не обновляется, пока его не пересоберёт
 * явный refresh («Прочитать все»).
 */
internal fun Bitmap.fitWithin(maxPx: Int): Bitmap {
    if (maxPx <= 0 || width <= 0 || height <= 0) return this
    val maxSide = maxOf(width, height)
    if (maxSide <= maxPx) return this
    val scale = maxPx.toFloat() / maxSide
    val targetW = (width * scale).roundToInt().coerceAtLeast(1)
    val targetH = (height * scale).roundToInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(this, targetW, targetH, true)
}

/** Уменьшает launcher-bitmap до [sizePx]; исходник recycle'ится, если создана новая копия. */
internal fun downscaleIconBitmap(source: Bitmap, sizePx: Int): Bitmap {
    if (source.width == sizePx && source.height == sizePx) return source
    return Bitmap.createScaledBitmap(source, sizePx, sizePx, true).also { scaled ->
        if (scaled !== source) source.recycle()
    }
}
