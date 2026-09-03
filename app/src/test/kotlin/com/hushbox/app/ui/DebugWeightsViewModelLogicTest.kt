package com.hushbox.app.ui

import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.ContentAffinityEntity
import com.hushbox.app.notification.NotificationClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Join / фильтр / сорт инспектора весов ([DebugWeightsViewModel]) — без БД и Robolectric,
 * чистыми функциями companion object.
 */
class DebugWeightsViewModelLogicTest {

    private fun affinity(
        pkg: String,
        channel: String,
        opens: Double = 1.0,
        dismissals: Double = 1.0,
        score: Double = opens / (opens + dismissals),
        updatedAt: Long = 100L,
    ) = AppAffinityEntity(pkg, channel, opens, dismissals, score, updatedAt)

    private fun pair(
        pkg: String,
        channel: String,
        updateCount: Int = 0,
        updatedAt: Long = 100L,
    ) = ClassifierWeightsPairEntity(
        packageName = pkg,
        channelId = channel,
        wBias = -1.0,
        wChannelImportance = 2.0,
        wCategoryPrior = 1.0,
        wAffinity = 0.0,
        updateCount = updateCount,
        updatedAt = updatedAt,
    )

    private fun template(
        pkg: String,
        channel: String,
        templateId: String,
        preview: String,
        updatedAt: Long = 100L,
    ) = ContentAffinityEntity(
        packageName = pkg,
        channelId = channel,
        templateId = templateId,
        preview = preview,
        opens = 2.0,
        dismissals = 0.0,
        score = 1.0,
        updatedAt = updatedAt,
    )

    @Test
    fun `joinRows unions keys from affinity pair and content tables`() {
        val rows = DebugWeightsViewModel.joinRows(
            affinities = listOf(affinity("com.a", "ch1")),
            pairWeights = listOf(pair("com.b", "ch2", updateCount = 3)),
            content = listOf(template("com.c", "ch3", "t1", "Sale")),
        )

        assertEquals(3, rows.size)
        assertEquals(setOf("com.a", "com.b", "com.c"), rows.map { it.packageName }.toSet())
    }

    @Test
    fun `joinRows nests templates under matching pair and sorts them by updatedAt`() {
        val rows = DebugWeightsViewModel.joinRows(
            affinities = listOf(affinity("com.a", "promo")),
            pairWeights = emptyList(),
            content = listOf(
                template("com.a", "promo", "old", "Old", updatedAt = 10L),
                template("com.a", "promo", "new", "New", updatedAt = 50L),
            ),
        )

        assertEquals(1, rows.size)
        assertEquals(listOf("new", "old"), rows.single().templates.map { it.entity.templateId })
    }

    @Test
    fun `joinRows uses max updatedAt across affinity pair and templates`() {
        val rows = DebugWeightsViewModel.joinRows(
            affinities = listOf(affinity("com.a", "ch", updatedAt = 10L)),
            pairWeights = listOf(pair("com.a", "ch", updatedAt = 40L)),
            content = listOf(template("com.a", "ch", "t", "x", updatedAt = 30L)),
        )

        assertEquals(40L, rows.single().updatedAt)
    }

    @Test
    fun `joinRows computes pairConfidence from updateCount threshold`() {
        val rows = DebugWeightsViewModel.joinRows(
            affinities = emptyList(),
            pairWeights = listOf(
                pair("com.a", "ch", updateCount = 0),
                pair("com.b", "ch", updateCount = 3),
                pair("com.c", "ch", updateCount = NotificationClassifier.PAIR_CONFIDENCE_UPDATE_COUNT_THRESHOLD),
                pair("com.d", "ch", updateCount = 100),
            ),
            content = emptyList(),
        )
        val byPkg = rows.associateBy { it.packageName }

        assertEquals(0.0, byPkg.getValue("com.a").pairConfidence, 1e-9)
        assertEquals(3.0 / 15.0, byPkg.getValue("com.b").pairConfidence, 1e-9)
        assertEquals(1.0, byPkg.getValue("com.c").pairConfidence, 1e-9)
        assertEquals(1.0, byPkg.getValue("com.d").pairConfidence, 1e-9)
    }

