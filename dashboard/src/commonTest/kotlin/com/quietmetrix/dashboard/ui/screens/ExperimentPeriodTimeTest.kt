package com.quietmetrix.dashboard.ui.screens

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalTime::class)
class ExperimentPeriodTimeTest {
    @Test fun serverUtcTimestampsAcceptOffsetAndLocalForms() {
        val expected = parseExperimentTimestamp("2026-11-24T12:00:00Z")
        assertEquals(expected, parseExperimentTimestamp("2026-11-24T12:00:00"))
        assertEquals(expected, parseExperimentTimestamp("2026-11-24T12:00"))
        assertEquals(expected, parseExperimentTimestamp("2026-11-24 12:00:00"))
        assertEquals(expected, parseExperimentTimestamp("2026-11-24T13:00:00+01:00"))
    }
}
