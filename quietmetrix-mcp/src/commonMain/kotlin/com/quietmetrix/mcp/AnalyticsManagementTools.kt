package com.quietmetrix.mcp

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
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
                        field("description", "string", true)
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
                            put("type", "array"); put("minItems", 2); put("maxItems", 5)
                            put("description", "Two to five uniquely named variants; integer weights total 100. Visibility mode requires two. During a run only weights can change; a new allocation period takes effect on the next app launch.")
                            putJsonObject("items") {
                                put("type", "object"); put("additionalProperties", false)
                                putJsonObject("properties") {
                                    field("name", "string"); field("weight", "integer")
                                }
                                putJsonArray("required") { add("name"); add("weight") }
                            }
                        }
                        if (update) {
                            putJsonObject("status") {
                                put("type", "string")
                                putJsonArray("enum") { listOf("active", "paused", "ended", "shipped", "closed").forEach { add(it) } }
                                put("description", "active starts/resumes, ended finishes without rollout, shipped rolls out selected_variant, closed closes without rollout. Discover current status first.")
                            }
                            field("selected_variant", "string", true)
                            putJsonObject("action") {
                                put("type", "string")
                                putJsonArray("enum") { listOf("rerun", "archive", "restore").forEach { add(it) } }
                                put("description", "Finished experiments only. Rerun prepares a new draft with separate history; archive/restore organize it without changing a rollout. Send lifecycle actions separately from configuration/status edits.")
                            }
                            putJsonObject("expected_revision") {
                                put("type", "integer"); put("minimum", 0)
                                put("description", "Current revision from list_experiments. Include to reject stale writes; refresh after a 409 instead of blindly retrying.")
                            }
                        }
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

internal fun deleteFunnelToolSchema(): JsonObject = buildJsonObject {
    put("name", "quietmetrix_delete_funnel")
    put("description", "Archives a funnel, retaining historical counts. Call quietmetrix_list_funnels first to discover its key. Requires the token owner's explicit MCP admin opt-in in Settings, analytics:read scope and existing project access. SDK registration can recreate an archived SDK funnel. Never enables permissions itself.")
    putJsonObject("annotations") {
        put("readOnlyHint", false)
        put("destructiveHint", true)
        put("idempotentHint", true)
        put("openWorldHint", true)
    }
    putJsonObject("inputSchema") {
        put("type", "object")
        put("additionalProperties", false)
        putJsonObject("properties") {
            putJsonObject("project_id") { put("type", "string"); put("pattern", "^[A-Za-z0-9_-]+$") }
            putJsonObject("funnel_key") { put("type", "string"); put("pattern", "^[a-z0-9_-]{1,64}$") }
        }
        putJsonArray("required") { add("project_id"); add("funnel_key") }
    }
}

internal fun funnelManifestToolSchema(register: Boolean): JsonObject = buildJsonObject {
    put("name", if (register) "quietmetrix_register_funnel_manifest" else "quietmetrix_get_funnel_manifest_status")
    put("description", if (register) "Register a complete revisioned SDK manifest; an empty array advances the fence without archiving. Partial acceptance consumes the revision: inspect rejected and skipped keys, then use a newer coordinated revision. Requires MCP admin opt-in, analytics:read and project access." else "Inspect accepted namespace revision floors and active and archived definitions with historical revision semantics. Requires MCP admin opt-in, analytics:read and project access.")
    putJsonObject("annotations") { put("readOnlyHint", !register); put("destructiveHint", register); put("idempotentHint", !register); put("openWorldHint", true) }
    putJsonObject("inputSchema") {
        put("type", "object"); put("additionalProperties", false)
        putJsonObject("properties") {
            putJsonObject("project_id") { put("type", "string"); put("pattern", "^[A-Za-z0-9_-]+$") }
            if (register) {
                putJsonObject("namespace") { put("type", "string"); put("minLength", 1); put("maxLength", 128) }
                putJsonObject("revision") { put("type", "integer"); put("minimum", 0); put("maximum", 2147483647) }
                putJsonObject("funnels") {
                    put("type", "array")
                    put("description", "Complete SDK definitions; [] is a fence and leaves existing funnels intact.")
                    val create = analyticsManagementToolSchema("funnels", false)
                    val definition = create["inputSchema"]!!.jsonObject["properties"]!!.jsonObject["definition"]!!
                    put("items", definition)
                }
            }
        }
        putJsonArray("required") { add("project_id"); if (register) { add("namespace"); add("revision"); add("funnels") } }
    }
}
