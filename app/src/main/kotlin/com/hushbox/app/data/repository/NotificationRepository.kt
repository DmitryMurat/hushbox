package com.hushbox.app.data.repository

import androidx.paging.PagingSource
import com.hushbox.app.data.local.DUPLICATE_CONTENT_WINDOW_MS
import com.hushbox.app.data.local.DayCountRow
import com.hushbox.app.data.local.ImportantCorrectionShadeRow
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationIdPackageRow
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.data.local.PackageCountRow
import com.hushbox.app.data.local.PackageCriticalShareRow
import com.hushbox.app.notification.NotificationAttachmentStore
import com.hushbox.app.notification.Priority
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/** Достаточно данных о только что записанном событии, чтобы вызывающая сторона (см.
 *  [com.hushbox.app.notification.NotificationEventRecorder]) продолжила обучение классификатора без
 *  повторного похода в БД за тем же уведомлением по ключу. */
data class RecordedNotificationEvent(val notificationId: Long, val packageName: String)

/**
 * Текст снятого уведомления, если строки с его ключом нет.
 * Так ищется карточка, в которую [com.hushbox.app.data.local.NotificationDao.upsert] уже склеил
 * повтор с другим ключом, но смена ключа ещё не записана (свайп пришёл раньше склейки).
 * Пустые заголовок и текст не используются: под них попали бы разные пустые уведомления.
 */
data class RemovalContentMatch(
    val packageName: String,
    val title: String?,
    val text: String?,
) {
    fun isUsable(): Boolean = !title.isNullOrBlank() || !text.isNullOrBlank()
}

/**
 * CRUD-ядро над уведомлениями: список, пейджинг, чтение, удаление, избранное. Прочие доменные
 * области, которые раньше жили здесь же, вынесены в отдельные репозитории — см.
 * [com.hushbox.app.data.repository.NotificationEventRepository] (журнал событий),
 * [com.hushbox.app.data.repository.ClassifierDataRepository] (признаки/affinity/веса классификатора),
 * [com.hushbox.app.notification.ClassifierFeedbackUseCase] (обучение на пользовательской реакции),
 * [com.hushbox.app.data.repository.AppWhitelistRuleRepository] (правила приоритета по пакету(+каналу),
 * включая закреплённый пользователем приоритет — см. [AppRuleEntity][com.hushbox.app.data.local.AppRuleEntity])
 * и [com.hushbox.app.data.repository.CriticalPackageRepository] (жёсткий CRITICAL-оверрайд по пакету).
 *
 * Намеренно не знает про [com.hushbox.app.notification.ClassifierFeedbackUseCase] (даже там, где
 * это выглядело бы естественно, как в [recordEventForKey]) — тот сам может нуждаться в этом
 * репозитории (например, чтобы не дублировать доступ к `notifications` через сырой DAO), а
 * `NotificationRepositoryImpl -> ClassifierFeedbackUseCase -> NotificationRepository` был бы циклом
 * зависимостей Dagger. Оркестрацию "записать событие и обучить классификатор" делает
 * [com.hushbox.app.notification.NotificationEventRecorder] уровнем выше, комбинируя этот репозиторий
 * и [com.hushbox.app.notification.ClassifierFeedbackUseCase] как равноправные зависимости.
 */
interface NotificationRepository {
    fun observeAll(): Flow<List<NotificationEntity>>

    /** Скользящее окно `[now - windowMs, now]` — см. [com.hushbox.app.data.local.NotificationDao.observeRecent]. */
    fun observeRecent(windowMs: Long): Flow<List<NotificationWithFeatures>>

    /** Текущие календарные сутки по локальной таймзоне — см. [com.hushbox.app.data.local.NotificationDao.observeToday]. */
    fun observeToday(): Flow<List<NotificationWithFeatures>>

    fun observeTopPackageCounts(windowMs: Long, limit: Int): Flow<List<PackageCountRow>>
    fun observeHiddenLowCountsByDay(windowMs: Long): Flow<List<DayCountRow>>
    fun observeEarliestPostedAt(windowMs: Long): Flow<Long?>
    fun observePackageCriticalShares(windowMs: Long): Flow<List<PackageCriticalShareRow>>

    /** Постраничный источник для «Истории оповещений» — см. [com.hushbox.app.data.local.NotificationDao.pagingSource]. */
    fun pagingSource(packageName: String?, query: String?, showRuleNotifications: Boolean): PagingSource<Int, NotificationWithFeatures>

