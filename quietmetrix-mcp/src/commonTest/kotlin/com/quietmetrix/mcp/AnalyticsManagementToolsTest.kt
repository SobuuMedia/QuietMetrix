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
    fun manifestFenceUsesDelegatedTokenAndIsNotRetried() = runTest {
        val http = FakeHttpClient().apply { enqueue(200, """{"registered":[],"accepted_revision":7}""") }
        val args = buildJsonObject { put("project_id", "proj_1"); put("namespace", "sobuu"); put("revision", 7); putJsonArray("funnels") {} }
        val reply = result(McpServer(QuietMetrixClient(http), env).handle(request("quietmetrix_register_funnel_manifest", args))!!)
        assertEquals(null, reply["isError"])
        val sent = http.requests.single()
        assertEquals("POST", sent.method)
        assertEquals("https://qm.example.com/api/v1/projects/proj_1/funnels/manifest", sent.url)
        assertEquals("Bearer qm_pat_test", sent.headers["Authorization"])
        assertEquals(Json.parseToJsonElement("""{"namespace":"sobuu","revision":7,"funnels":[]}"""), Json.parseToJsonElement(sent.body!!))
    }

    @Test
    fun manifestStatusSurfacesAuthorizationFailure() = runTest {
        val http = FakeHttpClient().apply { enqueue(403, """{"code":"forbidden"}""") }
        val args = buildJsonObject { put("project_id", "proj_1") }
        val reply = result(McpServer(QuietMetrixClient(http), env).handle(request("quietmetrix_get_funnel_manifest_status", args))!!)
        assertEquals(true, reply["isError"]!!.jsonPrimitive.boolean)
        assertEquals("GET", http.requests.single().method)
    }

    @Test
    fun deleteFunnelUsesConfiguredOriginAndBearerToken() = runTest {
        val http = FakeHttpClient().apply { enqueue(200, """{"deleted":true}""") }
        val args = buildJsonObject { put("project_id", "proj_1"); put("funnel_key", "signup-flow") }
        val reply = result(McpServer(QuietMetrixClient(http), env).handle(request("quietmetrix_delete_funnel", args))!!)
        assertEquals(null, reply["isError"])
        val sent = http.requests.single()
        assertEquals("DELETE", sent.method)
        assertEquals("https://qm.example.com/api/v1/projects/proj_1/funnels/signup-flow", sent.url)
        assertEquals("Bearer qm_pat_test", sent.headers["Authorization"])
        assertEquals(null, sent.body)
    }

    @Test
    fun deleteFunnelRejectsInvalidPathsAndOriginOverridesBeforeSendingCredentials() = runTest {
        val valid = buildJsonObject { put("project_id", "proj_1"); put("funnel_key", "signup") }
        val invalid = listOf(
            valid - "funnel_key", valid - "project_id",
            valid + ("funnel_key" to kotlinx.serialization.json.JsonPrimitive("../settings")),
            valid + ("project_id" to kotlinx.serialization.json.JsonPrimitive("proj_1?x=1")),
            valid + ("url" to kotlinx.serialization.json.JsonPrimitive("https://evil.test")),
        )
        for (args in invalid) {
            val http = FakeHttpClient()
            val reply = result(McpServer(QuietMetrixClient(http), env).handle(request("quietmetrix_delete_funnel", JsonObject(args)))!!)
            assertEquals(true, reply["isError"]!!.jsonPrimitive.boolean)
            assertTrue(http.requests.isEmpty())
        }
    }

    @Test
    fun deleteFunnelSurfacesPermissionAndMissingFunnelErrorsWithoutRetry() = runTest {
        for (status in listOf(401, 403, 404)) {
            val http = FakeHttpClient().apply { enqueue(status, """{"code":"denied"}""") }
            val args = buildJsonObject { put("project_id", "proj_1"); put("funnel_key", "signup") }
            val reply = result(McpServer(QuietMetrixClient(http), env).handle(request("quietmetrix_delete_funnel", args))!!)
            assertEquals(true, reply["isError"]!!.jsonPrimitive.boolean)
            assertTrue(reply["content"].toString().contains(status.toString()))
            if (status != 404) assertTrue(reply["content"].toString().contains("Settings"))
            assertEquals(1, http.requests.size)
        }
    }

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
