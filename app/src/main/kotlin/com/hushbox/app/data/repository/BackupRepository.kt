package com.hushbox.app.data.repository

import com.hushbox.app.backup.BackupSnapshot
import com.hushbox.app.backup.BlacklistRuleSnapshot
import com.hushbox.app.backup.SettingsSnapshot
import com.hushbox.app.backup.WeightsPairSnapshot
import com.hushbox.app.backup.WeightsSnapshot
import com.hushbox.app.backup.WhitelistRuleSnapshot
import com.hushbox.app.data.local.AppBlacklistRuleDao
import com.hushbox.app.data.local.AppBlacklistRuleEntity
import com.hushbox.app.data.local.AppWhitelistRuleDao
import com.hushbox.app.data.local.AppWhitelistRuleEntity
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairDao
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Сборка/применение [BackupSnapshot] — используется и автоматическим бэкапом
 * ([com.hushbox.app.backup.BackupSnapshotRunner]), и ручным экспортом/импортом с экрана «Настройки».
 * Зашифрованную БД целиком не переносит — только правила, веса классификатора и часть настроек
 * (см. комментарий в `data_extraction_rules.xml` о том, почему сама БД исключена из Auto Backup).
 */
interface BackupRepository {
    suspend fun buildSnapshot(now: Long): BackupSnapshot
    suspend fun applySnapshot(snapshot: BackupSnapshot)

    /** Нет ни одного пользовательского правила/персонализированной пары весов — сигнал «свежая
     *  установка», по которому [com.hushbox.app.backup.BackupSnapshotRunner] решает восстановиться
     *  из найденного локального снапшота. Синглтон `classifier_weights` в это решение не входит —
     *  он всегда существует с дефолтным значением и не отличает свежую установку от использованной. */
    suspend fun hasAnyUserData(): Boolean
}

@Singleton
class BackupRepositoryImpl @Inject constructor(
    private val appWhitelistRuleDao: AppWhitelistRuleDao,
    private val appBlacklistRuleDao: AppBlacklistRuleDao,
    private val classifierWeightsDao: ClassifierWeightsDao,
    private val classifierWeightsPairDao: ClassifierWeightsPairDao,
    private val retentionStore: RetentionStore,
    private val processingStateStore: ProcessingStateStore,
) : BackupRepository {

    override suspend fun buildSnapshot(now: Long): BackupSnapshot {
        val weights = classifierWeightsDao.get()
        return BackupSnapshot(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            createdAt = now,
            whitelistRules = appWhitelistRuleDao.observeAll().first().map { it.toSnapshot() },
            blacklistRules = appBlacklistRuleDao.observeAll().first().map { it.toSnapshot() },
            classifierWeights = weights?.toSnapshot(),
            classifierWeightsPairs = classifierWeightsPairDao.observeAll().first().map { it.toSnapshot() },
            settings = SettingsSnapshot(
                retentionDays = retentionStore.retentionDays.value,
                processRuleNotifications = processingStateStore.processRuleNotifications.value,
                showReadNotifications = processingStateStore.showReadNotifications.value,
            ),
        )
    }

    override suspend fun applySnapshot(snapshot: BackupSnapshot) {
        // replaceAll, а не построчный upsert: у правил суррогатный autoIncrement id (см.
        // AppWhitelistRuleEntity.id), которого в снапшоте нет, — построчный upsert с id=0 при повторном
        // восстановлении того же бэкапа плодил бы дубликаты вместо идемпотентной замены.
        appWhitelistRuleDao.replaceAll(snapshot.whitelistRules.map { it.toEntity() })
        appBlacklistRuleDao.replaceAll(snapshot.blacklistRules.map { it.toEntity() })
        snapshot.classifierWeights?.let { classifierWeightsDao.upsert(it.toEntity()) }
        snapshot.classifierWeightsPairs.forEach { classifierWeightsPairDao.upsert(it.toEntity()) }
        retentionStore.setRetentionDays(snapshot.settings.retentionDays)
        processingStateStore.setProcessRuleNotifications(snapshot.settings.processRuleNotifications)
        processingStateStore.setShowReadNotifications(snapshot.settings.showReadNotifications)
    }

    override suspend fun hasAnyUserData(): Boolean =
        appWhitelistRuleDao.observeAll().first().isNotEmpty() ||
            appBlacklistRuleDao.observeAll().first().isNotEmpty() ||
            classifierWeightsPairDao.observeAll().first().isNotEmpty()
}

private fun AppWhitelistRuleEntity.toSnapshot() = WhitelistRuleSnapshot(
    packageName = packageName,
    channelId = channelId,
    priority = priority.name,
    enabled = enabled,
    createdAt = createdAt,
    textPattern = textPattern,
)

private fun WhitelistRuleSnapshot.toEntity() = AppWhitelistRuleEntity(
    packageName = packageName,
    channelId = channelId,
    priority = Priority.valueOf(priority),
    enabled = enabled,
    createdAt = createdAt,
    textPattern = textPattern,
)

private fun AppBlacklistRuleEntity.toSnapshot() = BlacklistRuleSnapshot(
    packageName = packageName,
    channelId = channelId,
    enabled = enabled,
    createdAt = createdAt,
    textPattern = textPattern,
)

private fun BlacklistRuleSnapshot.toEntity() = AppBlacklistRuleEntity(
    packageName = packageName,
    channelId = channelId,
    enabled = enabled,
    createdAt = createdAt,
    textPattern = textPattern,
)

private fun ClassifierWeightsEntity.toSnapshot() = WeightsSnapshot(
    wBias = wBias,
    wChannelImportance = wChannelImportance,
    wCategoryPrior = wCategoryPrior,
    wAffinity = wAffinity,
    updatedAt = updatedAt,
)

private fun WeightsSnapshot.toEntity() = ClassifierWeightsEntity(
    wBias = wBias,
    wChannelImportance = wChannelImportance,
    wCategoryPrior = wCategoryPrior,
    wAffinity = wAffinity,
    updatedAt = updatedAt,
)

private fun ClassifierWeightsPairEntity.toSnapshot() = WeightsPairSnapshot(
    packageName = packageName,
    channelId = channelId,
    wBias = wBias,
    wChannelImportance = wChannelImportance,
    wCategoryPrior = wCategoryPrior,
    wAffinity = wAffinity,
    updateCount = updateCount,
    updatedAt = updatedAt,
)

private fun WeightsPairSnapshot.toEntity() = ClassifierWeightsPairEntity(
    packageName = packageName,
    channelId = channelId,
    wBias = wBias,
    wChannelImportance = wChannelImportance,
    wCategoryPrior = wCategoryPrior,
    wAffinity = wAffinity,
    updateCount = updateCount,
    updatedAt = updatedAt,
)
