package com.quietmetrix.mcp

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Schemas describe API JSON directly so nested steps, filters and weights retain their types. */
internal fun analyticsManagementToolSchema(resource: String, update: Boolean): JsonObject = buildJsonObject {
    val singular = if (resource == "experiments") "experiment" else "funnel"
    val keyField = "${singular}_key"
    put("name", "quietmetrix_${if (update) "update" else "create"}_$singular")
    put("description", "${if (update) "Edits an existing" else "Creates a new"} $singular. Requires the token owner's explicit MCP admin opt-in in Settings, analytics:read scope and existing project access. ${if (resource == "experiments" && !update) "New experiments remain drafts." else "Server validation and revision rules apply."} Never enables permissions itself.")
    putJsonObject("annotations") {
        put("readOnlyHint", false)
        put("destructiveHint", update)
        put("idempotentHint", false)
        put("openWorldHint", true)
    }
    putJsonObject("inputSchema") {
        put("type", "object")
        put("additionalProperties", false)
        putJsonObject("properties") {
            putJsonObject("project_id") { put("type", "string"); put("pattern", "^[A-Za-z0-9_-]+$") }
            if (update) putJsonObject(keyField) { put("type", "string"); put("description", "Existing key from the list tool.") }
            putJsonObject(if (update) "changes" else "definition") {
                put("type", "object")
                put("additionalProperties", false)
                putJsonObject("properties") {
                    if (!update) field(if (resource == "experiments") "key" else "funnel_key", "string")
                    field("name", "string")
                    if (resource == "experiments") {
                        field("screen", "string", true)
                        field("traffic_percent", "integer")
                        field("mode", "string")
                        field("placement_key", "string", true)
                        field("b_percent", "integer")
                        field("match_mode", "string")
                        field("goal_event", "string", true)
                        field("icon_key", "string", true)
                        for (name in listOf("countries", "languages")) putJsonObject(name) {
                            putJsonArray("type") { add("array"); add("null") }
                            putJsonObject("items") { put("type", "string") }
                        }
                        putJsonObject("variants") {
                            put("type", "array"); put("minItems", 2); put("maxItems", 2)
                            putJsonObject("items") {
                                put("type", "object"); put("additionalProperties", false)
                                putJsonObject("properties") {
                                    field("name", "string"); field("weight", "integer")
                                }
                                putJsonArray("required") { add("name"); add("weight") }
                            }
                        }
                        if (update) { field("status", "string"); field("selected_variant", "string", true) }
                    } else {
                        field("description", "string", true)
                        field("window_seconds", "integer")
                        field("count_mode", "string")
                        field("identity_scope", "string")
                        field("correlation_property", "string", true)
                        putJsonObject("steps") {
                            put("type", "array"); put("minItems", 2); put("maxItems", 10)
                            putJsonObject("items") {
                                put("type", "object"); put("additionalProperties", false)
                                putJsonObject("properties") {
                                    field("key", "string"); field("event", "string")
                                    field("name", "string", true); field("screen", "string", true)
                                    putJsonObject("props") {
                                        put("type", "object")
                                        putJsonObject("additionalProperties") { put("type", "string") }
                                    }
                                }
                                putJsonArray("required") { add("key"); add("event") }
                            }
                        }
                    }
                }
                if (!update) putJsonArray("required") {
                    add(if (resource == "experiments") "key" else "funnel_key"); add("name")
                    if (resource == "funnels") add("steps")
                }
            }
        }
        putJsonArray("required") {
            add("project_id")
            if (update) add(keyField)
            add(if (update) "changes" else "definition")
        }
    }
}

private fun JsonObjectBuilder.field(name: String, type: String, nullable: Boolean = false) {
    putJsonObject(name) {
        if (nullable) putJsonArray("type") { add(type); add("null") } else put("type", type)
    }
}