    /** Есть ли вообще уведомления в истории — см. [com.hushbox.app.data.local.NotificationDao.observeHasHistory]. */
    fun observeHasHistory(showRuleNotifications: Boolean): Flow<Boolean>
    fun observeDistinctPackages(): Flow<List<String>>

    /**
     * @param systemRedactedSensitive см. [NotificationDao.upsert] — не схлопывать sensitive-заглушки.
     */
    suspend fun upsert(entity: NotificationEntity, systemRedactedSensitive: Boolean = false): Long

    /**
     * Повторный posted после возврата скрытого уведомления в шторку.
     * Обновляет карточку, уже перенесённую в «Важные», и удаляет скрытый дубль с тем же текстом.
     * Более ранние сообщения того же ключа с другим текстом не трогает.
     */
    suspend fun absorbRestoredShade(entity: NotificationEntity): Long

    /**
     * Дописывает путь вложения к уже сохранённой строке по [notificationKey] (после hide/cancel,
     * когда JPEG извлечён уже не на критическом пути). `false`, если строки ещё нет.
     */
    suspend fun updateAttachmentPathForKey(notificationKey: String, attachmentPath: String): Boolean

    /** Сохраняет вес классификатора на момент постановки уведомления (см. [NotificationEntity.score]). */
    suspend fun updateScore(notificationId: Long, score: Double?)

    /** Вес классификатора сразу после реакции пользователя — см. [NotificationEntity.scoreAfter] и
     *  [com.hushbox.app.notification.ClassifierFeedbackUseCase.apply]. */
    suspend fun updateScoreAfter(notificationId: Long, scoreAfter: Double?)

    /** Ручная коррекция классификации для этого оповещения — см. [NotificationEntity.correctedPriority]
     *  и [com.hushbox.app.notification.ClassifierFeedbackUseCase.correctPriority]. */
    suspend fun updateCorrectedPriority(notificationId: Long, priority: Priority)

    /** Отменяет ручную коррекцию и ставит [NotificationEntity.classifiedPriority] в значение
     *  без этой коррекции — см. [com.hushbox.app.notification.ClassifierFeedbackUseCase.revertCorrection]. */
    suspend fun clearCorrectedPriority(notificationId: Long, classifiedPriority: Priority)

    /**
     * Записывает событие по системному ключу уведомления — чистый CRUD, без обучения классификатора
     * (для него см. [com.hushbox.app.notification.NotificationEventRecorder], который вызывает этот
     * метод и поверх его результата обучает [com.hushbox.app.notification.ClassifierFeedbackUseCase]).
     * `null`, если уведомление с таким ключом неизвестно (запись не создаётся) — иначе id и пакет
     * записанного уведомления, которых достаточно вызывающей стороне, чтобы продолжить без
     * повторного похода в БД за тем же уведомлением.
     *
     * [contentMatch] — запасной поиск в окне [DUPLICATE_CONTENT_WINDOW_MS], когда ключ в шторке
     * уже новый, а в строке ещё старый. Групповую сводку и спрятанный системой текст сюда не
     * передают.
     */
    suspend fun recordEventForKey(
        notificationKey: String,
        eventType: NotificationEventType,
        timestamp: Long,
        reasonCode: Int? = null,
        contentMatch: RemovalContentMatch? = null,
    ): RecordedNotificationEvent?

    suspend fun markRead(notificationId: Long)
    suspend fun markRead(notificationIds: List<Long>)

    /** Снимает прочитанность, не трогая приоритет. Нужно, когда постоянный статус заново попадает в «Скрытые». */
    suspend fun markUnread(notificationId: Long)
    suspend fun delete(notificationId: Long)

    /** Восстанавливает ранее удалённую запись с тем же id — используется отменой ("Undo")
     *  удаления в списках. Не переиспользует [upsert]: он ищет совпадение по notificationKey и
     *  может слить восстановленную запись с чем-то другим, здесь нужна точная точечная вставка. */
    suspend fun restore(entity: NotificationEntity)

    /**
     * Полная очистка экрана «Настройки»: удаляет все обработанные уведомления вместе с их
     * признаками/историей событий и сбрасывает персонализацию классификатора (affinity по
     * приложениям, веса) к дефолтным значениям Фазы 2. Не трогает правила из `AppWhitelistRuleRepository` —
     * закреплённые пользователем приоритеты приложений это ручные правила, а не выученное состояние.
     */
    suspend fun clearAllData()

