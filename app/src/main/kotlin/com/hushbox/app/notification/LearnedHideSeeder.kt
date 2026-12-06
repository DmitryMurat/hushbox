package com.hushbox.app.notification

import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.data.repository.CriticalPackageRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/**
 * Прогрев [HideDecisionCache] HIDE для пар package+channel, где affinity уже достаточно
 * уверенно тянет классификатор в LOW даже при максимальном modelScore (без текста/template).
 *
 * Вызывается после открытия Room и прогрева critical-пакетов — до [storageReady], чтобы
 * первый пост после kill снимался binder-peek’ом.
 */
@Singleton
class LearnedHideSeeder @Inject constructor(
    private val hideDecisionCache: HideDecisionCache,
    private val classifierDataRepository: ClassifierDataRepository,
    private val criticalPackageRepository: CriticalPackageRepository,
) {

    suspend fun seedFromAffinity() {
        val rows = classifierDataRepository.observeAffinities().first()
        seedAffinityRows(rows, hideDecisionCache, criticalPackageRepository)
    }
}

/**
 * Без template: score = posterior * c + model * (1 - c).
 * Сидим HIDE только если при model=1.0 скор всё равно строго ниже порога LOW.
 */
internal fun shouldSeedHideFromAffinity(opens: Double, dismissals: Double): Boolean {
    val posterior = AffinitySmoothing.smoothedScore(opens, dismissals)
    val channelConf = AffinitySmoothing.effectiveChannelConfidence(opens, dismissals)
    val scoreIfModelMax = posterior * channelConf + (1.0 - channelConf)
    return scoreIfModelMax < NotificationClassifier.LOW_SCORE_THRESHOLD
}

internal fun seedAffinityRows(
    rows: List<AppAffinityEntity>,
    hideDecisionCache: HideDecisionCache,
    criticalPackageRepository: CriticalPackageRepository,
) {
    for (row in rows) {
        if (!shouldSeedHideFromAffinity(row.opens, row.dismissals)) continue
        // Любой seed critical/SMS/emergency/clock — не peek-HIDE (как у blacklist seeder для SMS).
        if (criticalPackageRepository.cachedLookup(row.packageName) != null) continue
        hideDecisionCache.put(row.packageName, row.channelId, CachedHideDecision.SNOOZE)
    }
}
