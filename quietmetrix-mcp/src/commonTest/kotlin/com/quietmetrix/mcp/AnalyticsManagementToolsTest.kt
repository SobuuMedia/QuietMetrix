package com.quietmetrix.mcp

import com.quietmetrix.cli.QuietMetrixClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnalyticsManagementToolsTest {
    private val env = mapOf("QUIETMETRIX_URL" to "https://qm.example.com", "QUIETMETRIX_TOKEN" to "qm_pat_test")
    private fun result(text: String) = Json.parseToJsonElement(text).jsonObject["result"]!!.jsonObject
    private fun request(tool: String, arguments: JsonObject) = buildJsonObject {
        put("jsonrpc", "2.0"); put("id", 1); put("method", "tools/call")
        putJsonObject("params") { put("name", tool); put("arguments", arguments) }
    }.toString()

    @Test
    fun mutationsUseTheConfiguredOriginAndPreserveNestedDefinitions() = runTest {
        for (resource in listOf("experiment", "funnel")) for (update in listOf(false, true)) {
            val http = FakeHttpClient().apply { enqueue(if (update) 200 else 201, """{"ok":true}""") }
            val body = buildJsonObject {
                put("name", "Current baseline")
                putJsonArray("steps") { addJsonObject { put("key", "save"); put("event", "saved"); putJsonObject("props") { put("mode", "manual") } } }
            }
            val arguments = buildJsonObject {
                put("project_id", "proj_1")
                if (update) put("${resource}_key", "current_book")
                put(if (update) "changes" else "definition", body)
            }
            val reply = McpServer(QuietMetrixClient(http), env).handle(request("quietmetrix_${if (update) "update" else "create"}_$resource", arguments))!!
            assertEquals(null, result(reply)["isError"])
            val sent = http.requests.single()
            assertEquals(if (update) "PATCH" else "POST", sent.method)
            assertEquals("https://qm.example.com/api/v1/projects/proj_1/${resource}s" + if (update) "/current_book" else "", sent.url)
            assertEquals("Bearer qm_pat_test", sent.headers["Authorization"])
            assertEquals(body, Json.parseToJsonElement(sent.body!!))
        }
    }

    @Test
    fun rejectedPermissionReturnsActionableErrorWithoutTryingToEnableIt() = runTest {
        val http = FakeHttpClient().apply { enqueue(403, """{"code":"forbidden"}""") }
        val args = buildJsonObject { put("project_id", "proj_1"); putJsonObject("definition") { put("name", "Book") } }
        val reply = result(McpServer(QuietMetrixClient(http), env).handle(request("quietmetrix_create_experiment", args))!!)
        assertEquals(true, reply["isError"]!!.jsonPrimitive.boolean)
        assertTrue(reply["content"].toString().contains("Settings"))
        assertEquals(1, http.requests.size)
    }

    @Test
    fun invalidPathsNeverReceiveCredentials() = runTest {
        for (project in listOf("../settings", "proj_1?redirect=https://evil.test", "proj_1/experiments")) {
            val http = FakeHttpClient()
            val args = buildJsonObject { put("project_id", project); putJsonObject("definition") { put("name", "Book") } }
            val reply = result(McpServer(QuietMetrixClient(http), env).handle(request("quietmetrix_create_funnel", args))!!)
            assertEquals(true, reply["isError"]!!.jsonPrimitive.boolean)
            assertTrue(http.requests.isEmpty())
        }
    }

    @Test
    fun nestedSchemasDeclareWeightsAndStepFiltersInTheirOwnObjects() {
        val experiment = analyticsManagementToolSchema("experiments", false)["inputSchema"]!!.jsonObject
            .getValue("properties").jsonObject["definition"]!!.jsonObject["properties"]!!.jsonObject
        val variant = experiment["variants"]!!.jsonObject["items"]!!.jsonObject["properties"]!!.jsonObject
        assertEquals(setOf("name", "weight"), variant.keys)
        assertTrue("weight" !in experiment)
        val funnel = analyticsManagementToolSchema("funnels", false)["inputSchema"]!!.jsonObject
            .getValue("properties").jsonObject["definition"]!!.jsonObject["properties"]!!.jsonObject
        val step = funnel["steps"]!!.jsonObject["items"]!!.jsonObject["properties"]!!.jsonObject
        assertEquals("string", step["props"]!!.jsonObject["additionalProperties"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }
}
