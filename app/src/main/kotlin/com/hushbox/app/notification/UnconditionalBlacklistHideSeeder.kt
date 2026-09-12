package com.hushbox.app.notification

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.RuleKind
import com.hushbox.app.data.repository.CriticalPackageRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Прогрев [HideDecisionCache] HIDE-ключами из unconditional blacklist (без textPattern),
 * чтобы binder-peek мог снять уведомление до первого hide через корутину.
 *
 * Снимок правил обновляется при refresh blacklist-репозитория; [reseed] вызывается после
 * любого полного [HideDecisionCache.invalidateAll] через [HideDecisionCacheInvalidator].
 */
@Singleton
class UnconditionalBlacklistHideSeeder @Inject constructor(
    private val hideDecisionCache: HideDecisionCache,
    private val criticalPackageRepository: CriticalPackageRepository,
) {

    @Volatile
    private var snapshot: List<SeedEntry> = emptyList()

    fun replaceSnapshot(rules: List<AppRuleEntity>) {
        snapshot = extractSeedableBlacklistEntries(rules).map { (pkg, channelId) ->
            SeedEntry(pkg, channelId)
        }
    }

    /** Кладёт HIDE по текущему снимку (SMS по [CriticalPackageRepository.cachedLookup] пропускаем). */
    fun reseed() {
        for (entry in snapshot) {
            if (criticalPackageRepository.cachedLookup(entry.packageName) == CriticalAppType.SMS) continue
            hideDecisionCache.put(entry.packageName, entry.channelId, CachedHideDecision.HIDE)
        }
    }

    /**
     * После точечного [HideDecisionCache.invalidateFor] — вернуть HIDE, если unconditional
     * blacklist всё ещё покрывает эту пару (иначе affinity-обучение «съест» peek до следующего
     * полного reseed).
     */
    fun reseedAfterInvalidateFor(packageName: String, channelId: String?) {
        val effectiveChannel = channelId ?: AppRuleEntity.ALL_CHANNELS_ID
        if (criticalPackageRepository.cachedLookup(packageName) == CriticalAppType.SMS) return
        var seededAll = false
        var seededExact = false
        for (entry in snapshot) {
            if (entry.packageName != packageName) continue
            when {
                entry.channelId == AppRuleEntity.ALL_CHANNELS_ID -> {
                    if (!seededAll) {
                        hideDecisionCache.put(
                            packageName,
                            AppRuleEntity.ALL_CHANNELS_ID,
                            CachedHideDecision.HIDE,
                        )
                        seededAll = true
                    }
                }
                entry.channelId == effectiveChannel -> {
                    if (!seededExact) {
                        hideDecisionCache.put(packageName, effectiveChannel, CachedHideDecision.HIDE)
                        seededExact = true
                    }
                }
            }
        }
    }

    private data class SeedEntry(val packageName: String, val channelId: String)
}

/** Включённые unconditional blacklist → пары package + channelId для прогрева кэша. */
internal fun extractSeedableBlacklistEntries(rules: List<AppRuleEntity>): List<Pair<String, String>> =
    rules.mapNotNull { rule ->
        if (rule.kind != RuleKind.BLACKLIST) return@mapNotNull null
        if (!rule.enabled) return@mapNotNull null
        if (!rule.textPattern.isNullOrBlank()) return@mapNotNull null
        rule.packageName to rule.channelId
    }
