package com.hushbox.app.backup

/**
 * Снимок пользовательских данных для резервного копирования — правила, веса классификатора и
 * настройки, но не зашифрованная БД целиком (см. [BackupSnapshotSerializer] и причину исключения
 * `hushbox.db` из Android Auto Backup в `data_extraction_rules.xml`). [schemaVersion] — на случай,
 * если формат снапшота придётся менять несовместимо; текущие читатели/писатели работают только
 * с [CURRENT_SCHEMA_VERSION].
 */
data class BackupSnapshot(
    val schemaVersion: Int,
    val createdAt: Long,
    val whitelistRules: List<WhitelistRuleSnapshot>,
    val blacklistRules: List<BlacklistRuleSnapshot>,
    val classifierWeights: WeightsSnapshot?,
    val classifierWeightsPairs: List<WeightsPairSnapshot>,
    val settings: SettingsSnapshot,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/** Зеркало [com.hushbox.app.data.local.AppRuleEntity] с `kind == RuleKind.WHITELIST` (таблица `app_rules`). */
data class WhitelistRuleSnapshot(
    val packageName: String,
    val channelId: String,
    val priority: String,
    val enabled: Boolean,
    val createdAt: Long,
    val textPattern: String?,
)

/** Зеркало [com.hushbox.app.data.local.AppRuleEntity] с `kind == RuleKind.BLACKLIST`. */
data class BlacklistRuleSnapshot(
    val packageName: String,
    val channelId: String,
    val enabled: Boolean,
    val createdAt: Long,
    val textPattern: String?,
)

/** Зеркало singleton-таблицы [com.hushbox.app.data.local.ClassifierWeightsEntity]. */
data class WeightsSnapshot(
    val wBias: Double,
    val wChannelImportance: Double,
    val wCategoryPrior: Double,
    val wAffinity: Double,
    val updatedAt: Long,
)

/** Зеркало [com.hushbox.app.data.local.ClassifierWeightsPairEntity]. */
data class WeightsPairSnapshot(
    val packageName: String,
    val channelId: String,
    val wBias: Double,
    val wChannelImportance: Double,
    val wCategoryPrior: Double,
    val wAffinity: Double,
    val updateCount: Int,
    val updatedAt: Long,
)

/** Подмножество [com.hushbox.app.notification.RetentionStore]/[com.hushbox.app.notification.ProcessingStateStore],
 *  которое имеет смысл переносить между установками — без языка и разовых UI-флагов (онбординг и т.п.). */
data class SettingsSnapshot(
    val retentionDays: Int,
    val processRuleNotifications: Boolean,
    val showReadNotifications: Boolean,
)