    @Test
    fun `filter by package keeps only matching rows`() {
        val rows = DebugWeightsViewModel.joinRows(
            affinities = listOf(affinity("com.a", "ch"), affinity("com.b", "ch")),
            pairWeights = emptyList(),
            content = emptyList(),
        )

        val filtered = DebugWeightsViewModel.filterAndSort(
            rows,
            query = "",
            packageName = "com.b",
            sort = DebugWeightsSort.PACKAGE,
        )

        assertEquals(listOf("com.b"), filtered.map { it.packageName })
    }

    @Test
    fun `query matches package channel or template and narrows templates when only template matches`() {
        val rows = DebugWeightsViewModel.joinRows(
            affinities = listOf(affinity("com.shop", "promo"), affinity("com.mail", "inbox")),
            pairWeights = emptyList(),
            content = listOf(
                template("com.shop", "promo", "sale-id", "Big SALE today"),
                template("com.shop", "promo", "other", "Hello"),
            ),
        )

        val byChannel = DebugWeightsViewModel.filterAndSort(
            rows,
            query = "promo",
            packageName = null,
            sort = DebugWeightsSort.PACKAGE,
        )
        assertEquals(1, byChannel.size)
        assertEquals(2, byChannel.single().templates.size)

        val byPreview = DebugWeightsViewModel.filterAndSort(
            rows,
            query = "sale",
            packageName = null,
            sort = DebugWeightsSort.PACKAGE,
        )
        assertEquals(1, byPreview.size)
        assertEquals(listOf("sale-id"), byPreview.single().templates.map { it.entity.templateId })
    }

    @Test
    fun `sort by recent updateCount affinity strength and package`() {
        val rows = DebugWeightsViewModel.joinRows(
            affinities = listOf(
                affinity("com.z", "a", opens = 9.0, dismissals = 1.0, score = 0.9, updatedAt = 10L),
                affinity("com.a", "b", opens = 1.0, dismissals = 1.0, score = 0.5, updatedAt = 50L),
            ),
            pairWeights = listOf(
                pair("com.z", "a", updateCount = 10, updatedAt = 10L),
                pair("com.a", "b", updateCount = 1, updatedAt = 50L),
            ),
            content = emptyList(),
        )

        assertEquals(
            listOf("com.a", "com.z"),
            DebugWeightsViewModel.filterAndSort(rows, "", null, DebugWeightsSort.RECENT).map { it.packageName },
        )
        assertEquals(
            listOf("com.z", "com.a"),
            DebugWeightsViewModel.filterAndSort(rows, "", null, DebugWeightsSort.AFFINITY_STRENGTH).map { it.packageName },
        )
        assertEquals(
            listOf("com.z", "com.a"),
            DebugWeightsViewModel.filterAndSort(rows, "", null, DebugWeightsSort.UPDATE_COUNT).map { it.packageName },
        )
        assertEquals(
            listOf("com.a", "com.z"),
            DebugWeightsViewModel.filterAndSort(rows, "", null, DebugWeightsSort.PACKAGE).map { it.packageName },
        )
    }

    @Test
    fun `affinity strength puts rows without affinity last`() {
        val rows = DebugWeightsViewModel.joinRows(
            affinities = listOf(affinity("com.has", "ch", score = 0.8, opens = 4.0, dismissals = 1.0)),
            pairWeights = listOf(pair("com.none", "ch", updateCount = 2)),
            content = emptyList(),
        )

        val ordered = DebugWeightsViewModel.filterAndSort(rows, "", null, DebugWeightsSort.AFFINITY_STRENGTH)
        assertEquals(listOf("com.has", "com.none"), ordered.map { it.packageName })
    }

    @Test
    fun `clipboardKey formats pair and template`() {
        assertEquals("com.a / ch", DebugWeightsViewModel.clipboardKey("com.a", "ch"))
        assertEquals("com.a / ch / tid", DebugWeightsViewModel.clipboardKey("com.a", "ch", "tid"))
    }

    @Test
    fun `pairConfidence clamps to unit interval`() {
        assertEquals(0.0, DebugWeightsViewModel.pairConfidence(0), 1e-9)
        assertTrue(DebugWeightsViewModel.pairConfidence(7) in 0.0..1.0)
        assertEquals(1.0, DebugWeightsViewModel.pairConfidence(15), 1e-9)
        assertEquals(1.0, DebugWeightsViewModel.pairConfidence(99), 1e-9)
    }
}
