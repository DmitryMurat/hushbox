package com.hushbox.app.data.local

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.Flow

data class NotificationContent(val title: String?, val text: String?, val postedAt: Long)

/** Строка [pagingSource]/[pagingSourceFavorites]: уведомление вместе с его признаками классификатора,
 * полученными одним JOIN-запросом вместо отдельного SELECT на каждый элемент страницы (см.
 * [com.hushbox.app.notification.NotificationEnricher.toListItem]) — features могут отсутствовать
 * (LEFT JOIN), поэтому поле nullable. */
data class NotificationWithFeatures(
    @Embedded val notification: NotificationEntity,
    @Embedded val features: NotificationFeatureEntity?,
)

/** Строка [observeTopPackageCounts] — топ приложений для экрана «Статистика». */
data class PackageCountRow(val packageName: String, val count: Int)

/** id + packageName самой свежей строки по ключу — для [findIdAndPackageByKey]. */
data class NotificationIdPackageRow(val id: Long, val packageName: String)

/** Строка [observeHiddenLowCountsByDay] — число «скрытых» за календарный день (`YYYY-MM-DD` local). */
data class DayCountRow(val day: String, val count: Int)

/** Строка [observePackageCriticalShares] — доля вручную помеченных IMPORTANT для рейтинга полезности. */
data class PackageCriticalShareRow(val packageName: String, val totalCount: Int, val importantCount: Int)

/** Результат [NotificationDao.absorbRestoredShade]: какую строку оставили и какие вложения ушли вместе с дублем. */
data class AbsorbRestoredShadeResult(
    val keptId: Long,
    val removedAttachmentPaths: List<String>,
)

/** Ключ и текст ручной коррекции «Важные» — защита шторки после «Вернуть». */
data class ImportantCorrectionShadeRow(
    val notificationKey: String,
    val title: String?,
    val text: String?,
)

/** Насколько близко по времени два поста с одинаковым содержимым, но разным notificationKey,
 * ещё считаются одним и тем же уведомлением (см. [NotificationDao.upsert]), а не совпадением
 * текста двух разных сообщений. То же окно у снятия, если шторка прислала уже новый ключ. */
internal const val DUPLICATE_CONTENT_WINDOW_MS = 15_000L

/** Насколько близко по времени два поста с одним notificationKey и отличиями только в цифрах
 * (проценты, байты, счётчики устройств) считаются одним и тем же техническим обновлением, а не
 * новым сообщением (см. [isNumericOnlyChange] и [NotificationDao.upsert]). */
private const val NUMERIC_UPDATE_WINDOW_MS = 60_000L

private val DIGITS_REGEX = Regex("\\d+")

/** "45%" -> "#%", "870 KB" -> "# KB" — схлопывает числовые прогоны в один маркер, чтобы сравнивать
 * текст без учёта конкретных цифр. */
private fun normalizeNumbers(s: String?): String? = s?.let { DIGITS_REGEX.replace(it, "#") }

/** Значимый ли остаток строки после полного удаления цифр — защита от схлопывания содержимого,
 * которое целиком состоит из чисел (например, два разных одноразовых кода одного контакта:
 * "123456" -> "789012" не должны считаться "тем же прогрессом"). */
private fun hasSignificantNonDigitContent(s: String?): Boolean =
    s != null && DIGITS_REGEX.replace(s, "").isNotBlank()

/**
 * true, если два значения одного поля — либо точное совпадение, либо отличаются только цифрами,
 * и после их удаления в новом значении остаётся значимый (непустой) текст.
 */
private fun isNumericOnlyChange(existing: String?, updated: String?): Boolean {
    if (existing == updated) return true
    return normalizeNumbers(existing) == normalizeNumbers(updated) && hasSignificantNonDigitContent(updated)
}

@Dao
interface NotificationDao {

