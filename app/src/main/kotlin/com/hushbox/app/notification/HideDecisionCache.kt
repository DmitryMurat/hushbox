package com.hushbox.app.notification

import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Кэшированный ответ «скрывать ли» для пакета(+канала(+шаблона)). */
enum class CachedHideDecision { HIDE, SHOW }

/**
 * Быстрый кэш hide-решений на пути [HushboxNotificationListenerService.onNotificationPosted].
 * Ключ — package + channel + optional templateId. Инвалидируется при смене правил, тихого
 * режима и персонализации классификатора.
 */
@Singleton
class HideDecisionCache @Inject constructor() {

    private val cache = ConcurrentHashMap<String, CachedHideDecision>()

    fun get(
        packageName: String,
        channelId: String?,
        templateId: String? = null,
    ): CachedHideDecision? = cache[key(packageName, channelId, templateId)]

    fun put(
        packageName: String,
        channelId: String?,
        decision: CachedHideDecision,
        templateId: String? = null,
    ) {
        cache[key(packageName, channelId, templateId)] = decision
    }

    fun invalidateAll() {
        cache.clear()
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
