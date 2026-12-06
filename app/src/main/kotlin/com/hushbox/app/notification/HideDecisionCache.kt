package com.hushbox.app.notification

import com.hushbox.app.data.local.AppRuleEntity
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Кэшированный ответ для пакета(+канала(+шаблона)).
 * [HIDE] — снять сразу (чёрный список, тихий режим). [SNOOZE] — усыпить рейтинговое «Скрытые».
 */
enum class CachedHideDecision { HIDE, SNOOZE, SHOW }

/**
 * Быстрый кэш hide-решений на пути [HushboxNotificationListenerService.onNotificationPosted].
 * Ключ — package + channel + optional templateId. Правила и тихий режим сбрасывают кэш
 * целиком; affinity/pair-веса — только затронутую пару ([invalidateFor]).
 *
 * Ключ с [AppRuleEntity.ALL_CHANNELS_ID] (`""`) — прогрев unconditional blacklist на весь пакет
 * ([UnconditionalBlacklistHideSeeder]); peek смотрит его через [getForPeekHide].
 *
 * HIDE без template зеркалится в [HideDecisionSnapshotMirror] для peek после kill до SQLCipher.
 */
@Singleton
class HideDecisionCache @Inject constructor(
    private val snapshotMirror: HideDecisionSnapshotMirror,
) {

    /** Юнит-тесты без Hilt / без дискового снимка. */
    constructor() : this(NoOpHideDecisionSnapshotMirror)

    private val cache = ConcurrentHashMap<String, CachedHideDecision>()

    fun get(
        packageName: String,
        channelId: String?,
        templateId: String? = null,
    ): CachedHideDecision? = cache[key(packageName, channelId, templateId)]

    /**
     * Lookup для binder-peek: сначала точный канал; если пусто — HIDE на «все каналы» пакета.
     * Явный SHOW по каналу fallback не перекрывает.
     */
    fun getForPeekHide(packageName: String, channelId: String?): CachedHideDecision? {
        get(packageName, channelId)?.let { return it }
        val allChannels = get(packageName, AppRuleEntity.ALL_CHANNELS_ID)
        return if (allChannels == CachedHideDecision.HIDE || allChannels == CachedHideDecision.SNOOZE) {
            allChannels
        } else {
            null
        }
    }

    fun put(
        packageName: String,
        channelId: String?,
        decision: CachedHideDecision,
        templateId: String? = null,
    ) {
        cache[key(packageName, channelId, templateId)] = decision
        snapshotMirror.mirrorPut(packageName, channelId, decision, templateId)
    }

    /** Восстановление со снимка — без обратной записи в prefs. */
    fun putLocal(
        packageName: String,
        channelId: String?,
        decision: CachedHideDecision,
        templateId: String? = null,
    ) {
        cache[key(packageName, channelId, templateId)] = decision
    }

    fun invalidateAll() {
        cache.clear()
        snapshotMirror.mirrorInvalidateAll()
    }

    /**
     * Сбрасывает решения только этой пары пакет+канал (включая ключи с templateId).
     * Обучение affinity/pair-весов не должно гасить peek-HIDE у остальных приложений.
     */
    fun invalidateFor(packageName: String, channelId: String?) {
        val prefix = key(packageName, channelId, templateId = null)
        cache.keys.removeIf { it.startsWith(prefix) }
        snapshotMirror.mirrorInvalidateFor(packageName, channelId)
    }

    companion object {
        fun key(packageName: String, channelId: String?, templateId: String? = null): String =
            buildString {
                append(packageName)
                append('\u0000')
                append(channelId.orEmpty())
                append('\u0000')
                append(templateId.orEmpty())
            }
    }
}
