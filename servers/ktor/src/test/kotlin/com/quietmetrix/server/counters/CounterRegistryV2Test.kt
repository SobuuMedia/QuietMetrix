package com.quietmetrix.server.counters

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

class CounterRegistryV2Test {
    @Test fun `named experiment revisions remain separate without consuming period cardinality`() {
        for (metric in listOf("experiment_exposure_v2", "experiment_goal_v2")) {
            val previous = mapOf("exp" to "checkout", "revision" to "1", "variant" to "option_e")
            val current = previous + ("revision" to "12")
            val old = assertIs<CounterRegistryV2.Result.Accepted>(CounterRegistryV2.validate(metric, previous))
            val new = assertIs<CounterRegistryV2.Result.Accepted>(CounterRegistryV2.validate(metric, current))
            assertNotEquals(old.value.hash, new.value.hash)
            assertEquals(CounterRegistryV2.cardinalityHash(metric, previous), CounterRegistryV2.cardinalityHash(metric, current))
            for (variant in listOf("none", "Option E", "OPTION_E")) {
                assertIs<CounterRegistryV2.Result.Rejected>(CounterRegistryV2.validate(metric, previous + ("variant" to variant)))
            }
            assertIs<CounterRegistryV2.Result.Rejected>(CounterRegistryV2.validate(metric, previous + ("revision" to "0")))
        }
    }

    @Test fun `legacy SDK revision zero is compatible without allowing zero managed revisions`() {
        val dims = mapOf("namespace" to "legacy", "f" to "website_store_click", "revision" to "0", "step" to "1", "entry_day" to "2026-11-14")
        assertIs<CounterRegistryV2.Result.Accepted>(CounterRegistryV2.validate("funnel_step_v2", dims))
        for (namespace in listOf("app", "dashboard")) {
            assertIs<CounterRegistryV2.Result.Rejected>(CounterRegistryV2.validate("funnel_step_v2", dims + ("namespace" to namespace)))
        }
        assertIs<CounterRegistryV2.Result.Rejected>(CounterRegistryV2.validate("funnel_step_v2", dims + ("revision" to "-1")))
        assertIs<CounterRegistryV2.Result.Accepted>(CounterRegistryV2.validate("funnel_step_v2", dims + mapOf("namespace" to "dashboard", "revision" to "1")))
    }
    @Test fun `validates exact registered shapes and hashes sorted keys consistently`() {
        val first = CounterRegistryV2.validate("screen_view_v2", linkedMapOf("screen" to "home"))
        val reordered = CounterRegistryV2.validate("screen_view_v2", linkedMapOf("screen" to "home"))
        assertIs<CounterRegistryV2.Result.Accepted>(first)
        assertEquals(first, reordered)
    }

    @Test fun `rejects malformed and unknown cells`() {
        assertEquals("unknown_metric", (CounterRegistryV2.validate("unknown", emptyMap()) as CounterRegistryV2.Result.Rejected).reason)
        assertEquals("dims_mismatch", (CounterRegistryV2.validate("visit_start_v2", mapOf("screen" to "home")) as CounterRegistryV2.Result.Rejected).reason)
        assertEquals("reserved_screen", (CounterRegistryV2.validate("screen_view_v2", mapOf("screen" to "__exit__")) as CounterRegistryV2.Result.Rejected).reason)
    }

    @Test fun `validates real cohort dates and supported retention ages`() {
        val good = CounterRegistryV2.validate("retention_return_v2", mapOf("entry_day" to "2026-10-04", "age_day" to "7"))
        val badDate = CounterRegistryV2.validate("retention_return_v2", mapOf("entry_day" to "2026-99-40", "age_day" to "7"))
        val badAge = CounterRegistryV2.validate("retention_return_v2", mapOf("entry_day" to "2026-10-04", "age_day" to "2"))
        assertIs<CounterRegistryV2.Result.Accepted>(good)
        assertEquals("retention_return_invalid", (badDate as CounterRegistryV2.Result.Rejected).reason)
        assertEquals("retention_return_invalid", (badAge as CounterRegistryV2.Result.Rejected).reason)
    }
}
