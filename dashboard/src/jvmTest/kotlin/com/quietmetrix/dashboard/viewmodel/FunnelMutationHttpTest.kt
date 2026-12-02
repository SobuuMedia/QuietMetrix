package com.quietmetrix.dashboard.viewmodel

import com.quietmetrix.dashboard.api.CreateFunnelRequest
import com.quietmetrix.dashboard.api.FunnelStepDto
import com.quietmetrix.dashboard.nav.NavDestination
import com.quietmetrix.dashboard.storage.TokenStorage
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FunnelMutationHttpTest {
    @Test
    fun editsUsePatchAndDeletionClearsSelectionRevisionAndResults() = runBlocking {
        val definitions = ConcurrentHashMap<String, String>()
        definitions["signup"] = """{"funnel_key":"signup","name":"Signup","source":"sdk","revision":2}"""
        definitions["other"] = """{"funnel_key":"other","name":"Other","revision":1}"""
        val patch = AtomicReference<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val body = when {
                exchange.requestMethod == "PATCH" -> {
                    patch.set(exchange.requestBody.bufferedReader().readText())
                    definitions.getValue("signup")
                }
                exchange.requestMethod == "DELETE" -> {
                    definitions.remove(path.substringAfterLast('/'))
                    """{"deleted":true}"""
                }
                path.endsWith("/funnels") -> """{"funnels":[${definitions.toSortedMap().values.joinToString(",")}]}"""
                path.endsWith("/results") -> """{"funnel":${definitions[path.substringBeforeLast('/').substringAfterLast('/')] ?: "{}"}}"""
                path.endsWith("/projects") -> """{"projects":[{"id":"editor","name":"Editor"}]}"""
                else -> "{}"
            }
            exchange.requestBody.close()
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            TokenStorage.save("funnel-test-token")
            TokenStorage.saveUser("""{"id":"editor","email":"editor@test.com","role":"developer"}""")
            TokenStorage.saveLastProjectId("editor")
            val vm = DashboardViewModel(scope)
            vm.init("http://127.0.0.1:${server.address.port}")
            vm.navigateTo(NavDestination.Funnels)
            withTimeout(10_000) { vm.state.first { it.funnels.size == 2 } }
            vm.selectFunnel("signup")
            withTimeout(10_000) { vm.state.first { it.funnelResults?.funnel?.funnelKey == "signup" } }
            vm.saveFunnel(CreateFunnelRequest(funnelKey = "signup", name = "Updated signup", steps = listOf(
                FunnelStepDto("start", "opened"), FunnelStepDto("end", "saved"),
            )), editing = true)
            withTimeout(10_000) { vm.state.first { !it.funnelSaving } }
            assertEquals("Updated signup", Json.parseToJsonElement(patch.get()).jsonObject["name"]?.jsonPrimitive?.content)
            vm.selectFunnelRevision(1)
            vm.deleteFunnel("signup")
            withTimeout(10_000) { vm.state.first { it.funnels.size == 1 && it.funnelResults?.funnel?.funnelKey == "other" } }
            assertEquals("other", vm.state.value.selectedFunnelKey)
            assertNull(vm.state.value.selectedFunnelRevision)
            vm.deleteFunnel("other")
            withTimeout(10_000) { vm.state.first { it.funnels.isEmpty() } }
            assertNull(vm.state.value.selectedFunnelKey)
            assertNull(vm.state.value.funnelResults)
        } finally {
            scope.cancel(); server.stop(0)
            TokenStorage.clear(); TokenStorage.clearUser(); TokenStorage.clearLastProjectId()
        }
    }
}