    /**
     * Ретеншн (см. [com.hushbox.app.notification.NotificationRetentionRunner]): удаляет
     * уведомления старше [thresholdMillis] вместе с их признаками/историей событий (каскадно,
     * см. [com.hushbox.app.data.local.NotificationDao.deleteOlderThan]). Возвращает число удалённых строк.
     */
    suspend fun pruneOlderThan(thresholdMillis: Long): Int

    /** Постраничный источник для экрана «Избранное» — см. [com.hushbox.app.data.local.NotificationDao.pagingSourceFavorites]. */
    fun pagingSourceFavorites(packageName: String?, query: String?): PagingSource<Int, NotificationWithFeatures>

    /** Помечает/снимает пометку «избранное» у уведомления (см. [NotificationEntity.isFavorite]). */
    suspend fun setFavorite(id: Long, favorite: Boolean)

    /** Есть ли вообще избранные уведомления — см. [com.hushbox.app.data.local.NotificationDao.observeHasFavorites]. */
    fun observeHasFavorites(): Flow<Boolean>

    /** Откладывает/снимает отложенность уведомления до момента [snoozedUntil] (epoch millis),
     *  `null` снимает отложенность. См. [NotificationEntity.snoozedUntil]. */
    suspend fun setSnoozedUntil(id: Long, snoozedUntil: Long?)

    /** Рейтинговый snooze, который ещё можно вернуть в шторку. */
    suspend fun setRatingSnoozed(id: Long, ratingSnoozed: Boolean)

    /** Синхронизирует снимок [NotificationEntity.classifiedPriority] (если нет ручной коррекции)
     *  и [NotificationEntity.ratingSnoozed] после склейки в [upsert]. */
    suspend fun updateShadeClassification(id: Long, classifiedPriority: Priority?, ratingSnoozed: Boolean)

    suspend fun clearRatingSnoozedByKey(notificationKey: String)

    /** Ключи рейтингового snooze, поставленные до [threshold] (начало текущих суток). */
    suspend fun ratingSnoozedKeysPostedBefore(threshold: Long): List<String>

    /** Ручные коррекции «Важные»: ключ и текст, чтобы после перезапуска не усыплять возвращённое. */
    suspend fun importantCorrectionShadeRows(): List<ImportantCorrectionShadeRow>

    suspend fun findById(id: Long): NotificationEntity?

    /** Самая свежая строка с этим [NotificationEntity.notificationKey], если она есть. */
    suspend fun findLatestByKey(notificationKey: String): NotificationEntity?

    /**
     * Возвращает уже записанный постоянный статус в «Скрытые» непрочитанным.
     * Обновляет ту же строку: следующий пост с тем же ключом не должен заводить вторую.
     */
    suspend fun reopenOngoingAsHidden(id: Long, postedAt: Long)

    /** Текст и время той же строки постоянного статуса, без смены приоритета и isRead. */
    suspend fun refreshOngoingContent(id: Long, title: String?, text: String?, postedAt: Long)

    /** Все ещё отложенные уведомления — см. [com.hushbox.app.data.local.NotificationDao.getAllSnoozed]. */
    suspend fun getAllSnoozed(): List<NotificationEntity>

    /** Помечает уведомление накопленным для показа по завершении тихого режима — см.
     *  [NotificationEntity.queuedForQuietMode]. */
    suspend fun setQueuedForQuietMode(id: Long)

    /** Все накопленные важные уведомления — см. [com.hushbox.app.data.local.NotificationDao.getAllQueuedForQuietMode]. */
    suspend fun getAllQueuedForQuietMode(): List<NotificationEntity>

    /** Снимает флаг накопления у уже показанных уведомлений. */
    suspend fun clearQueuedForQuietMode(ids: List<Long>)
}

