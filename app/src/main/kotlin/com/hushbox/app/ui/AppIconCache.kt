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
 */
object AppIconCache {
    private val icons = ConcurrentHashMap<String, ImageBitmap>()
    // ConcurrentHashMap не допускает null-значения (несмотря на nullable тип параметра в Kotlin —
    // это ограничение самого java.util.concurrent.ConcurrentHashMap), поэтому пакеты без иконки
    // (например, уже удалённые) кэшируются отдельным сетом, а не значением null в icons.
    private val missingIcons = ConcurrentHashMap.newKeySet<String>()
    private val labels = ConcurrentHashMap<String, String>()
    private val installed = ConcurrentHashMap<String, Boolean>()

    fun peekIcon(packageName: String): ImageBitmap? = icons[packageName]

    fun peekLabel(packageName: String): String? = labels[packageName]

    fun peekInstalled(packageName: String): Boolean? = installed[packageName]

    suspend fun icon(context: Context, packageName: String): ImageBitmap? {
        icons[packageName]?.let { return it }
        if (missingIcons.contains(packageName)) return null
        return withContext(Dispatchers.IO) {
            val sizePx = iconSizePx(context)
            val bitmap = runCatching {
                context.packageManager.getApplicationIcon(packageName)
                    .toLauncherIconBitmap(
                        targetPx = sizePx,
                        dynamic = isDynamicLauncherIcon(context, packageName),
                    )
                    .asImageBitmap()
            }.getOrNull()
            if (bitmap != null) icons[packageName] = bitmap else missingIcons.add(packageName)
            bitmap
        }
    }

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
