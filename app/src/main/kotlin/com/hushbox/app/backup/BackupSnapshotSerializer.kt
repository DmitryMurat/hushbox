package com.hushbox.app.backup

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.hushbox.app.notification.Priority
import com.hushbox.app.widget.DEFAULT_WIDGET_BACKGROUND_ARGB
import com.hushbox.app.widget.DEFAULT_WIDGET_TRANSPARENCY_PERCENT
import com.hushbox.app.widget.WidgetFont
import org.json.JSONArray
import org.json.JSONObject

/** [BackupSnapshotSerializer.fromJson] выбрасывает её вместо `JSONException`/`IllegalArgumentException`
 *  из `org.json`/`Priority.valueOf` — единый тип для всего, что вызывающий код (импорт с экрана
 *  «Настройки», авто-восстановление после переустановки) должен трактовать как «файл повреждён или
 *  не бэкап Hushbox», а не падать необработанным исключением. */
class BackupValidationException(message: String) : Exception(message)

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
        put("contentAffinities", JSONArray(snapshot.contentAffinities.map { it.toJson() }))
        put("appAffinities", JSONArray(snapshot.appAffinities.map { it.toJson() }))
        put("senderAffinities", JSONArray(snapshot.senderAffinities.map { it.toJson() }))
    }.toString()

    /** @throws BackupValidationException если JSON слишком большой, версия схемы новее известной,
     *  или содержимое (enum-значения, число записей, диапазоны) не проходит проверку — снапшот в
     *  этом случае не строится вообще, чтобы вызывающий код ([BackupRepository.applySnapshot] и
     *  т.д.) никогда не увидел частично валидный объект. */
    fun fromJson(json: String): BackupSnapshot {
        val byteSize = json.toByteArray(Charsets.UTF_8).size
        if (byteSize > BackupSnapshot.MAX_JSON_BYTES) {
            throw BackupValidationException("Snapshot JSON is too large: $byteSize bytes")
        }
        val root = JSONObject(json)
        val schemaVersion = root.getInt("schemaVersion")
        if (schemaVersion > BackupSnapshot.CURRENT_SCHEMA_VERSION) {
            throw BackupValidationException("Unsupported schema version: $schemaVersion")
        }
        val whitelistRules = root.getJSONArray("whitelistRules").requireSizeAtMost().map { it.toWhitelistRuleSnapshot() }
        val blacklistRules = root.getJSONArray("blacklistRules").requireSizeAtMost().map { it.toBlacklistRuleSnapshot() }
        val classifierWeightsPairs = root.getJSONArray("classifierWeightsPairs").requireSizeAtMost().map { it.toWeightsPairSnapshot() }
        // Поле появилось после schemaVersion=1 — старые бэкапы без него восстанавливаются
        // без избранных уведомлений, а не падают.
        val favorites = root.optJSONArray("favorites")?.requireSizeAtMost()?.map { it.toFavoriteNotificationSnapshot() } ?: emptyList()
        val contentAffinities = root.optJSONArray("contentAffinities")?.requireSizeAtMost()?.map { it.toContentAffinitySnapshot() } ?: emptyList()
        // Поля появились после schemaVersion=1 — старые бэкапы без них восстанавливаются
        // с пустой affinity канала и отправителя, а не падают.
        val appAffinities = root.optJSONArray("appAffinities")?.requireSizeAtMost()?.map { it.toAppAffinitySnapshot() } ?: emptyList()
        val senderAffinities = root.optJSONArray("senderAffinities")?.requireSizeAtMost()?.map { it.toSenderAffinitySnapshot() } ?: emptyList()
        val settings = root.getJSONObject("settings").toSettingsSnapshot()
        if (settings.retentionDays !in BackupSnapshot.RETENTION_DAYS_RANGE) {
            throw BackupValidationException("retentionDays out of range: ${settings.retentionDays}")
        }
        if (settings.backupIntervalHours !in BackupSnapshot.BACKUP_INTERVAL_HOURS_RANGE) {
            throw BackupValidationException("backupIntervalHours out of range: ${settings.backupIntervalHours}")
        }
        if (settings.widgetTransparencyPercent !in 0..100) {
            throw BackupValidationException("widgetTransparencyPercent out of range: ${settings.widgetTransparencyPercent}")
        }
        if (WidgetFont.entries.none { it.family == settings.widgetFontFamily }) {
            throw BackupValidationException("widgetFontFamily unknown: ${settings.widgetFontFamily}")
        }
        return BackupSnapshot(
            schemaVersion = schemaVersion,
            createdAt = root.getLong("createdAt"),
            whitelistRules = whitelistRules,
            blacklistRules = blacklistRules,
            classifierWeights = root.optJSONObject("classifierWeights")?.toWeightsSnapshot(),
            classifierWeightsPairs = classifierWeightsPairs,
            settings = settings,
            favorites = favorites,
            contentAffinities = contentAffinities,
            appAffinities = appAffinities,
            senderAffinities = senderAffinities,
        )
    }

    private fun JSONArray.requireSizeAtMost(): JSONArray {
        if (length() > BackupSnapshot.MAX_LIST_SIZE) {
            throw BackupValidationException("Snapshot list too large: ${length()} entries")
        }
        return this
    }

    /** Проверяет, что [value] — имя одной из констант [Priority], а не любую строку из JSON: без
     *  этого некорректное значение долетало бы до `Priority.valueOf` уже внутри
     *  [com.hushbox.app.data.repository.BackupRepository.applySnapshot], после того как часть
     *  других таблиц транзакции уже могла быть подготовлена. */
    private fun requirePriorityName(value: String): String {
        if (Priority.entries.none { it.name == value }) {
            throw BackupValidationException("Unknown priority: $value")
        }
        return value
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
        priority = requirePriorityName(getString("priority")),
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
        put("smsProcessingEnabled", smsProcessingEnabled)
        put("appLanguage", appLanguage ?: JSONObject.NULL)
        put("processingEnabled", processingEnabled)
        put("autostartEnabled", autostartEnabled)
        put("backupIntervalHours", backupIntervalHours)
        put("widgetFontFamily", widgetFontFamily)
        put("widgetFontColorArgb", widgetFontColorArgb)
        put("widgetIconColorArgb", widgetIconColorArgb)
        put("widgetBackgroundColorArgb", widgetBackgroundColorArgb)
        put("widgetTransparencyPercent", widgetTransparencyPercent)
    }

    // Поля appLanguage/processingEnabled/autostartEnabled/backupIntervalHours/smsProcessingEnabled
    // и настройки виджета появились после schemaVersion=1 — читаются через opt-варианты с
    // дефолтами, чтобы старые файлы бэкапа без этих ключей продолжали восстанавливаться.
    // Удалённые настройки (например, showReadNotifications) намеренно не читаются — легаси-ключи
    // в JSON просто игнорируются.
    private fun JSONObject.toSettingsSnapshot() = SettingsSnapshot(
        retentionDays = getInt("retentionDays"),
        processRuleNotifications = getBoolean("processRuleNotifications"),
        smsProcessingEnabled = optBoolean("smsProcessingEnabled", true),
        appLanguage = optNullableStringOrMissing("appLanguage"),
        processingEnabled = optBoolean("processingEnabled", true),
        autostartEnabled = optBoolean("autostartEnabled", true),
        backupIntervalHours = optInt("backupIntervalHours", DEFAULT_BACKUP_INTERVAL_HOURS),
        widgetFontFamily = optString("widgetFontFamily", WidgetFont.SANS.family),
        widgetFontColorArgb = optInt("widgetFontColorArgb", Color.White.toArgb()),
        widgetIconColorArgb = optInt("widgetIconColorArgb", Color.White.toArgb()),
        widgetBackgroundColorArgb = optInt("widgetBackgroundColorArgb", DEFAULT_WIDGET_BACKGROUND_ARGB),
        widgetTransparencyPercent = optInt("widgetTransparencyPercent", DEFAULT_WIDGET_TRANSPARENCY_PERCENT),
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
        correctedPriority = optNullableString("correctedPriority")?.let { requirePriorityName(it) },
        attachmentBase64 = optNullableString("attachmentBase64"),
    )

    private fun AppAffinitySnapshot.toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("channelId", channelId)
        put("opens", opens)
        put("dismissals", dismissals)
        put("score", score)
        put("updatedAt", updatedAt)
    }

    private fun JSONObject.toAppAffinitySnapshot() = AppAffinitySnapshot(
        packageName = getString("packageName"),
        channelId = getString("channelId"),
        opens = getDouble("opens"),
        dismissals = getDouble("dismissals"),
        score = getDouble("score"),
        updatedAt = getLong("updatedAt"),
    )

    private fun SenderAffinitySnapshot.toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("channelId", channelId)
        put("senderId", senderId)
        put("opens", opens)
        put("dismissals", dismissals)
        put("score", score)
        put("updatedAt", updatedAt)
    }

    private fun JSONObject.toSenderAffinitySnapshot() = SenderAffinitySnapshot(
        packageName = getString("packageName"),
        channelId = getString("channelId"),
        senderId = getString("senderId"),
        opens = getDouble("opens"),
        dismissals = getDouble("dismissals"),
        score = getDouble("score"),
        updatedAt = getLong("updatedAt"),
    )

    private fun ContentAffinitySnapshot.toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("channelId", channelId)
        put("templateId", templateId)
        put("preview", preview)
        put("opens", opens)
        put("dismissals", dismissals)
        put("score", score)
        put("updatedAt", updatedAt)
    }

    private fun JSONObject.toContentAffinitySnapshot() = ContentAffinitySnapshot(
        packageName = getString("packageName"),
        channelId = getString("channelId"),
        templateId = getString("templateId"),
        preview = getString("preview"),
        opens = getDouble("opens"),
        dismissals = getDouble("dismissals"),
        score = getDouble("score"),
        updatedAt = getLong("updatedAt"),
    )

    private fun JSONObject.optNullableString(key: String): String? = if (isNull(key)) null else getString(key)

    private fun JSONObject.optNullableStringOrMissing(key: String): String? =
        if (!has(key) || isNull(key)) null else getString(key)

    private inline fun <T> JSONArray.map(transform: (JSONObject) -> T): List<T> =
        (0 until length()).map { transform(getJSONObject(it)) }
}
