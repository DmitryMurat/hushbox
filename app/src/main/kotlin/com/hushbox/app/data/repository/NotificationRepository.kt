package com.hushbox.app.data.repository

import androidx.paging.PagingSource
import com.hushbox.app.data.local.AppAffinityDao
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairDao
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.NotificationEventDao
import com.hushbox.app.data.local.NotificationEventEntity
import com.hushbox.app.data.local.NotificationEventType
import com.hushbox.app.data.local.NotificationFeatureDao
import com.hushbox.app.data.local.NotificationWithFeatures
import com.hushbox.app.notification.ClassifierFeedbackUseCase
import com.hushbox.app.notification.NotificationAttachmentStore
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * CRUD-ядро над уведомлениями: список, пейджинг, чтение, удаление, избранное. Прочие доменные
 * области, которые раньше жили здесь же, вынесены в отдельные репозитории — см.
 * [com.hushbox.app.data.repository.NotificationEventRepository] (журнал событий),
 * [com.hushbox.app.data.repository.ClassifierDataRepository] (признаки/affinity/веса классификатора),
 * [com.hushbox.app.notification.ClassifierFeedbackUseCase] (обучение на пользовательской реакции),
 * [com.hushbox.app.data.repository.AppWhitelistRuleRepository] (правила приоритета по пакету(+каналу),
 * включая закреплённый пользователем приоритет — см. [AppRuleEntity][com.hushbox.app.data.local.AppRuleEntity])
 * и [com.hushbox.app.data.repository.CriticalPackageRepository] (жёсткий CRITICAL-оверрайд по пакету).
 */
interface NotificationRepository {
    fun observeAll(): Flow<List<NotificationEntity>>

    /** Скользящее окно `[now - windowMs, now]` — см. [com.hushbox.app.data.local.NotificationDao.observeRecent]. */
    fun observeRecent(windowMs: Long): Flow<List<NotificationEntity>>

    /** Текущие календарные сутки по локальной таймзоне — см. [com.hushbox.app.data.local.NotificationDao.observeToday]. */
    fun observeToday(): Flow<List<NotificationEntity>>

    /** Постраничный источник для «Истории оповещений» — см. [com.hushbox.app.data.local.NotificationDao.pagingSource]. */
    fun pagingSource(packageName: String?, query: String?, showRuleNotifications: Boolean): PagingSource<Int, NotificationWithFeatures>

    /** Есть ли вообще уведомления в истории — см. [com.hushbox.app.data.local.NotificationDao.observeHasHistory]. */
    fun observeHasHistory(showRuleNotifications: Boolean): Flow<Boolean>
    fun observeDistinctPackages(): Flow<List<String>>

    suspend fun upsert(entity: NotificationEntity): Long

    /** Сохраняет вес классификатора на момент постановки уведомления (см. [NotificationEntity.score]). */
    suspend fun updateScore(notificationId: Long, score: Double?)

    /** Записывает событие по системному ключу уведомления; не создаёт запись, если она неизвестна.
     *  Обучение классификатора на open/dismiss — см. [ClassifierFeedbackUseCase.applyForEvent]. */
    suspend fun recordEventForKey(notificationKey: String, eventType: NotificationEventType, timestamp: Long, reasonCode: Int? = null)

    suspend fun markRead(notificationId: Long)
    suspend fun markRead(notificationIds: List<Long>)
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

    suspend fun findById(id: Long): NotificationEntity?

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
    private val appAffinityDao: AppAffinityDao,
    private val classifierWeightsDao: ClassifierWeightsDao,
    private val classifierWeightsPairDao: ClassifierWeightsPairDao,
    private val classifierFeedback: ClassifierFeedbackUseCase,
) : NotificationRepository {

    override fun observeAll(): Flow<List<NotificationEntity>> = notificationDao.observeAll()

    override fun observeRecent(windowMs: Long): Flow<List<NotificationEntity>> = notificationDao.observeRecent(windowMs)

    override fun observeToday(): Flow<List<NotificationEntity>> = notificationDao.observeToday()

    override fun pagingSource(packageName: String?, query: String?, showRuleNotifications: Boolean): PagingSource<Int, NotificationWithFeatures> =
        notificationDao.pagingSource(packageName, query, showRuleNotifications)

    override fun observeHasHistory(showRuleNotifications: Boolean): Flow<Boolean> =
        notificationDao.observeHasHistory(showRuleNotifications)

    override fun observeDistinctPackages(): Flow<List<String>> = notificationDao.observeDistinctPackages()

    override fun pagingSourceFavorites(packageName: String?, query: String?): PagingSource<Int, NotificationWithFeatures> =
        notificationDao.pagingSourceFavorites(packageName, query)

    override suspend fun setFavorite(id: Long, favorite: Boolean) = notificationDao.setFavorite(id, favorite)

    override fun observeHasFavorites(): Flow<Boolean> = notificationDao.observeHasFavorites()

    override suspend fun upsert(entity: NotificationEntity): Long = notificationDao.upsert(entity)

    override suspend fun updateScore(notificationId: Long, score: Double?) = notificationDao.updateScore(notificationId, score)

    override suspend fun recordEventForKey(notificationKey: String, eventType: NotificationEventType, timestamp: Long, reasonCode: Int?) {
        val notificationId = notificationDao.findIdByKey(notificationKey) ?: return
        notificationEventDao.insert(
            NotificationEventEntity(
                notificationId = notificationId,
                eventType = eventType,
                timestamp = timestamp,
                reasonCode = reasonCode,
            ),
        )

        val packageName = notificationDao.findPackageNameByKey(notificationKey) ?: return
        val features = notificationFeatureDao.findFor(notificationId)
        classifierFeedback.applyForEvent(notificationId, packageName, features, eventType, timestamp)
    }

    override suspend fun markRead(notificationId: Long) = notificationDao.markRead(notificationId)
    override suspend fun markRead(notificationIds: List<Long>) = notificationDao.markRead(notificationIds)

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
        appAffinityDao.deleteAll()
        classifierWeightsDao.upsert(ClassifierWeightsEntity.DEFAULT)
        classifierWeightsPairDao.deleteAll()
        attachmentPaths.forEach { NotificationAttachmentStore.delete(it) }
    }

    override suspend fun pruneOlderThan(thresholdMillis: Long): Int {
        val attachmentPaths = notificationDao.findAttachmentPathsOlderThan(thresholdMillis)
        val count = notificationDao.deleteOlderThan(thresholdMillis)
        attachmentPaths.forEach { NotificationAttachmentStore.delete(it) }
        return count
    }

    override suspend fun setSnoozedUntil(id: Long, snoozedUntil: Long?) = notificationDao.setSnoozedUntil(id, snoozedUntil)

    override suspend fun findById(id: Long): NotificationEntity? = notificationDao.findById(id)

    override suspend fun getAllSnoozed(): List<NotificationEntity> = notificationDao.getAllSnoozed()

    override suspend fun setQueuedForQuietMode(id: Long) = notificationDao.setQueuedForQuietMode(id)

    override suspend fun getAllQueuedForQuietMode(): List<NotificationEntity> = notificationDao.getAllQueuedForQuietMode()

    override suspend fun clearQueuedForQuietMode(ids: List<Long>) = notificationDao.clearQueuedForQuietMode(ids)
}
