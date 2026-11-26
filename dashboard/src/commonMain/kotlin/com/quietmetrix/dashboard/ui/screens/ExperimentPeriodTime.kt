package com.quietmetrix.dashboard.ui.screens

import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** Server timestamps without an offset are UTC, matching the analytics API contract. */
@OptIn(ExperimentalTime::class)
internal fun parseExperimentTimestamp(value: String): Instant {
    var normalized = value.trim().replace(' ', 'T')
    if (normalized.length == 10) normalized += "T00:00:00"
    if (normalized.length == 16) normalized += ":00"
    if (!normalized.endsWith('Z') && !Regex("[+-]\\d{2}:?\\d{2}$").containsMatchIn(normalized)) normalized += "Z"
    return Instant.parse(normalized)
}
