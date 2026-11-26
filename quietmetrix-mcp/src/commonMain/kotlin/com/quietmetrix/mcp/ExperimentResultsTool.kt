package com.quietmetrix.mcp

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal fun experimentResultsToolSchema(): JsonObject = buildJsonObject {
    put("name", "quietmetrix_get_experiment_results")
    put("description", "Read experiment counts, conversion rates, baseline comparisons and data limitations. Call quietmetrix_list_experiments to discover the key and history; revision selects a specific run/allocation period, omitted selects current. Versioned results are cumulative since that period began; range applies to legacy results. Null/suppressed counts are unavailable, not zero. Do not combine allocation periods or claim a global winner from pairwise comparisons. Requires analytics:read and project access; no MCP admin opt-in needed for reads.")
    putJsonObject("annotations") {
        put("readOnlyHint", true); put("destructiveHint", false); put("idempotentHint", true); put("openWorldHint", true)
    }
    putJsonObject("inputSchema") {
        put("type", "object"); put("additionalProperties", false)
        putJsonObject("properties") {
            putJsonObject("project_id") { put("type", "string"); put("pattern", "^[A-Za-z0-9_-]+$") }
            putJsonObject("experiment_key") { put("type", "string"); put("pattern", "^[a-z0-9_]{1,32}$") }
            putJsonObject("range") {
                put("type", "string"); put("default", "7d")
                putJsonArray("enum") { listOf("1h", "1d", "7d", "30d", "90d").forEach { add(it) } }
            }
            putJsonObject("revision") { put("type", "integer"); put("minimum", 0) }
        }
        putJsonArray("required") { add("project_id"); add("experiment_key") }
    }
}
