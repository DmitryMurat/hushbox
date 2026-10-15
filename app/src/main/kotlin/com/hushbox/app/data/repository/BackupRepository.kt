package com.hushbox.app.data.repository

import android.content.Context
import android.util.Base64
import androidx.room.withTransaction
import com.hushbox.app.backup.AppAffinitySnapshot
import com.hushbox.app.backup.BackupSettingsStore
import com.hushbox.app.backup.BackupSnapshot
import com.hushbox.app.backup.BlacklistRuleSnapshot
import com.hushbox.app.backup.ContentAffinitySnapshot
import com.hushbox.app.backup.FavoriteNotificationSnapshot
import com.hushbox.app.backup.SenderAffinitySnapshot
import com.hushbox.app.backup.SettingsSnapshot
import com.hushbox.app.backup.WeightsPairSnapshot
import com.hushbox.app.backup.WeightsSnapshot
import com.hushbox.app.backup.WhitelistRuleSnapshot
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.AppDatabase
import com.hushbox.app.data.local.AppRuleDao
import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.ContentAffinityEntity
import com.hushbox.app.data.local.SenderAffinityEntity
import com.hushbox.app.data.local.NotificationDao
import com.hushbox.app.data.local.NotificationEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.notification.NotificationAttachmentStore
import com.hushbox.app.notification.Priority
import com.hushbox.app.notification.ProcessingStateStore
import com.hushbox.app.notification.RetentionStore
import com.hushbox.app.widget.WidgetAppearance
import com.hushbox.app.widget.WidgetAppearanceStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Сборка/применение [BackupSnapshot] — используется и автоматическим бэкапом
 * ([com.hushbox.app.backup.BackupSnapshotRunner]), и ручным экспортом/импортом с экрана «Настройки».
 * Зашифрованную БД целиком не переносит — только правила, веса классификатора, накопленную
 * affinity (канал, отправитель SMS, шаблон) и часть настроек (см. комментарий в
 * `data_extraction_rules.xml` о том, почему сама БД исключена из Auto Backup).
 */
interface BackupRepository {
    suspend fun buildSnapshot(now: Long): BackupSnapshot
    suspend fun applySnapshot(snapshot: BackupSnapshot)

    /** Нет ни одного пользовательского правила, pair-весов или накопленной affinity — сигнал
     *  «свежая установка», по которому [com.hushbox.app.backup.BackupSnapshotRunner] решает
     *  восстановиться из найденного локального снапшота. Синглтон `classifier_weights` в это
     *  решение не входит — он всегда существует с дефолтным значением и не отличает свежую
     *  установку от использованной. Affinity входит: иначе установка только с выученными
     *  opens/dismissals (типичный SMS без правил и pair-весов) на каждом старте снова
     *  считалась бы пустой и затирала обучение старым снапшотом. */
    suspend fun hasAnyUserData(): Boolean
}

