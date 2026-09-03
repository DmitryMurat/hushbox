package com.hushbox.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.ContentAffinityEntity
import com.hushbox.app.data.repository.ClassifierDataRepository
import com.hushbox.app.notification.AffinitySmoothing
import com.hushbox.app.notification.NotificationClassifier
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

/** Снимок глобальной модели и уже отфильтрованных связок.
 *  Сортировка по отображаемому имени и скрытие удалённых приложений — в UI
 *  ([DebugWeightsPane]), где есть доступ к [AppIconCache]/PackageManager. */
data class DebugWeightsSnapshot(
    val global: ClassifierWeightsEntity,
    val pairs: List<DebugWeightPairRow>,
    val availablePackages: List<String>,
)

/** Одна связка пакет+канал: channel affinity, pair-веса и промоутнутые шаблоны. */
data class DebugWeightPairRow(
    val packageName: String,
    val channelId: String,
    val affinity: AppAffinityEntity?,
    val pairWeights: ClassifierWeightsPairEntity?,
    val templates: List<DebugWeightTemplateRow>,
    val channelConfidence: Double,
    val effectiveChannelConfidence: Double,
    val pairConfidence: Double,
    val updatedAt: Long,
)

data class DebugWeightTemplateRow(
    val entity: ContentAffinityEntity,
    val confidence: Double,
)

/**
 * Живой инспектор весов персонализации для debug-сборки: общие веса, pair-модель,
 * channel affinity и шаблоны. Не пишет в БД — только [ClassifierDataRepository.observe*].
 */
@HiltViewModel
class DebugWeightsViewModel @Inject constructor(
    classifierDataRepository: ClassifierDataRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val selectedPackage = MutableStateFlow<String?>(null)

    val queryText: StateFlow<String> = query
    val selectedPackageName: StateFlow<String?> = selectedPackage

    val snapshot: StateFlow<LoadState<DebugWeightsSnapshot>> = combine(
        classifierDataRepository.observeWeights(),
        classifierDataRepository.observeAffinities(),
        classifierDataRepository.observePairWeights(),
        classifierDataRepository.observeContentAffinities(),
    ) { weights, affinities, pairWeights, content ->
        JoinedWeights(weights, joinRows(affinities, pairWeights, content))
    }
        .combine(query) { joined, q -> joined to q }
        .combine(selectedPackage) { (joined, q), pkg ->
            DebugWeightsSnapshot(
                global = joined.global,
                pairs = filter(joined.rows, q, pkg),
                availablePackages = joined.rows.map { it.packageName }.distinct().sorted(),
            )
        }
        .stateInLoadable(viewModelScope)

    fun setQuery(value: String) {
        query.value = value
    }

    fun setSelectedPackage(value: String?) {
        selectedPackage.value = value
    }

    private data class JoinedWeights(
        val global: ClassifierWeightsEntity,
        val rows: List<DebugWeightPairRow>,
    )

    companion object {
        fun pairConfidence(updateCount: Int): Double =
            (updateCount.toDouble() / NotificationClassifier.PAIR_CONFIDENCE_UPDATE_COUNT_THRESHOLD)
                .coerceIn(0.0, 1.0)

        fun clipboardKey(packageName: String, channelId: String, templateId: String? = null): String =
            if (templateId.isNullOrEmpty()) {
                "$packageName / $channelId"
            } else {
                "$packageName / $channelId / $templateId"
            }

        fun joinRows(
            affinities: List<AppAffinityEntity>,
            pairWeights: List<ClassifierWeightsPairEntity>,
            content: List<ContentAffinityEntity>,
        ): List<DebugWeightPairRow> {
            val affinityByKey = affinities.associateBy { it.packageName to it.channelId }
            val pairByKey = pairWeights.associateBy { it.packageName to it.channelId }
            val templatesByKey = content.groupBy { it.packageName to it.channelId }
            val keys = affinityByKey.keys + pairByKey.keys + templatesByKey.keys
            return keys.map { key ->
                val (packageName, channelId) = key
                val affinity = affinityByKey[key]
                val pair = pairByKey[key]
                val templateRows = templatesByKey[key].orEmpty()
                    .sortedWith(compareByDescending<ContentAffinityEntity> { it.updatedAt }.thenBy { it.templateId })
                    .map { entity ->
                        DebugWeightTemplateRow(
                            entity = entity,
                            confidence = AffinitySmoothing.confidence(
                                entity.opens,
                                entity.dismissals,
                                AffinitySmoothing.TEMPLATE_CONFIDENCE_HALF_LIFE_EVENTS,
                            ),
                        )
                    }
                val opens = affinity?.opens ?: 0.0
                val dismissals = affinity?.dismissals ?: 0.0
                val updatedAt = maxOf(
                    affinity?.updatedAt ?: 0L,
                    pair?.updatedAt ?: 0L,
                    templateRows.maxOfOrNull { it.entity.updatedAt } ?: 0L,
                )
                DebugWeightPairRow(
                    packageName = packageName,
                    channelId = channelId,
                    affinity = affinity,
                    pairWeights = pair,
                    templates = templateRows,
                    channelConfidence = AffinitySmoothing.confidence(opens, dismissals),
                    effectiveChannelConfidence = AffinitySmoothing.effectiveChannelConfidence(opens, dismissals),
                    pairConfidence = pairConfidence(pair?.updateCount ?: 0),
                    updatedAt = updatedAt,
                )
            }
        }

        fun filter(
            rows: List<DebugWeightPairRow>,
            query: String,
            packageName: String?,
        ): List<DebugWeightPairRow> {
            val needle = query.trim()
            return rows.mapNotNull { row ->
                if (packageName != null && row.packageName != packageName) return@mapNotNull null
                if (needle.isEmpty()) return@mapNotNull row
                val headerMatches = headerMatches(row, needle)
                val matchingTemplates = row.templates.filter { templateMatches(it, needle) }
                when {
                    headerMatches -> row
                    matchingTemplates.isNotEmpty() -> row.copy(templates = matchingTemplates)
                    else -> null
                }
            }
        }

        private fun headerMatches(row: DebugWeightPairRow, needle: String): Boolean =
            row.packageName.contains(needle, ignoreCase = true) ||
                row.channelId.contains(needle, ignoreCase = true)

        private fun templateMatches(row: DebugWeightTemplateRow, needle: String): Boolean =
            row.entity.preview.contains(needle, ignoreCase = true) ||
                row.entity.templateId.contains(needle, ignoreCase = true)
    }
}
