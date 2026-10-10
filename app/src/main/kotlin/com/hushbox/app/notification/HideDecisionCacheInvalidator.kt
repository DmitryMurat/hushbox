package com.hushbox.app.notification

import com.hushbox.app.data.local.AppRuleEntity
import com.hushbox.app.data.local.CriticalPackageEntity
import com.hushbox.app.data.repository.CriticalPackageRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Единая точка сброса [HideDecisionCache]: полный clear всегда сопровождается повторным
 * прогревом unconditional blacklist ([UnconditionalBlacklistHideSeeder]), чтобы peek-HIDE
 * не пропадал после смены правил / тихого режима / весов.
 */
@Singleton
class HideDecisionCacheInvalidator @Inject constructor(
    private val cache: HideDecisionCache,
    private val seeder: UnconditionalBlacklistHideSeeder,
) {

    fun invalidateAll() {
        cache.invalidateAll()
        seeder.reseed()
    }

    fun invalidateFor(packageName: String, channelId: String?) {
        cache.invalidateFor(packageName, channelId)
        seeder.reseedAfterInvalidateFor(packageName, channelId)
    }

    /** Blacklist-правила изменились: обновить снимок сидера, сбросить кэш, прогреть заново. */
    fun onBlacklistRulesChanged(rules: List<AppRuleEntity>) {
        seeder.replaceSnapshot(rules)
        invalidateAll()
    }

    /**
     * Первая загрузка blacklist в память без сброса чужих ключей — только снимок + seed.
     * Кэш на холодном старте обычно пуст.
     */
    fun warmBlacklistSnapshot(rules: List<AppRuleEntity>) {
        seeder.replaceSnapshot(rules)
        seeder.reseed()
    }

    companion object {
        /**
         * Unit-тесты без Hilt: SMS-фильтр выключен ([cachedLookup] всегда null).
         * [criticalPackageRepository] можно подставить, если тест проверяет пропуск SMS.
         */
        fun forTests(
            cache: HideDecisionCache,
            criticalPackageRepository: CriticalPackageRepository = NoOpCriticalPackageRepository,
        ): HideDecisionCacheInvalidator =
            HideDecisionCacheInvalidator(
                cache,
                UnconditionalBlacklistHideSeeder(cache, criticalPackageRepository),
            )
    }
}

/** Заглушка critical-пакетов для [HideDecisionCacheInvalidator.forTests]. */
internal object NoOpCriticalPackageRepository : CriticalPackageRepository {
    override suspend fun lookup(packageName: String?) = null
    override fun cachedLookup(packageName: String?) = null
    override fun isCacheReady() = true
    override suspend fun ensureCacheLoaded() = Unit
    override suspend fun isCriticalPackage(packageName: String?) = false
    override suspend fun isClockPackage(packageName: String?) = false
    override suspend fun isEmergencyPackage(packageName: String?) = false
    override fun observeCriticalPackages(): Flow<List<CriticalPackageEntity>> = flowOf(emptyList())
}
