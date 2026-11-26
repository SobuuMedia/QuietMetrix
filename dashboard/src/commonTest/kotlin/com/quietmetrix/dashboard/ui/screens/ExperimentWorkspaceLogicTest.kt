package com.quietmetrix.dashboard.ui.screens

import com.quietmetrix.dashboard.api.ExperimentDto
import com.quietmetrix.dashboard.api.ExperimentResultsResponse
import com.quietmetrix.dashboard.api.ExperimentVariantResultDto
import com.quietmetrix.dashboard.api.VariantDto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExperimentWorkspaceLogicTest {
    private fun fixture(key: String = "test", status: String = "draft", archived: Boolean = false) = ExperimentDto(key, "Test $key", screen = "reader", status = status, archived = archived,
        variants = listOf(VariantDto("a", 50), VariantDto("b", 50)))

    @Test fun listFiltersPreserveAllStatusesAndArchiveSeparation() {
        val experiments = listOf(fixture("draft"), fixture("paused", "paused"), fixture("closed", "closed"), fixture("shipped", "shipped"), fixture("archived", "ended", true))
        assertEquals(listOf("paused"), workspaceExperiments(experiments, ExperimentListFilter.Running, "").map { it.key })
        assertEquals(listOf("draft"), workspaceExperiments(experiments, ExperimentListFilter.Draft, "").map { it.key })
        assertEquals(listOf("archived"), workspaceExperiments(experiments, ExperimentListFilter.Archived, "").map { it.key })
        assertEquals(4, workspaceExperiments(experiments, ExperimentListFilter.All, " READER ").size)
        assertTrue(workspaceExperiments(experiments, ExperimentListFilter.All, "no-match").isEmpty())
    }

    @Test fun summariesNeverSumPartialPrivateCountsOrReconstructHiddenRates() {
        val e = fixture()
        val results = ExperimentResultsResponse(e, variants = listOf(ExperimentVariantResultDto("a", 100, 20, .2), ExperimentVariantResultDto("b", null, 30, null)))
        val summary = experimentSummary(e, results)
        assertNull(summary.exposures); assertEquals(50, summary.goals); assertNull(summary.relativeImprovement)
        val complete = results.copy(variants = listOf(ExperimentVariantResultDto("a", 100, 20, .2), ExperimentVariantResultDto("b", 100, 25, .25)))
        assertEquals(.25, experimentSummary(e, complete).relativeImprovement)
        assertEquals(200, experimentSummary(e, complete).exposures)
        assertNull(experimentSummary(e, complete.copy(variants = complete.variants.map { it.copy(rate = 0.0) })).relativeImprovement)
    }

    @Test fun relativeImprovementPreservesNegativeAndOverHundredPercentValues() {
        assertTrue(formatWorkspaceImprovement(-.5).startsWith("-50"))
        assertTrue(formatWorkspaceImprovement(1.5).startsWith("+150"))
    }

    @Test fun generatedKeysAreValidAndLabelsFallBackWithoutChangingIds() {
        repeat(30) { assertTrue(isValidExperimentKey(suggestedExperimentKey("😃 A long name with SPACES and punctuation!!"))) }
        assertEquals("Title", VariantDto("stable_id", 50, "Title").displayLabel())
        assertEquals("stable_id", VariantDto("stable_id", 50, " ").displayLabel())
        assertFalse(validWorkspaceVariants(listOf(VariantDto("a", 0), VariantDto("b", 100)), "legacy"))
        assertTrue(validWorkspaceVariants(listOf(VariantDto("a", 0), VariantDto("b", 100)), "variants"))
    }
}
