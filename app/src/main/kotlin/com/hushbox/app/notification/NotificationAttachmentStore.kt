package com.hushbox.app.notification

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Каталог и удаление файлов превью вложений уведомлений (см. [NotificationAttachmentExtractor]) —
 * общая точка и для сохранения при извлечении, и для очистки при удалении строки БД (см.
 * [com.hushbox.app.data.repository.NotificationRepositoryImpl]), чтобы жизненный цикл файла на
 * диске всегда совпадал с жизненным циклом строки уведомления в БД.
 */
object NotificationAttachmentStore {
    private const val DIR_NAME = "attachments"

    fun dir(context: Context): File = File(context.filesDir, DIR_NAME).apply { mkdirs() }

    suspend fun delete(path: String) = withContext(Dispatchers.IO) {
        runCatching { File(path).delete() }
    }
}
