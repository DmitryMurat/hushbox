package com.hushbox.app.notification

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Каталог и удаление файлов превью вложений уведомлений (см. [NotificationAttachmentExtractor]) —
 * общая точка и для сохранения при извлечении, и для очистки при удалении строки БД (см.
 * [com.hushbox.app.data.repository.NotificationRepositoryImpl]), чтобы жизненный цикл файла на
 * диске всегда совпадал с жизненным циклом строки уведомления в БД. Также используется при
 * восстановлении вложений избранных уведомлений из резервной копии (см.
 * [com.hushbox.app.data.repository.BackupRepositoryImpl]).
 */
object NotificationAttachmentStore {
    private const val DIR_NAME = "attachments"

    fun dir(context: Context): File = File(context.filesDir, DIR_NAME).apply { mkdirs() }

    /** Стабильное имя файла на основе ключа уведомления — при повторной постановке того же
     *  уведомления (см. [com.hushbox.app.data.local.NotificationDao.upsert]) или повторном
     *  восстановлении того же бэкапа файл перезаписывается на месте, а не плодится заново. */
    fun fileNameFor(notificationKey: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(notificationKey.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) } + ".jpg"
    }

    suspend fun write(context: Context, notificationKey: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val file = File(dir(context), fileNameFor(notificationKey))
        file.writeBytes(bytes)
        file.absolutePath
    }

    suspend fun delete(path: String) = withContext(Dispatchers.IO) {
        runCatching { File(path).delete() }
    }
}