@Singleton
class NotificationRepositoryImpl @Inject constructor(
    private val notificationDao: NotificationDao,
    private val notificationEventDao: NotificationEventDao,
    private val notificationFeatureDao: NotificationFeatureDao,
    private val classifierDataRepository: ClassifierDataRepository,
) : NotificationRepository {

    override fun observeAll(): Flow<List<NotificationEntity>> = notificationDao.observeAll()

    override fun observeRecent(windowMs: Long): Flow<List<NotificationWithFeatures>> = notificationDao.observeRecent(windowMs)

    override fun observeToday(): Flow<List<NotificationWithFeatures>> = notificationDao.observeToday()

    override fun observeTopPackageCounts(windowMs: Long, limit: Int): Flow<List<PackageCountRow>> =
        notificationDao.observeTopPackageCounts(windowMs, limit)

    override fun observeHiddenLowCountsByDay(windowMs: Long): Flow<List<DayCountRow>> =
        notificationDao.observeHiddenLowCountsByDay(windowMs)

    override fun observeEarliestPostedAt(windowMs: Long): Flow<Long?> =
        notificationDao.observeEarliestPostedAt(windowMs)

    override fun observePackageCriticalShares(windowMs: Long): Flow<List<PackageCriticalShareRow>> =
        notificationDao.observePackageCriticalShares(windowMs)

    override fun pagingSource(packageName: String?, query: String?, showRuleNotifications: Boolean): PagingSource<Int, NotificationWithFeatures> =
        notificationDao.pagingSource(packageName, query, showRuleNotifications)

    override fun observeHasHistory(showRuleNotifications: Boolean): Flow<Boolean> =
        notificationDao.observeHasHistory(showRuleNotifications)

    override fun observeDistinctPackages(): Flow<List<String>> = notificationDao.observeDistinctPackages()

    override fun pagingSourceFavorites(packageName: String?, query: String?): PagingSource<Int, NotificationWithFeatures> =
        notificationDao.pagingSourceFavorites(packageName, query)

    override suspend fun setFavorite(id: Long, favorite: Boolean) = notificationDao.setFavorite(id, favorite)

    override fun observeHasFavorites(): Flow<Boolean> = notificationDao.observeHasFavorites()

    override suspend fun upsert(entity: NotificationEntity, systemRedactedSensitive: Boolean): Long {
        val id = notificationDao.upsert(entity, systemRedactedSensitive = systemRedactedSensitive)
        // dao.upsert при merge в существующую строку не трогает attachmentPath — только что
        // извлечённый экстрактором файл иначе остаётся без ссылки. Если пришла новая непустая
        // картинка и она отличается от той, что уже в строке (для чистой вставки они совпадают —
        // no-op), переставляем колонку и удаляем вытесненный старый файл тем же путём, что [delete].
        val newPath = entity.attachmentPath
        if (newPath != null) {
            val currentPath = notificationDao.findAttachmentPathById(id)
            if (currentPath != newPath) {
                notificationDao.updateAttachmentPath(id, newPath)
                currentPath?.let { NotificationAttachmentStore.delete(it) }
            }
        }
        return id
    }

    override suspend fun absorbRestoredShade(entity: NotificationEntity): Long {
        val result = notificationDao.absorbRestoredShade(entity)
        result.removedAttachmentPaths.forEach { NotificationAttachmentStore.delete(it) }
        val newPath = entity.attachmentPath
        if (newPath != null) {
            val currentPath = notificationDao.findAttachmentPathById(result.keptId)
            if (currentPath != newPath) {
                notificationDao.updateAttachmentPath(result.keptId, newPath)
                currentPath?.let { NotificationAttachmentStore.delete(it) }
            }
        }
        return result.keptId
    }

    override suspend fun updateAttachmentPathForKey(notificationKey: String, attachmentPath: String): Boolean {
        val id = notificationDao.findIdByKey(notificationKey) ?: return false
        val currentPath = notificationDao.findAttachmentPathById(id)
        if (currentPath != attachmentPath) {
            notificationDao.updateAttachmentPath(id, attachmentPath)
            currentPath?.let { NotificationAttachmentStore.delete(it) }
        }
        return true
    }

    override suspend fun updateScore(notificationId: Long, score: Double?) = notificationDao.updateScore(notificationId, score)

    override suspend fun updateScoreAfter(notificationId: Long, scoreAfter: Double?) = notificationDao.updateScoreAfter(notificationId, scoreAfter)

    override suspend fun updateCorrectedPriority(notificationId: Long, priority: Priority) = notificationDao.updateCorrectedPriority(notificationId, priority)

    override suspend fun clearCorrectedPriority(notificationId: Long, classifiedPriority: Priority) =
        notificationDao.clearCorrectedPriority(notificationId, classifiedPriority)

    override suspend fun recordEventForKey(
        notificationKey: String,
        eventType: NotificationEventType,
        timestamp: Long,
        reasonCode: Int?,
        contentMatch: RemovalContentMatch?,
    ): RecordedNotificationEvent? {
        val row = notificationDao.findIdAndPackageByKey(notificationKey)
            ?: rowForRemovalContent(contentMatch, timestamp)
            ?: return null
        notificationEventDao.insert(
            NotificationEventEntity(
                notificationId = row.id,
                eventType = eventType,
                timestamp = timestamp,
                reasonCode = reasonCode,
            ),
        )
        return RecordedNotificationEvent(row.id, row.packageName)
    }

    /** Ключ в шторке не найден: та же карточка по тексту, если повтор ещё в окне склейки. */
    private suspend fun rowForRemovalContent(
        contentMatch: RemovalContentMatch?,
        removedAt: Long,
    ): NotificationIdPackageRow? {
        if (contentMatch == null || !contentMatch.isUsable()) return null
        val id = notificationDao.findRecentDuplicateByContent(
            contentMatch.packageName,
            contentMatch.title,
            contentMatch.text,
            removedAt - DUPLICATE_CONTENT_WINDOW_MS,
        ) ?: return null
        val stored = notificationDao.findById(id) ?: return null
        return NotificationIdPackageRow(stored.id, stored.packageName)
    }

    override suspend fun markRead(notificationId: Long) = notificationDao.markRead(notificationId)
    override suspend fun markRead(notificationIds: List<Long>) = notificationDao.markRead(notificationIds)
    override suspend fun markUnread(notificationId: Long) = notificationDao.markUnread(notificationId)

    override suspend fun delete(notificationId: Long) {
        // Файл вложения живёт синхронно со строкой — удаляется вместе с ней. "Отменить" (см.
        // NotificationCardActionsUseCase.restore) восстанавливает строку в БД, но не файл: если
        // пользователь отменит удаление, значок вложения у восстановленной карточки просто исчезнет.
        val attachmentPath = notificationDao.findById(notificationId)?.attachmentPath
        notificationDao.delete(notificationId)
        attachmentPath?.let { NotificationAttachmentStore.delete(it) }
    }

    override suspend fun restore(entity: NotificationEntity) {
        notificationDao.insert(entity)
    }

    override suspend fun clearAllData() {
        val attachmentPaths = notificationDao.getAllAttachmentPaths()
        notificationDao.deleteAll()
        notificationFeatureDao.deleteAll()
        notificationEventDao.deleteAll()
        classifierDataRepository.clearAll()
        attachmentPaths.forEach { NotificationAttachmentStore.delete(it) }
    }

    override suspend fun pruneOlderThan(thresholdMillis: Long): Int {
        val attachmentPaths = notificationDao.findAttachmentPathsOlderThan(thresholdMillis)
        val count = notificationDao.deleteOlderThan(thresholdMillis)
        attachmentPaths.forEach { NotificationAttachmentStore.delete(it) }
        return count
    }

    override suspend fun setSnoozedUntil(id: Long, snoozedUntil: Long?) = notificationDao.setSnoozedUntil(id, snoozedUntil)

    override suspend fun setRatingSnoozed(id: Long, ratingSnoozed: Boolean) =
        notificationDao.setRatingSnoozed(id, ratingSnoozed)

    override suspend fun updateShadeClassification(
        id: Long,
        classifiedPriority: Priority?,
        ratingSnoozed: Boolean,
    ) = notificationDao.updateShadeClassification(id, classifiedPriority, ratingSnoozed)

    override suspend fun clearRatingSnoozedByKey(notificationKey: String) =
        notificationDao.clearRatingSnoozedByKey(notificationKey)

    override suspend fun ratingSnoozedKeysPostedBefore(threshold: Long): List<String> =
        notificationDao.ratingSnoozedKeysPostedBefore(threshold)

    override suspend fun importantCorrectionShadeRows(): List<ImportantCorrectionShadeRow> =
        notificationDao.importantCorrectionShadeRows()

    override suspend fun findById(id: Long): NotificationEntity? = notificationDao.findById(id)

    override suspend fun findLatestByKey(notificationKey: String): NotificationEntity? {
        val id = notificationDao.findIdByKey(notificationKey) ?: return null
        return notificationDao.findById(id)
    }

    override suspend fun reopenOngoingAsHidden(id: Long, postedAt: Long) {
        notificationDao.reopenAsUnreadPriority(id, Priority.LOW, postedAt)
    }

    override suspend fun refreshOngoingContent(id: Long, title: String?, text: String?, postedAt: Long) {
        notificationDao.updateContent(id, title, text, postedAt)
    }

    override suspend fun getAllSnoozed(): List<NotificationEntity> = notificationDao.getAllSnoozed()

    override suspend fun setQueuedForQuietMode(id: Long) = notificationDao.setQueuedForQuietMode(id)

    override suspend fun getAllQueuedForQuietMode(): List<NotificationEntity> = notificationDao.getAllQueuedForQuietMode()

    override suspend fun clearQueuedForQuietMode(ids: List<Long>) = notificationDao.clearQueuedForQuietMode(ids)
}
