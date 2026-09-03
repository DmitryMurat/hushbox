package com.hushbox.app.ui

import androidx.lifecycle.viewModelScope
import com.hushbox.app.data.local.AppAffinityEntity
import com.hushbox.app.data.local.ClassifierWeightsEntity
import com.hushbox.app.data.local.ClassifierWeightsPairEntity
import com.hushbox.app.data.local.ContentAffinityEntity
import com.hushbox.app.data.local.classifierDataRepository
import com.hushbox.app.data.local.createInMemoryTestDatabase
import com.hushbox.app.data.repository.ClassifierDataRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Живая подписка [DebugWeightsViewModel.snapshot] на Room observe* — join уже покрыт
 * [DebugWeightsViewModelLogicTest], здесь проверяем, что VM видит запись через репозиторий.
 */
@RunWith(RobolectricTestRunner::class)
class DebugWeightsViewModelTest {

    private lateinit var database: com.hushbox.app.data.local.AppDatabase
    private lateinit var classifierDataRepository: ClassifierDataRepository
    private lateinit var viewModel: DebugWeightsViewModel
    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        database = createInMemoryTestDatabase()
        classifierDataRepository = database.classifierDataRepository()
        viewModel = DebugWeightsViewModel(classifierDataRepository)
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        mainDispatcher.scheduler.advanceUntilIdle()
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `snapshot joins affinity pair and template from repository`() = runTest {
        classifierDataRepository.saveWeights(
            ClassifierWeightsEntity.DEFAULT.copy(wAffinity = 0.5, updatedAt = 1L),
        )
        classifierDataRepository.saveAffinity(
            AppAffinityEntity("com.shop", "promo", opens = 3.0, dismissals = 1.0, score = 0.75, updatedAt = 2L),
        )
        classifierDataRepository.savePairWeights(
            ClassifierWeightsPairEntity.seedFrom(ClassifierWeightsEntity.DEFAULT, "com.shop", "promo")
                .copy(updateCount = 4, updatedAt = 3L),
        )
        classifierDataRepository.saveContentAffinity(
            ContentAffinityEntity(
                packageName = "com.shop",
                channelId = "promo",
                templateId = "tpl-1",
                preview = "Flash sale",
                opens = 2.0,
                dismissals = 0.0,
                score = 1.0,
                updatedAt = 4L,
            ),
        )

        val snapshot = viewModel.snapshot.firstList { it.pairs.isNotEmpty() }

        assertEquals(0.5, snapshot.global.wAffinity, 1e-9)
        assertEquals(listOf("com.shop"), snapshot.availablePackages)
        val row = snapshot.pairs.single()
        assertEquals("promo", row.channelId)
        assertEquals(0.75, row.affinity!!.score, 1e-9)
        assertEquals(4, row.pairWeights!!.updateCount)
        assertEquals("tpl-1", row.templates.single().entity.templateId)
        assertTrue(row.pairConfidence > 0.0)
    }

    @Test
    fun `package filter updates snapshot while availablePackages stay full`() = runTest {
        classifierDataRepository.saveAffinity(
            AppAffinityEntity("com.a", "ch", 1.0, 0.0, 1.0, 1L),
        )
        classifierDataRepository.saveAffinity(
            AppAffinityEntity("com.b", "ch", 0.0, 1.0, 0.0, 2L),
        )

        viewModel.snapshot.firstList { it.pairs.size == 2 }
        viewModel.setSelectedPackage("com.b")

        val filtered = viewModel.snapshot.firstList { it.pairs.size == 1 && it.pairs.single().packageName == "com.b" }
        assertEquals(listOf("com.a", "com.b"), filtered.availablePackages)
    }
}

private suspend fun kotlinx.coroutines.flow.StateFlow<LoadState<DebugWeightsSnapshot>>.firstList(
    predicate: (DebugWeightsSnapshot) -> Boolean,
): DebugWeightsSnapshot =
    (first { it is LoadState.Loaded && predicate(it.value) } as LoadState.Loaded).value
