package com.hushbox.app.data.repository

import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.BackupSnapshot
import com.hushbox.app.backup.BlacklistRuleSnapshot
import com.hushbox.app.backup.SettingsSnapshot
import com.hushbox.app.backup.WeightsPairSnapshot
import com.hushbox.app.backup.WeightsSnapshot
import com.hushbox.app.backup.WhitelistRuleSnapshot
import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.ClassifierWeightsDao
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairDao
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.RuleKind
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
    private val appRuleDao: AppRuleDao,
    private val classifierWeightsDao: ClassifierWeightsDao,
    private val classifierWeightsPairDao: ClassifierWeightsPairDao,
    private val retentionStore: RetentionStore,
    private val processingStateStore: ProcessingStateStore,
    private val backupSettingsStore: BackupSettingsStore,
) : BackupRepository {

    override suspend fun buildSnapshot(now: Long): BackupSnapshot {
        val weights = classifierWeightsDao.get()
        return BackupSnapshot(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            createdAt = now,
            whitelistRules = appRuleDao.observeAll(RuleKind.WHITELIST).first().map { it.toWhitelistSnapshot() },
            blacklistRules = appRuleDao.observeAll(RuleKind.BLACKLIST).first().map { it.toBlacklistSnapshot() },
            classifierWeights = weights?.toSnapshot(),
            classifierWeightsPairs = classifierWeightsPairDao.observeAll().first().map { it.toSnapshot() },
            settings = SettingsSnapshot(
                retentionDays = retentionStore.retentionDays.value,
                processRuleNotifications = processingStateStore.processRuleNotifications.value,
                showReadNotifications = processingStateStore.showReadNotifications.value,
                appLanguage = processingStateStore.appLanguage.value.takeIf {
                    processingStateStore.hasExplicitAppLanguage()
                },
                processingEnabled = processingStateStore.enabled.value,
                autostartEnabled = processingStateStore.autostartEnabled.value,
                backupIntervalHours = backupSettingsStore.intervalHours.value,
            ),
        )
    }

    override suspend fun applySnapshot(snapshot: BackupSnapshot) {
        // replaceAll, а не построчный upsert: у правил суррогатный autoIncrement id (см.
        // AppRuleEntity.id), которого в снапшоте нет, — построчный upsert с id=0 при повторном
        // восстановлении того же бэкапа плодил бы дубликаты вместо идемпотентной замены.
        appRuleDao.replaceAll(RuleKind.WHITELIST, snapshot.whitelistRules.map { it.toEntity() })
        appRuleDao.replaceAll(RuleKind.BLACKLIST, snapshot.blacklistRules.map { it.toEntity() })
        snapshot.classifierWeights?.let { classifierWeightsDao.upsert(it.toEntity()) }
        snapshot.classifierWeightsPairs.forEach { classifierWeightsPairDao.upsert(it.toEntity()) }
        retentionStore.setRetentionDays(snapshot.settings.retentionDays)
        processingStateStore.setProcessRuleNotifications(snapshot.settings.processRuleNotifications)
        processingStateStore.setShowReadNotifications(snapshot.settings.showReadNotifications)
        snapshot.settings.appLanguage?.let { processingStateStore.setAppLanguage(it) }
        processingStateStore.setEnabled(snapshot.settings.processingEnabled)
        processingStateStore.setAutostartEnabled(snapshot.settings.autostartEnabled)
        backupSettingsStore.setIntervalHours(snapshot.settings.backupIntervalHours)
    }

    override suspend fun hasAnyUserData(): Boolean =
        appRuleDao.observeAll(RuleKind.WHITELIST).first().isNotEmpty() ||
            appRuleDao.observeAll(RuleKind.BLACKLIST).first().isNotEmpty() ||
            classifierWeightsPairDao.observeAll().first().isNotEmpty()
}

private fun AppRuleEntity.toWhitelistSnapshot() = WhitelistRuleSnapshot(
    packageName = packageName,
    channelId = channelId,
    priority = priority.name,
    enabled = enabled,
    createdAt = createdAt,
    textPattern = textPattern,
)

private fun WhitelistRuleSnapshot.toEntity() = AppRuleEntity(
    kind = RuleKind.WHITELIST,
    packageName = packageName,
    channelId = channelId,
    priority = Priority.valueOf(priority),
    enabled = enabled,
    createdAt = createdAt,
    textPattern = textPattern,
)

private fun AppRuleEntity.toBlacklistSnapshot() = BlacklistRuleSnapshot(
    packageName = packageName,
    channelId = channelId,
    enabled = enabled,
    createdAt = createdAt,
    textPattern = textPattern,
)

private fun BlacklistRuleSnapshot.toEntity() = AppRuleEntity(
    kind = RuleKind.BLACKLIST,
    packageName = packageName,
    channelId = channelId,
    priority = Priority.IMPORTANT,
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
