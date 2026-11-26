package com.quietmetrix.dashboard.api

import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExperimentDurationTest {
    private fun variants(vararg weights: Int) = weights.mapIndexed { i, w -> VariantDto("v$i", w) }
    private fun results(size: Int) = (0 until size).map { ExperimentVariantResultDto("v$it", 1000, 100, .1) }

    @Test fun equalSplitMatchesNormalApproximation() {
        val estimate = estimateExperimentDuration(variants(50, 50), results(2), 10.0)!!
        assertTrue(estimate.requiredParticipants in 7600..7800)
        assertTrue(estimate.remainingDays in 28.0..30.0)
    }

    @Test fun unequalSplitAndMultipleComparisonsRequireMoreData() {
        val equal = estimateExperimentDuration(variants(50, 50), results(2), 10.0)!!
        val uneven = estimateExperimentDuration(variants(90, 10), results(2), 10.0)!!
        val five = estimateExperimentDuration(variants(20, 20, 20, 20, 20), results(5), 10.0)!!
        assertTrue(uneven.requiredParticipants > equal.requiredParticipants)
        assertTrue(five.requiredParticipants > equal.requiredParticipants)
    }

    @Test fun insufficientSuppressedAndInvalidDataHaveNoEstimate() {
        assertNull(estimateExperimentDuration(variants(50, 50), results(2), .5))
        assertNull(estimateExperimentDuration(variants(50, 50), listOf(ExperimentVariantResultDto("v0")), 10.0))
        assertNull(estimateExperimentDuration(variants(100, 0), results(2), 10.0))
        assertNull(estimateExperimentDuration(variants(50, 50), results(2).map { it.copy(interactions = 0) }, 10.0))
    }
}
