package com.quietmetrix.mcp

import com.quietmetrix.cli.QuietMetrixClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExperimentToolsTest {
    private val env = mapOf("QUIETMETRIX_URL" to "https://qm.example.com", "QUIETMETRIX_TOKEN" to "test-token")
    private fun call(name: String, args: JsonObject) = buildJsonObject {
        put("jsonrpc", "2.0"); put("id", 1); put("method", "tools/call")
        putJsonObject("params") { put("name", name); put("arguments", args) }
    }.toString()
    private fun result(reply: String?) = Json.parseToJsonElement(reply!!).jsonObject.getValue("result").jsonObject
    private fun args(revision: JsonElement? = null) = buildJsonObject {
        put("project_id", "proj_1"); put("experiment_key", "checkout")
        revision?.let { put("revision", it) }
    }

    @Test fun schemasExposeFiveOptionsAndLifecycleGuards() {
        val schema = analyticsManagementToolSchema("experiments", true)
        val fields = schema["inputSchema"]!!.jsonObject["properties"]!!.jsonObject["changes"]!!.jsonObject["properties"]!!.jsonObject
        assertEquals(5, fields["variants"]!!.jsonObject["maxItems"]!!.jsonPrimitive.int)
        assertEquals(listOf("rerun", "archive", "restore"), fields["action"]!!.jsonObject["enum"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("integer", fields["expected_revision"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue("description" in fields)
        assertTrue(experimentResultsToolSchema()["annotations"]!!.jsonObject["readOnlyHint"]!!.jsonPrimitive.boolean)
    }

    @Test fun updatesPreserveFiveWeightsAndLifecycleActions() = runTest {
        val bodies = listOf(buildJsonObject {
            put("expected_revision", 4)
            putJsonArray("variants") { listOf(60,10,10,10,10).forEachIndexed { i, w -> addJsonObject { put("name", "option_$i"); put("weight", w) } } }
        }) + listOf("rerun", "archive", "restore").map { action -> buildJsonObject { put("action", action); put("expected_revision", 4) } } +
            listOf("active", "ended").map { status -> buildJsonObject { put("status", status); put("expected_revision", 4) } }
        for (body in bodies) {
            val http = FakeHttpClient().apply { enqueue(200, "{}") }
            val arguments = JsonObject(args() + ("changes" to body))
            assertNull(result(McpServer(QuietMetrixClient(http), env).handle(call("quietmetrix_update_experiment", arguments)))["isError"])
            assertEquals("PATCH", http.requests.single().method)
            assertEquals(body, Json.parseToJsonElement(http.requests.single().body!!))
        }
    }

    @Test fun readsCurrentAndHistoricalResultsWithoutChangingTheResponse() = runTest {
        val response = """{"unit":"installations","variants":[{"name":"a","impressions":null}],"comparisons":[]}"""
        for (revision in listOf(null, JsonPrimitive(0), JsonPrimitive(7))) {
            val http = FakeHttpClient().apply { enqueue(200, response) }
            val reply = result(McpServer(QuietMetrixClient(http), env).handle(call("quietmetrix_get_experiment_results", args(revision))))
            assertEquals(response, reply["content"]!!.jsonArray.single().jsonObject["text"]!!.jsonPrimitive.content)
            val sent = http.requests.single()
            assertEquals("GET", sent.method)
            assertTrue(sent.url.startsWith("https://qm.example.com/api/v1/projects/proj_1/experiments/checkout/results?range=7d&"))
            assertEquals(revision != null, "&revision=" in sent.url)
            revision?.let { assertTrue(sent.url.endsWith("&revision=${it.jsonPrimitive.int}")) }
            assertEquals("Bearer test-token", sent.headers["Authorization"])
        }
    }

    @Test fun invalidReadArgumentsNeverSendCredentials() = runTest {
        val invalid = listOf(JsonObject(args() + ("project_id" to JsonPrimitive("../settings"))),
            JsonObject(args() + ("experiment_key" to JsonPrimitive("a?redirect=evil"))),
            JsonObject(args() + ("range" to JsonPrimitive("all"))),
            JsonObject(args() + ("url" to JsonPrimitive("https://evil.test")))) +
            listOf(JsonPrimitive(-1), JsonPrimitive("1"), JsonPrimitive(1.5), JsonNull, JsonPrimitive(true)).map { args(it) }
        for (arguments in invalid) {
            val http = FakeHttpClient()
            val reply = result(McpServer(QuietMetrixClient(http), env).handle(call("quietmetrix_get_experiment_results", arguments)))
            assertTrue(reply["isError"]!!.jsonPrimitive.boolean)
            assertTrue(http.requests.isEmpty())
        }
    }

    @Test fun readErrorsAndStaleWritesStayErrorsWithoutRetries() = runTest {
        for (status in listOf(401, 403, 404, 500)) {
            val http = FakeHttpClient().apply { enqueue(status, "unavailable") }
            val reply = result(McpServer(QuietMetrixClient(http), env).handle(call("quietmetrix_get_experiment_results", args())))
            assertTrue(reply["isError"]!!.jsonPrimitive.boolean)
            assertEquals(1, http.requests.size)
        }
        val http = FakeHttpClient().apply { enqueue(409, "stale_revision") }
        val arguments = JsonObject(args() + ("changes" to buildJsonObject { put("action", "rerun"); put("expected_revision", 1) }))
        val reply = result(McpServer(QuietMetrixClient(http), env).handle(call("quietmetrix_update_experiment", arguments)))
        assertTrue(reply["isError"]!!.jsonPrimitive.boolean)
        assertEquals(1, http.requests.size)
    }
}
