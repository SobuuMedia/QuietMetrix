package com.quietmetrix.analytics.internal.experiments

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExperimentV3AssignmentTest {
    private fun body(revision: Int = 1, weights: List<Int> = listOf(60, 10, 10, 10, 10)): String {
        val variants = weights.mapIndexed { index, weight ->
            """{"id":"option_$index","label":"Option $index","weight":$weight}"""
        }.joinToString(",")
        return """{"schema":3,"experiments":[{"key":"checkout","revision":$revision,"config_schema":3,"mode":"variants","status":"active","variants":[$variants]}]}"""
    }

    @Test fun weightedAssignmentSupportsFiveOptionsAndIsDeterministic() {
        val spec = parseExperimentV3Config(body()).getValue("checkout")
        val assigned = (0 until 10000).map { experimentV3VariantForSeed(spec, it.toString()) }
        assertTrue(assigned.count { it == "option_0" } in 5800..6200)
        (1..4).forEach { option -> assertTrue(assigned.count { it == "option_$option" } in 850..1150) }
        assertEquals(assigned, (0 until 10000).map { experimentV3VariantForSeed(spec, it.toString()) })
        assertTrue(parseExperimentV2Config(body()).isEmpty(), "Old parser must exclude named variants")
    }

    @Test fun trafficEnrollmentIsDeterministicAndIndependentOfVariantAllocation() {
        val spec = parseExperimentV3Config(body()).getValue("checkout").copy(trafficPercent = 20)
        val seeds = (0..9999).map { it.toString() }
        val enrolled = seeds.filter { experimentV3IsEnrolled(spec, it) }
        assertTrue(enrolled.size in 1850..2150)
        assertEquals(enrolled, seeds.filter { experimentV3IsEnrolled(spec, it) })
        assertTrue(seeds.all { experimentV3IsEnrolled(spec.copy(trafficPercent = 100), it) })
    }

    @Test fun malformedSplitsAndDuplicateNamesAreRejected() {
        assertTrue(parseExperimentV3Config(body(weights = listOf(20, 20))).isEmpty())
        assertTrue(parseExperimentV3Config(body().replace("option_1", "option_0")).isEmpty())
        assertTrue(parseExperimentV3Config(body(weights = listOf(100))).isEmpty())
        assertTrue(parseExperimentV3Config(body(weights = listOf(20, 20, 20, 20, 10, 10))).isEmpty())
    }

    @Test fun refreshCannotChangeSessionRevisionOrAllocation() {
        ExperimentClient.reset()
        ExperimentClient.acceptV3Config(body())
        val first = ExperimentClient.v3SpecFor("checkout")!!
        ExperimentClient.acceptV3Config(body(revision = 2, weights = listOf(20, 20, 20, 20, 20)))
        assertEquals(first, ExperimentClient.v3SpecFor("checkout"))
        ExperimentClient.reset()
        ExperimentClient.acceptV3Config(body(revision = 2))
        assertEquals(2, ExperimentClient.v3SpecFor("checkout")!!.revision)
        ExperimentClient.reset()
    }

    @Test fun schemaTwoAssignmentsKeepTheirOriginalBucketOrder() {
        val legacy = ExperimentV2ItemDto("old", 1, "variants", "active", bPercent = 20,
            variants = listOf(ExperimentV2VariantDto("a", "Base", 80), ExperimentV2VariantDto("b", "Test", 20)))
        (0..100).forEach { assertEquals(experimentV2VariantForSeed(legacy, "$it"), experimentV3VariantForSeed(legacy, "$it")) }
    }
}
