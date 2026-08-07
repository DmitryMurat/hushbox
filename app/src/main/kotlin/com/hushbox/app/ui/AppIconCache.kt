package com.hushbox.app.ui

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * PackageManager.getApplicationIcon()/getApplicationLabel() — синхронные binder-вызовы с
 * декодированием drawable, которые раньше выполнялись прямо в remember{} на композиции карточки.
 * HorizontalPager по умолчанию не держит соседние страницы заранее скомпонованными, поэтому
 * каждое переключение вкладки заново вызывало их для всех видимых карточек на главном потоке —
 * отсюда подтормаживание при свайпе. Кэш живёт дольше composable и переживает пересоздание страниц.
 */
object AppIconCache {
    private val icons = ConcurrentHashMap<String, ImageBitmap>()
    // ConcurrentHashMap не допускает null-значения (несмотря на nullable тип параметра в Kotlin —
    // это ограничение самого java.util.concurrent.ConcurrentHashMap), поэтому пакеты без иконки
    // (например, уже удалённые) кэшируются отдельным сетом, а не значением null в icons.
    private val missingIcons = ConcurrentHashMap.newKeySet<String>()
    private val labels = ConcurrentHashMap<String, String>()

    fun peekIcon(packageName: String): ImageBitmap? = icons[packageName]

    fun peekLabel(packageName: String): String? = labels[packageName]

    suspend fun icon(context: Context, packageName: String): ImageBitmap? {
        icons[packageName]?.let { return it }
        if (missingIcons.contains(packageName)) return null
        return withContext(Dispatchers.IO) {
            val bitmap = runCatching {
                context.packageManager.getApplicationIcon(packageName).toBitmap().asImageBitmap()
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
}