    /**
     * Android переиспользует один и тот же [NotificationEntity.notificationKey] для всех
     * сообщений одного чата (каждое новое сообщение — это `notify()` с тем же id/tag), поэтому
     * по ключу может существовать несколько строк — берём самую свежую (текущий "активный слот"
     * этого ключа в системной шторке).
     */
    @Query("SELECT id FROM notifications WHERE notificationKey = :key ORDER BY id DESC LIMIT 1")
    suspend fun findIdByKey(key: String): Long?

    @Query("SELECT title, text, postedAt FROM notifications WHERE id = :id LIMIT 1")
    suspend fun findContentById(id: Long): NotificationContent?

    /** Один SELECT `(id, packageName)` для горячего пути OPENED/DISMISSED ([recordEventForKey]). */
    @Query(
        """
        SELECT id, packageName FROM notifications
        WHERE notificationKey = :key
        ORDER BY id DESC LIMIT 1
        """,
    )
    suspend fun findIdAndPackageByKey(key: String): NotificationIdPackageRow?

    /**
     * Иногда приложение перевыпускает уведомление с новым `tag`/`id` (а значит и новым
     * [NotificationEntity.notificationKey]) просто чтобы добавить/поменять action-кнопки —
     * содержимое (заголовок/текст) при этом не меняется. [findIdByKey] такое не находит, поэтому
     * ищем недавнюю (см. [DUPLICATE_CONTENT_WINDOW_MS]) строку с тем же пакетом и содержимым.
     */
    @Query(
        """
        SELECT id FROM notifications
        WHERE packageName = :packageName AND title IS :title AND text IS :text AND postedAt >= :since
        ORDER BY id DESC LIMIT 1
        """,
    )
    suspend fun findRecentDuplicateByContent(packageName: String, title: String?, text: String?, since: Long): Long?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: NotificationEntity): Long

    @Query("UPDATE notifications SET postedAt = :postedAt WHERE id = :id")
    suspend fun updatePostedAt(id: Long, postedAt: Long)

    /** Склейка повторного поста: в шторке жива уже новая копия, её ключ и нужен свайпу. */
    @Query("UPDATE notifications SET postedAt = :postedAt, notificationKey = :notificationKey WHERE id = :id")
    suspend fun updatePostedAtAndKey(id: Long, postedAt: Long, notificationKey: String)

    @Query("UPDATE notifications SET title = :title, text = :text, postedAt = :postedAt WHERE id = :id")
    suspend fun updateContent(id: Long, title: String?, text: String?, postedAt: Long)

    @Query("SELECT attachmentPath FROM notifications WHERE id = :id")
    suspend fun findAttachmentPathById(id: Long): String?

    @Query("UPDATE notifications SET attachmentPath = :attachmentPath WHERE id = :id")
    suspend fun updateAttachmentPath(id: Long, attachmentPath: String)

    /**
     * Вставляет новое уведомление, либо, если по [NotificationEntity.notificationKey] уже есть
     * самая свежая строка с точно таким же заголовком/текстом, обновляет у неё только `postedAt` —
     * это повторная отправка того же самого уведомления (прогресс-бар, счётчик и т.п.), и `isRead`
     * трогать не нужно, иначе такое уведомление никогда не помечается прочитанным.
     *
     * Если заголовок/текст отличаются, но только цифрами (см. [isNumericOnlyChange]) и это
     * произошло в пределах [NUMERIC_UPDATE_WINDOW_MS] — это техническое обновление одного и того
     * же уведомления (проценты загрузки, счётчик байт, число подключённых устройств и т.п.), и
     * строку тоже обновляем на месте, но уже с новым содержимым, чтобы в списке было видно
     * финальное значение, а не десятки промежуточных.
     *
     * Если же отличия не сводятся к цифрам — это новое сообщение в том же чате (Android даёт ему
     * тот же notificationKey, потому что приложение обновляет одно и то же системное
     * уведомление), и его нужно вставить отдельной строкой, а не затереть предыдущее: иначе
     * пользователь теряет предыдущие сообщения из истории.
     *
     * Если по notificationKey совпадения нет вовсе — прежде чем вставлять новую строку, проверяем
     * [findRecentDuplicateByContent]: то же самое уведомление могло прийти под другим key (см. его
     * комментарий) — иначе получаем в списке дубль, отличающийся только набором action-кнопок.
     * У склеенной строки ключ заменяется на ключ этой новой копии: старый уже снят, а свайп
     * придёт с новым.
     *
     * [systemRedactedSensitive]: Android подменил title/text заглушкой (см.
     * [com.hushbox.app.data.local.NotificationFeatureEntity.systemRedactedSensitive]) — у разных
     * SMS/OTP содержимое для слушателя одинаковое, поэтому схлопывать нельзя: всегда новая строка.
     *
     * `attachmentPath` при merge эта функция не трогает (в отличие от `postedAt`/содержимого) —
     * перестановку колонки и удаление вытесненного файла делает
     * [com.hushbox.app.data.repository.NotificationRepositoryImpl.upsert] поверх результата.
     */
    @Transaction
    suspend fun upsert(entity: NotificationEntity, systemRedactedSensitive: Boolean = false): Long {
        // Заглушка Android одинакова у всех sensitive-уведомлений — дедуп по title/text смёл бы
        // разные SMS в одну строку (в т.ч. при одном notificationKey диалога Messages).
        if (systemRedactedSensitive) {
            return insert(entity)
        }
        val existingId = findIdByKey(entity.notificationKey)
        if (existingId != null) {
            val existingContent = findContentById(existingId)
            if (existingContent != null) {
                if (existingContent.title == entity.title && existingContent.text == entity.text) {
                    updatePostedAt(existingId, entity.postedAt)
                    return existingId
                }
                val withinWindow = entity.postedAt - existingContent.postedAt in 0..NUMERIC_UPDATE_WINDOW_MS
                if (withinWindow &&
                    isNumericOnlyChange(existingContent.title, entity.title) &&
                    isNumericOnlyChange(existingContent.text, entity.text)
                ) {
                    updateContent(existingId, entity.title, entity.text, entity.postedAt)
                    return existingId
                }
            }
        }
        val duplicateId = findRecentDuplicateByContent(
            entity.packageName,
            entity.title,
            entity.text,
            entity.postedAt - DUPLICATE_CONTENT_WINDOW_MS,
        )
        if (duplicateId != null) {
            updatePostedAtAndKey(duplicateId, entity.postedAt, entity.notificationKey)
            return duplicateId
        }
        return insert(entity)
    }

    @Query("SELECT * FROM notifications WHERE notificationKey = :key ORDER BY id ASC")
    suspend fun findAllByKey(key: String): List<NotificationEntity>

    /**
     * Возврат из рейтингового snooze: одна карточка во «Важных».
     * Берём уже исправленную строку (или ещё усыплённую, если коррекция не успела),
     * переписываем текст и время поста из шторки. Скрытый дубль с тем же текстом,
     * вставленный позже, удаляем. Более раннее сообщение с другим текстом остаётся.
     */
    @Transaction
    suspend fun absorbRestoredShade(entity: NotificationEntity): AbsorbRestoredShadeResult {
        val rows = findAllByKey(entity.notificationKey)
        val keep = rows.filter { it.correctedPriority == Priority.IMPORTANT }.maxByOrNull { it.id }
            ?: rows.filter { it.ratingSnoozed }.maxByOrNull { it.id }
            ?: rows.maxByOrNull { it.id }
        if (keep == null) {
            val id = insert(
                entity.copy(
                    classifiedPriority = entity.classifiedPriority ?: Priority.IMPORTANT,
                    ratingSnoozed = false,
                ),
            )
            return AbsorbRestoredShadeResult(id, emptyList())
        }
        updateRestoredShadeRow(keep.id, entity.title, entity.text, entity.postedAt)
        val dupes = rows.filter { row ->
            row.id > keep.id &&
                row.correctedPriority != Priority.IMPORTANT &&
                row.title == entity.title &&
                row.text == entity.text
        }
        val removedPaths = dupes.mapNotNull { it.attachmentPath }
        if (dupes.any { it.isFavorite } && !keep.isFavorite) {
            setFavorite(keep.id, true)
        }
        dupes.forEach { delete(it.id) }
        return AbsorbRestoredShadeResult(keep.id, removedPaths)
    }

    @Query(
        """
        UPDATE notifications
        SET title = :title, text = :text, postedAt = :postedAt,
            classifiedPriority = 'IMPORTANT', ratingSnoozed = 0
        WHERE id = :id
        """,
    )
    suspend fun updateRestoredShadeRow(id: Long, title: String?, text: String?, postedAt: Long)

    @Query("SELECT * FROM notifications ORDER BY postedAt DESC")
    fun observeAll(): Flow<List<NotificationEntity>>

    /**
     * Как [observeAll], но ограничена скользящим окном `[now - windowMs, now]` — история копится
     * бесконечно, а экранам вроде «Уведомления»/«Статистика»/статус-сводке в шторке нужны только
     * последние часы/дни. Features — одним LEFT JOIN (как [pagingSource]), без отдельного
     * batch-`getFeatures`. Порог "now" вычисляется прямо в SQLite (`strftime('%s','now')`, UTC —
     * тот же эпох-миллис, что и [NotificationEntity.postedAt]), а не передаётся из Kotlin, чтобы
     * при каждом переисполнении запроса (любая запись в таблицу инвалидирует Flow) окно пересчитывалось
     * от актуального "сейчас", а не от момента подписки — иначе постаревшие уведомления оставались
     * бы видны сколь угодно долго. Использует индекс на `postedAt`.
     */
    @Query(
        """
        SELECT notifications.*, notification_features.* FROM notifications
        LEFT JOIN notification_features ON notification_features.notificationId = notifications.id
        WHERE notifications.postedAt >= (CAST(strftime('%s', 'now') AS INTEGER) * 1000) - :windowMs
        ORDER BY notifications.postedAt DESC
        """,
    )
    fun observeRecent(windowMs: Long): Flow<List<NotificationWithFeatures>>

    /**
     * Как [observeRecent], но порог — не скользящее окно, а начало текущих календарных суток по
     * локальной таймзоне устройства (для экрана «Сегодня»: уведомления с полуночи, а не за
     * последние 24 часа). `strftime('%s','now','localtime','start of day')` возвращает начало
     * локальных суток, но промаркированное как UTC — поэтому вычитаем `strftime('%s','now','localtime')`
     * и прибавляем `strftime('%s','now')`, чтобы получить настоящий epoch-порог с учётом смещения
     * таймзоны. Как и в [observeRecent], всё вычисляется прямо в SQLite при каждом переисполнении
     * запроса, а не передаётся из Kotlin, — иначе граница суток не пересчитывалась бы после полуночи.
     */
    @Query(
        """
        SELECT notifications.*, notification_features.* FROM notifications
        LEFT JOIN notification_features ON notification_features.notificationId = notifications.id
        WHERE notifications.postedAt >= (
            CAST(strftime('%s', 'now', 'localtime', 'start of day') AS INTEGER)
            - CAST(strftime('%s', 'now', 'localtime') AS INTEGER)
            + CAST(strftime('%s', 'now') AS INTEGER)
        ) * 1000
        ORDER BY notifications.postedAt DESC
        """,
    )
    fun observeToday(): Flow<List<NotificationWithFeatures>>

    /**
     * Топ пакетов по числу уведомлений в скользящем окне — SQL-агрегат для «Статистики»
     * (без загрузки тысяч [NotificationEntity] в память).
     */
    @Query(
        """
        SELECT packageName AS packageName, COUNT(*) AS count FROM notifications
        WHERE postedAt >= (CAST(strftime('%s', 'now') AS INTEGER) * 1000) - :windowMs
          AND ((title IS NOT NULL AND TRIM(title) != '') OR (text IS NOT NULL AND TRIM(text) != ''))
        GROUP BY packageName
        ORDER BY count DESC
        LIMIT :limit
        """,
    )
    fun observeTopPackageCounts(windowMs: Long, limit: Int): Flow<List<PackageCountRow>>

    /**
     * Число «скрытых» по календарным дням (`YYYY-MM-DD` в локальной таймзоне) — для графика
     * «Скрытые за день» на «Статистике» и 7-дневного среднего виджета. Считает строки с
     * [NotificationEntity.classifiedPriority] = LOW (снимок на ingest / ручную коррекцию),
     * не системные, не whitelist/blacklist, с непустым текстом.
     *
     * Сырой [NotificationEntity.score] не используется: низкий модельный скор у CRITICAL
     * (ключевые слова, звонок/будильник, критичный пакет) не должен попадать в Hidden.
     * Сегодняшняя цифра на виджете/шторке по-прежнему считается live через
     * [com.hushbox.app.notification.NotificationEnricher.toListItem].
     */
    @Query(
        """
        SELECT
          strftime('%Y-%m-%d', postedAt / 1000, 'unixepoch', 'localtime') AS day,
          COUNT(*) AS count
        FROM notifications
        WHERE postedAt >= (CAST(strftime('%s', 'now') AS INTEGER) * 1000) - :windowMs
          AND ((title IS NOT NULL AND TRIM(title) != '') OR (text IS NOT NULL AND TRIM(text) != ''))
          AND isSystem = 0
          AND isWhitelisted = 0
          AND isBlacklisted = 0
          AND classifiedPriority = 'LOW'
        GROUP BY day
        """,
    )
    fun observeHiddenLowCountsByDay(windowMs: Long): Flow<List<DayCountRow>>

    /** MIN(postedAt) в окне — для обрезки пустых дней в начале графика «Скрытые». */
    @Query(
        """
        SELECT MIN(postedAt) FROM notifications
        WHERE postedAt >= (CAST(strftime('%s', 'now') AS INTEGER) * 1000) - :windowMs
          AND ((title IS NOT NULL AND TRIM(title) != '') OR (text IS NOT NULL AND TRIM(text) != ''))
        """,
    )
    fun observeEarliestPostedAt(windowMs: Long): Flow<Long?>

    /**
     * Доля уведомлений с ручной коррекцией IMPORTANT по пакету — компонент рейтинга полезности
     * без полного списка сущностей.
     */
    @Query(
        """
        SELECT
          packageName AS packageName,
          COUNT(*) AS totalCount,
          SUM(CASE WHEN correctedPriority = 'IMPORTANT' THEN 1 ELSE 0 END) AS importantCount
        FROM notifications
        WHERE postedAt >= (CAST(strftime('%s', 'now') AS INTEGER) * 1000) - :windowMs
          AND ((title IS NOT NULL AND TRIM(title) != '') OR (text IS NOT NULL AND TRIM(text) != ''))
        GROUP BY packageName
        """,
    )
    fun observePackageCriticalShares(windowMs: Long): Flow<List<PackageCriticalShareRow>>

    @Query("UPDATE notifications SET isRead = 1 WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("UPDATE notifications SET isRead = 0 WHERE id = :id")
    suspend fun markUnread(id: Long)

    @Query("UPDATE notifications SET isRead = 1 WHERE id IN (:ids)")
    suspend fun markRead(ids: List<Long>)

    @Query("DELETE FROM notifications WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM notifications")
    suspend fun deleteAll()

    /**
     * Ретеншн (см. [com.hushbox.app.notification.NotificationRetentionRunner]): удаляет записи
     * старше горизонта хранения. `notification_features`/`notification_events` этих строк
     * удаляются автоматически через `ON DELETE CASCADE` (см. соответствующие Entity) — отдельных
     * запросов на них не нужно. Избранные уведомления (см. [NotificationEntity.isFavorite])
     * ретеншном не затрагиваются.
     */
    @Query("DELETE FROM notifications WHERE postedAt < :threshold AND isFavorite = 0")
    suspend fun deleteOlderThan(threshold: Long): Int

    /** Пути вложений строк, которые вот-вот удалит [deleteOlderThan] (тот же WHERE) — собираются
     *  заранее, т.к. `DELETE` не возвращает удалённые строки (см. [NotificationRepositoryImpl.pruneOlderThan][com.hushbox.app.data.repository.NotificationRepositoryImpl]). */
    @Query("SELECT attachmentPath FROM notifications WHERE postedAt < :threshold AND isFavorite = 0 AND attachmentPath IS NOT NULL")
    suspend fun findAttachmentPathsOlderThan(threshold: Long): List<String>

    /** Все сохранённые пути вложений — собираются перед [deleteAll] (см.
     *  [NotificationRepositoryImpl.clearAllData][com.hushbox.app.data.repository.NotificationRepositoryImpl]), т.к. после удаления строк узнать их уже нельзя. */
    @Query("SELECT attachmentPath FROM notifications WHERE attachmentPath IS NOT NULL")
    suspend fun getAllAttachmentPaths(): List<String>

    @Query("UPDATE notifications SET isFavorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE notifications SET correctedPriority = :priority, classifiedPriority = :priority, isRead = 1 WHERE id = :id")
    suspend fun updateCorrectedPriority(id: Long, priority: Priority)

    /**
     * Повторный свайп постоянного статуса, который пользователь раньше вернул в «Важные»:
     * карточка снова «Скрытые» и непрочитанная, без новой строки (иначе обновление скорости
     * VPN затёрло бы коррекцию).
     */
    @Query(
        """
        UPDATE notifications
        SET correctedPriority = :priority, classifiedPriority = :priority, isRead = 0, postedAt = :postedAt
        WHERE id = :id
        """,
    )
    suspend fun reopenAsUnreadPriority(id: Long, priority: Priority, postedAt: Long)

    @Query("UPDATE notifications SET correctedPriority = NULL, classifiedPriority = :classifiedPriority WHERE id = :id")
    suspend fun clearCorrectedPriority(id: Long, classifiedPriority: Priority)

    @Query("UPDATE notifications SET score = :score WHERE id = :id")
    suspend fun updateScore(id: Long, score: Double?)

    @Query("UPDATE notifications SET scoreAfter = :scoreAfter WHERE id = :id")
    suspend fun updateScoreAfter(id: Long, scoreAfter: Double?)

    @Query("UPDATE notifications SET snoozedUntil = :snoozedUntil WHERE id = :id")
    suspend fun setSnoozedUntil(id: Long, snoozedUntil: Long?)

    @Query("UPDATE notifications SET ratingSnoozed = :ratingSnoozed WHERE id = :id")
    suspend fun setRatingSnoozed(id: Long, ratingSnoozed: Boolean)

    /**
     * Синхронизирует снимок приоритета и флаг [NotificationEntity.ratingSnoozed] после склейки
     * в [upsert]: иначе повторный пост, уже усыплённый рейтингом, оставлял старый
     * `classifiedPriority = IMPORTANT` при `ratingSnoozed = 1` (и наоборот).
     * Ручную коррекцию ([NotificationEntity.correctedPriority]) не затираем.
     */
    @Query(
        """
        UPDATE notifications
        SET classifiedPriority = CASE WHEN correctedPriority IS NULL THEN :classifiedPriority ELSE classifiedPriority END,
            ratingSnoozed = :ratingSnoozed
        WHERE id = :id
        """,
    )
    suspend fun updateShadeClassification(id: Long, classifiedPriority: Priority?, ratingSnoozed: Boolean)

    @Query("UPDATE notifications SET ratingSnoozed = 0 WHERE notificationKey = :notificationKey AND ratingSnoozed = 1")
    suspend fun clearRatingSnoozedByKey(notificationKey: String)

    @Query(
        """
        SELECT notificationKey FROM notifications
        WHERE ratingSnoozed = 1 AND postedAt < :threshold
        """,
    )
    suspend fun ratingSnoozedKeysPostedBefore(threshold: Long): List<String>

    /**
     * Ручные «Важные». Несколько строк одного ключа идут по id: вызывающий
     * обрабатывает их по порядку, и свежая коррекция перекрывает старую.
     */
    @Query(
        """
        SELECT notificationKey, title, text FROM notifications
        WHERE correctedPriority = 'IMPORTANT'
        ORDER BY id ASC
        """,
    )
    suspend fun importantCorrectionShadeRows(): List<ImportantCorrectionShadeRow>

    @Query("SELECT * FROM notifications WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): NotificationEntity?

    /**
     * Все ещё отложенные уведомления (независимо от того, наступило ли уже время) — забирает
     * [com.hushbox.app.di.SnoozeAlarmScheduler.rescheduleAllPending] при каждом старте процесса,
     * чтобы заново расставить точные будильники `AlarmManager`, которые система сбрасывает при
     * перезагрузке устройства.
     */
    @Query("SELECT * FROM notifications WHERE snoozedUntil IS NOT NULL")
    suspend fun getAllSnoozed(): List<NotificationEntity>

    @Query("SELECT id FROM notifications WHERE notificationKey = :key ORDER BY id DESC LIMIT 1")
    fun observeIdByKey(key: String): Flow<Long?>

    /**
     * Постраничный источник для экрана «История оповещений» ([com.hushbox.app.ui.HistoryScreen]).
     * В отличие от [observeAll], фильтрует пустые уведомления и опционально — по пакету/тексту прямо
     * в SQL, не в памяти: история копится бесконечно, грузить её целиком через Flow не масштабируется.
     * Поиск по названию приложения (в отличие от старой in-memory реализации) не покрывает — оно не
     * хранится в БД, а достаётся из PackageManager; для этого есть отдельный фильтр по пакету в UI.
     *
     * [showRuleNotifications] — управляется тумблером «Обработка правил»: уведомления из белого и
     * чёрного списков (см. [NotificationEntity.isWhitelisted]/[NotificationEntity.isBlacklisted])
     * всегда есть в таблице, но при `false` не попадают в эту выборку (экран «Отладка» использует
     * [observeAll], который такого условия не знает).
     *
     * JOIN с `notification_features` — признаки классификатора едут вместе со строкой уведомления
     * одним запросом на страницу, а не отдельным SELECT на каждый элемент (см.
     * [com.hushbox.app.notification.NotificationEnricher.toListItem]).
     */
    @Query(
        """
        SELECT notifications.*, notification_features.* FROM notifications
        LEFT JOIN notification_features ON notification_features.notificationId = notifications.id
        WHERE ((notifications.title IS NOT NULL AND TRIM(notifications.title) != '') OR (notifications.text IS NOT NULL AND TRIM(notifications.text) != ''))
          AND (:packageName IS NULL OR notifications.packageName = :packageName)
          AND (:query IS NULL OR notifications.title LIKE '%' || :query || '%' OR notifications.text LIKE '%' || :query || '%')
          AND (:showRuleNotifications = 1 OR (notifications.isWhitelisted = 0 AND notifications.isBlacklisted = 0))
        ORDER BY notifications.postedAt DESC
        """,
    )
    fun pagingSource(packageName: String?, query: String?, showRuleNotifications: Boolean): PagingSource<Int, NotificationWithFeatures>

    /**
     * Есть ли вообще уведомления в истории (без учёта фильтров по пакету/тексту, но с учётом
     * тумблера «Обработка правил») — используется экраном «История оповещений», чтобы сразу решить,
     * показывать строку фильтра или заглушку, не дожидаясь состояния пейджинга.
     */
    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM notifications
            WHERE ((title IS NOT NULL AND TRIM(title) != '') OR (text IS NOT NULL AND TRIM(text) != ''))
              AND (:showRuleNotifications = 1 OR (isWhitelisted = 0 AND isBlacklisted = 0))
        )
        """,
    )
    fun observeHasHistory(showRuleNotifications: Boolean): Flow<Boolean>

    /**
     * Постраничный источник для экрана «Избранное» — то же, что [pagingSource] (включая JOIN с
     * `notification_features`), но только уведомления с [NotificationEntity.isFavorite] = true.
     */
    @Query(
        """
        SELECT notifications.*, notification_features.* FROM notifications
        LEFT JOIN notification_features ON notification_features.notificationId = notifications.id
        WHERE notifications.isFavorite = 1
          AND ((notifications.title IS NOT NULL AND TRIM(notifications.title) != '') OR (notifications.text IS NOT NULL AND TRIM(notifications.text) != ''))
          AND (:packageName IS NULL OR notifications.packageName = :packageName)
          AND (:query IS NULL OR notifications.title LIKE '%' || :query || '%' OR notifications.text LIKE '%' || :query || '%')
        ORDER BY notifications.postedAt DESC
        """,
    )
    fun pagingSourceFavorites(packageName: String?, query: String?): PagingSource<Int, NotificationWithFeatures>

    /**
     * Есть ли вообще избранные уведомления (без учёта фильтров) — используется экраном «Избранное»,
     * чтобы сразу решить, показывать строку фильтра или заглушку, не дожидаясь состояния пейджинга.
     */
    @Query(
        """
        SELECT EXISTS(
            SELECT 1 FROM notifications
            WHERE isFavorite = 1
              AND ((title IS NOT NULL AND TRIM(title) != '') OR (text IS NOT NULL AND TRIM(text) != ''))
        )
        """,
    )
    fun observeHasFavorites(): Flow<Boolean>

    @Query(
        """
        SELECT DISTINCT packageName FROM notifications
        WHERE (title IS NOT NULL AND TRIM(title) != '') OR (text IS NOT NULL AND TRIM(text) != '')
        """,
    )
    fun observeDistinctPackages(): Flow<List<String>>

    /** Все избранные уведомления для сборки резервной копии (см.
     *  [com.hushbox.app.data.repository.BackupRepositoryImpl]) — в отличие от
     *  [pagingSourceFavorites], без пейджинга и без JOIN с фичами классификатора, они бэкапу не нужны. */
    @Query("SELECT * FROM notifications WHERE isFavorite = 1")
    suspend fun getAllFavorites(): List<NotificationEntity>

    /** Ищет строку с тем же [NotificationEntity.notificationKey] и [NotificationEntity.postedAt] —
     *  используется восстановлением избранных из резервной копии
     *  ([com.hushbox.app.data.repository.BackupRepositoryImpl]), чтобы повторное восстановление
     *  того же бэкапа не плодило дубликаты строк. */
    @Query("SELECT id FROM notifications WHERE notificationKey = :key AND postedAt = :postedAt LIMIT 1")
    suspend fun findIdByKeyAndPostedAt(key: String, postedAt: Long): Long?

    @Query("UPDATE notifications SET queuedForQuietMode = 1 WHERE id = :id")
    suspend fun setQueuedForQuietMode(id: Long)

    /** Накопленные важные уведомления, ждущие показа по завершении тихого режима — забирает
     *  [com.hushbox.app.notification.QueuedImportantNotifier]. */
    @Query("SELECT * FROM notifications WHERE queuedForQuietMode = 1 ORDER BY postedAt ASC")
    suspend fun getAllQueuedForQuietMode(): List<NotificationEntity>

    @Query("UPDATE notifications SET queuedForQuietMode = 0 WHERE id IN (:ids)")
    suspend fun clearQueuedForQuietMode(ids: List<Long>)
}
