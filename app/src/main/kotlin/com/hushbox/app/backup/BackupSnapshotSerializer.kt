package com.hushbox.app.backup

import org.json.JSONArray
import org.json.JSONObject

/**
 * (Де)сериализация [BackupSnapshot] в JSON — `org.json` (входит в Android SDK), отдельная
 * зависимость на Gson/Moshi/kotlinx.serialization не нужна ради фиксированной плоской схемы.
 */
object BackupSnapshotSerializer {

    fun toJson(snapshot: BackupSnapshot): String = JSONObject().apply {
        put("schemaVersion", snapshot.schemaVersion)
        put("createdAt", snapshot.createdAt)
        put("whitelistRules", JSONArray(snapshot.whitelistRules.map { it.toJson() }))
        put("blacklistRules", JSONArray(snapshot.blacklistRules.map { it.toJson() }))
        put("classifierWeights", snapshot.classifierWeights?.toJson() ?: JSONObject.NULL)
        put("classifierWeightsPairs", JSONArray(snapshot.classifierWeightsPairs.map { it.toJson() }))
        put("settings", snapshot.settings.toJson())
        put("favorites", JSONArray(snapshot.favorites.map { it.toJson() }))
    }.toString()

    fun fromJson(json: String): BackupSnapshot {
        val root = JSONObject(json)
        return BackupSnapshot(
            schemaVersion = root.getInt("schemaVersion"),
            createdAt = root.getLong("createdAt"),
            whitelistRules = root.getJSONArray("whitelistRules").map { it.toWhitelistRuleSnapshot() },
            blacklistRules = root.getJSONArray("blacklistRules").map { it.toBlacklistRuleSnapshot() },
            classifierWeights = root.optJSONObject("classifierWeights")?.toWeightsSnapshot(),
            classifierWeightsPairs = root.getJSONArray("classifierWeightsPairs").map { it.toWeightsPairSnapshot() },
            settings = root.getJSONObject("settings").toSettingsSnapshot(),
            // Поле появилось после schemaVersion=1 — старые бэкапы без него восстанавливаются
            // без избранных уведомлений, а не падают.
            favorites = root.optJSONArray("favorites")?.map { it.toFavoriteNotificationSnapshot() } ?: emptyList(),
        )
    }

    private fun WhitelistRuleSnapshot.toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("channelId", channelId)
        put("priority", priority)
        put("enabled", enabled)
        put("createdAt", createdAt)
        put("textPattern", textPattern ?: JSONObject.NULL)
    }

    private fun JSONObject.toWhitelistRuleSnapshot() = WhitelistRuleSnapshot(
        packageName = getString("packageName"),
        channelId = getString("channelId"),
        priority = getString("priority"),
        enabled = getBoolean("enabled"),
        createdAt = getLong("createdAt"),
        textPattern = optNullableString("textPattern"),
    )

    private fun BlacklistRuleSnapshot.toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("channelId", channelId)
        put("enabled", enabled)
        put("createdAt", createdAt)
        put("textPattern", textPattern ?: JSONObject.NULL)
    }

    private fun JSONObject.toBlacklistRuleSnapshot() = BlacklistRuleSnapshot(
        packageName = getString("packageName"),
        channelId = getString("channelId"),
        enabled = getBoolean("enabled"),
        createdAt = getLong("createdAt"),
        textPattern = optNullableString("textPattern"),
    )

    private fun WeightsSnapshot.toJson(): JSONObject = JSONObject().apply {
        put("wBias", wBias)
        put("wChannelImportance", wChannelImportance)
        put("wCategoryPrior", wCategoryPrior)
        put("wAffinity", wAffinity)
        put("updatedAt", updatedAt)
    }

    private fun JSONObject.toWeightsSnapshot() = WeightsSnapshot(
        wBias = getDouble("wBias"),
        wChannelImportance = getDouble("wChannelImportance"),
        wCategoryPrior = getDouble("wCategoryPrior"),
        wAffinity = getDouble("wAffinity"),
        updatedAt = getLong("updatedAt"),
    )

    private fun WeightsPairSnapshot.toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("channelId", channelId)
        put("wBias", wBias)
        put("wChannelImportance", wChannelImportance)
        put("wCategoryPrior", wCategoryPrior)
        put("wAffinity", wAffinity)
        put("updateCount", updateCount)
        put("updatedAt", updatedAt)
    }

    private fun JSONObject.toWeightsPairSnapshot() = WeightsPairSnapshot(
        packageName = getString("packageName"),
        channelId = getString("channelId"),
        wBias = getDouble("wBias"),
        wChannelImportance = getDouble("wChannelImportance"),
        wCategoryPrior = getDouble("wCategoryPrior"),
        wAffinity = getDouble("wAffinity"),
        updateCount = getInt("updateCount"),
        updatedAt = getLong("updatedAt"),
    )

    private fun SettingsSnapshot.toJson(): JSONObject = JSONObject().apply {
        put("retentionDays", retentionDays)
        put("processRuleNotifications", processRuleNotifications)
        put("showReadNotifications", showReadNotifications)
        put("appLanguage", appLanguage ?: JSONObject.NULL)
        put("processingEnabled", processingEnabled)
        put("autostartEnabled", autostartEnabled)
        put("backupIntervalHours", backupIntervalHours)
    }

    // Поля appLanguage/processingEnabled/autostartEnabled/backupIntervalHours появились после
    // schemaVersion=1 — читаются через opt-варианты с дефолтами, чтобы старые файлы бэкапа без
    // этих ключей продолжали восстанавливаться.
    private fun JSONObject.toSettingsSnapshot() = SettingsSnapshot(
        retentionDays = getInt("retentionDays"),
        processRuleNotifications = getBoolean("processRuleNotifications"),
        showReadNotifications = getBoolean("showReadNotifications"),
        appLanguage = optNullableStringOrMissing("appLanguage"),
        processingEnabled = optBoolean("processingEnabled", true),
        autostartEnabled = optBoolean("autostartEnabled", false),
        backupIntervalHours = optInt("backupIntervalHours", DEFAULT_BACKUP_INTERVAL_HOURS),
    )

    private fun FavoriteNotificationSnapshot.toJson(): JSONObject = JSONObject().apply {
        put("notificationKey", notificationKey)
        put("packageName", packageName)
        put("title", title ?: JSONObject.NULL)
        put("text", text ?: JSONObject.NULL)
        put("postedAt", postedAt)
        put("correctedPriority", correctedPriority ?: JSONObject.NULL)
        put("attachmentBase64", attachmentBase64 ?: JSONObject.NULL)
    }

    private fun JSONObject.toFavoriteNotificationSnapshot() = FavoriteNotificationSnapshot(
        notificationKey = getString("notificationKey"),
        packageName = getString("packageName"),
        title = optNullableString("title"),
        text = optNullableString("text"),
        postedAt = getLong("postedAt"),
        correctedPriority = optNullableString("correctedPriority"),
        attachmentBase64 = optNullableString("attachmentBase64"),
    )

    private fun JSONObject.optNullableString(key: String): String? = if (isNull(key)) null else getString(key)

    private fun JSONObject.optNullableStringOrMissing(key: String): String? =
        if (!has(key) || isNull(key)) null else getString(key)

    private inline fun <T> JSONArray.map(transform: (JSONObject) -> T): List<T> =
        (0 until length()).map { transform(getJSONObject(it)) }
}