@Singleton
class BackupRepositoryImpl @Inject constructor(
    private val appRuleDao: AppRuleDao,
    private val notificationDao: NotificationDao,
    private val database: AppDatabase,
    private val retentionStore: RetentionStore,
    private val processingStateStore: ProcessingStateStore,
    private val backupSettingsStore: BackupSettingsStore,
    private val widgetAppearanceStore: WidgetAppearanceStore,
    private val appWhitelistRuleRepository: AppWhitelistRuleRepository,
    private val appBlacklistRuleRepository: AppBlacklistRuleRepository,
    private val classifierDataRepository: ClassifierDataRepository,
    @ApplicationContext private val context: Context,
) : BackupRepository {

    override suspend fun buildSnapshot(now: Long): BackupSnapshot {
        // Веса — через ClassifierDataRepository (in-memory кэш), а не сырой DAO: после restore
        // в том же процессе классификатор уже читает из кэша, и повторный export должен совпасть.
        val weights = classifierDataRepository.getRawWeights()
        return BackupSnapshot(
            schemaVersion = BackupSnapshot.CURRENT_SCHEMA_VERSION,
            createdAt = now,
            whitelistRules = appRuleDao.observeAll(RuleKind.WHITELIST).first().map { it.toWhitelistSnapshot() },
            blacklistRules = appRuleDao.observeAll(RuleKind.BLACKLIST).first().map { it.toBlacklistSnapshot() },
            classifierWeights = weights?.toSnapshot(),
            classifierWeightsPairs = classifierDataRepository.observePairWeights().first().map { it.toSnapshot() },
            settings = SettingsSnapshot(
                retentionDays = retentionStore.retentionDays.value,
                processRuleNotifications = processingStateStore.processRuleNotifications.value,
                smsProcessingEnabled = processingStateStore.smsProcessingEnabled.value,
                appLanguage = processingStateStore.appLanguage.value.takeIf {
                    processingStateStore.hasExplicitAppLanguage()
                },
                processingEnabled = processingStateStore.enabled.value,
                autostartEnabled = processingStateStore.autostartEnabled.value,
                backupIntervalHours = backupSettingsStore.intervalHours.value,
                widgetFontFamily = widgetAppearanceStore.appearance.value.fontFamily,
                widgetFontColorArgb = widgetAppearanceStore.appearance.value.fontColorArgb,
                widgetIconColorArgb = widgetAppearanceStore.appearance.value.iconColorArgb,
                widgetBackgroundColorArgb = widgetAppearanceStore.appearance.value.backgroundColorArgb,
                widgetTransparencyPercent = widgetAppearanceStore.appearance.value.transparencyPercent,
            ),
            favorites = notificationDao.getAllFavorites().map { it.toFavoriteSnapshot() },
            contentAffinities = classifierDataRepository.observeContentAffinities().first().map { it.toSnapshot() },
            appAffinities = classifierDataRepository.observeAffinities().first().map { it.toSnapshot() },
            senderAffinities = classifierDataRepository.observeSenderAffinities().first().map { it.toSnapshot() },
        )
    }

    override suspend fun applySnapshot(snapshot: BackupSnapshot) {
        // Все Room-мутации — одной транзакцией: если восстановление упадёт на середине (например,
        // на N-м из M избранных), в БД не должно остаться частично применённого снапшота. Настройки
        // в SharedPreferences (retentionStore и т.д.) намеренно вне транзакции — они пишутся только
        // после успешного применения Room-части, каждая через собственный атомарный commit.
        database.withTransaction {
            // replaceAllRules, а не построчный upsertRule: у правил суррогатный autoIncrement id
            // (см. AppRuleEntity.id), которого в снапшоте нет, — построчный upsert с id=0 при
            // повторном восстановлении того же бэкапа плодил бы дубликаты вместо идемпотентной замены.
            appWhitelistRuleRepository.replaceAllRules(snapshot.whitelistRules.map { it.toEntity() })
            appBlacklistRuleRepository.replaceAllRules(snapshot.blacklistRules.map { it.toEntity() })
            snapshot.classifierWeights?.let { classifierDataRepository.saveWeights(it.toEntity()) }
            // Как replaceAllRules: сначала очищаем все пары, иначе восстановление более старого
            // бэкапа оставляло бы лишние персонализированные веса от более нового прогона.
            classifierDataRepository.clearPairWeights()
            snapshot.classifierWeightsPairs.forEach { classifierDataRepository.savePairWeights(it.toEntity()) }
            classifierDataRepository.clearContentAffinities()
            snapshot.contentAffinities.forEach { classifierDataRepository.saveContentAffinity(it.toEntity()) }
            classifierDataRepository.clearAppAffinities()
            snapshot.appAffinities.forEach { classifierDataRepository.saveAffinity(it.toEntity()) }
            classifierDataRepository.clearSenderAffinities()
            snapshot.senderAffinities.forEach { classifierDataRepository.saveSenderAffinity(it.toEntity()) }
            snapshot.favorites.forEach { applyFavorite(it) }
        }
        retentionStore.setRetentionDays(snapshot.settings.retentionDays)
        processingStateStore.setProcessRuleNotifications(snapshot.settings.processRuleNotifications)
        processingStateStore.setSmsProcessingEnabled(snapshot.settings.smsProcessingEnabled)
        snapshot.settings.appLanguage?.let { processingStateStore.setAppLanguage(it) }
        processingStateStore.setEnabled(snapshot.settings.processingEnabled)
        processingStateStore.setAutostartEnabled(snapshot.settings.autostartEnabled)
        backupSettingsStore.setIntervalHours(snapshot.settings.backupIntervalHours)
        widgetAppearanceStore.replace(
            WidgetAppearance(
                fontFamily = snapshot.settings.widgetFontFamily,
                fontColorArgb = snapshot.settings.widgetFontColorArgb,
                iconColorArgb = snapshot.settings.widgetIconColorArgb,
                backgroundColorArgb = snapshot.settings.widgetBackgroundColorArgb,
                transparencyPercent = snapshot.settings.widgetTransparencyPercent,
            ),
        )
    }

    // Точечный upsert по (notificationKey, postedAt), а не общий NotificationDao.upsert: тот
    // ищет совпадение только по notificationKey и на другом содержимом создал бы новую строку
    // без isFavorite = true либо слил бы её с чужим не-избранным уведомлением того же чата.
    private suspend fun applyFavorite(favorite: FavoriteNotificationSnapshot) {
        val attachmentPath = favorite.attachmentBase64?.let { base64 ->
            NotificationAttachmentStore.write(context, favorite.notificationKey, Base64.decode(base64, Base64.NO_WRAP))
        }
        val existingId = notificationDao.findIdByKeyAndPostedAt(favorite.notificationKey, favorite.postedAt)
        if (existingId != null) {
            notificationDao.setFavorite(existingId, true)
            return
        }
        notificationDao.insert(
            NotificationEntity(
                notificationKey = favorite.notificationKey,
                packageName = favorite.packageName,
                title = favorite.title,
                text = favorite.text,
                postedAt = favorite.postedAt,
                correctedPriority = favorite.correctedPriority?.let { Priority.valueOf(it) },
                isFavorite = true,
                attachmentPath = attachmentPath,
            ),
        )
    }

    override suspend fun hasAnyUserData(): Boolean =
        appRuleDao.observeAll(RuleKind.WHITELIST).first().isNotEmpty() ||
            appRuleDao.observeAll(RuleKind.BLACKLIST).first().isNotEmpty() ||
            classifierDataRepository.observePairWeights().first().isNotEmpty() ||
            classifierDataRepository.observeAffinities().first().isNotEmpty() ||
            classifierDataRepository.observeSenderAffinities().first().isNotEmpty() ||
            classifierDataRepository.observeContentAffinities().first().isNotEmpty()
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

private fun NotificationEntity.toFavoriteSnapshot() = FavoriteNotificationSnapshot(
    notificationKey = notificationKey,
    packageName = packageName,
    title = title,
    text = text,
    postedAt = postedAt,
    correctedPriority = correctedPriority?.name,
    attachmentBase64 = attachmentPath
        ?.let { path -> runCatching { File(path).readBytes() }.getOrNull() }
        ?.let { bytes -> Base64.encodeToString(bytes, Base64.NO_WRAP) },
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

private fun AppAffinityEntity.toSnapshot() = AppAffinitySnapshot(
    packageName = packageName,
    channelId = channelId,
    opens = opens,
    dismissals = dismissals,
    score = score,
    updatedAt = updatedAt,
)

private fun AppAffinitySnapshot.toEntity() = AppAffinityEntity(
    packageName = packageName,
    channelId = channelId,
    opens = opens,
    dismissals = dismissals,
    score = score,
    updatedAt = updatedAt,
)

private fun SenderAffinityEntity.toSnapshot() = SenderAffinitySnapshot(
    packageName = packageName,
    channelId = channelId,
    senderId = senderId,
    opens = opens,
    dismissals = dismissals,
    score = score,
    updatedAt = updatedAt,
)

private fun SenderAffinitySnapshot.toEntity() = SenderAffinityEntity(
    packageName = packageName,
    channelId = channelId,
    senderId = senderId,
    opens = opens,
    dismissals = dismissals,
    score = score,
    updatedAt = updatedAt,
)

private fun ContentAffinityEntity.toSnapshot() = ContentAffinitySnapshot(
    packageName = packageName,
    channelId = channelId,
    templateId = templateId,
    preview = preview,
    opens = opens,
    dismissals = dismissals,
    score = score,
    updatedAt = updatedAt,
)

private fun ContentAffinitySnapshot.toEntity() = ContentAffinityEntity(
    packageName = packageName,
    channelId = channelId,
    templateId = templateId,
    preview = preview,
    opens = opens,
    dismissals = dismissals,
    score = score,
    updatedAt = updatedAt,
)
