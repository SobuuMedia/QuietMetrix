package com.quietmetrix.dashboard.viewmodel

import com.quietmetrix.dashboard.api.CreateExperimentRequest
import com.quietmetrix.dashboard.api.ErrorKind
import com.quietmetrix.dashboard.api.UpdateExperimentRequest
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
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExperimentMutationHttpTest {
    @Test fun failedWritesKeepDraftsAndSuccessfulCreateSelectsNewExperimentWithoutDuplicateRequests() = runBlocking {
        val posts = AtomicInteger()
        val created = AtomicBoolean(false)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val old = """{"key":"old","name":"Existing","status":"draft","variants":[{"name":"a","weight":50},{"name":"b","weight":50}]}"""
        val fresh = old.replace("old", "new").replace("Existing", "New experiment")
        val executor = Executors.newCachedThreadPool()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = executor
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            val (code, body) = when {
                path.endsWith("/experiments") && exchange.requestMethod == "POST" -> {
                    if (posts.incrementAndGet() == 1) 400 to """{"error":"schema_violation","message":"Invalid"}"""
                    else { entered.countDown(); check(release.await(10, TimeUnit.SECONDS)); created.set(true); 201 to fresh }
                }
                exchange.requestMethod == "PATCH" -> 409 to """{"error":"stale_revision","message":"Refresh and retry"}"""
                path.endsWith("/experiments") -> 200 to """{"experiments":[$old${if (created.get()) ",$fresh" else ""}]}"""
                path.endsWith("/results") -> 200 to """{"experiment":${if(path.contains("/new/"))fresh else old},"variants":[]}"""
                path.endsWith("/projects") -> 200 to """{"projects":[{"id":"editor","name":"Editor"}]}"""
                else -> 200 to "{}"
            }
            exchange.requestBody.close()
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(code, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            TokenStorage.save("editor-test-token")
            TokenStorage.saveUser("""{"id":"editor","email":"editor@example.com","role":"developer"}""")
            TokenStorage.saveLastProjectId("editor")
            val vm = DashboardViewModel(scope)
            vm.init("http://127.0.0.1:${server.address.port}")
            vm.navigateTo(NavDestination.Experiments)
            withTimeout(10_000) { vm.state.first { it.experiments.any { it.key == "old" } } }
            val request = CreateExperimentRequest("new", "New experiment")
            val successes = AtomicInteger()
            vm.createExperiment(request) { successes.incrementAndGet() }
            withTimeout(10_000) { vm.state.first { !it.experimentSaving && it.experimentSaveError != null } }
            assertEquals(0, successes.get())
            assertEquals(ErrorKind.Invalid, vm.state.value.experimentSaveError?.kind)
            assertEquals("old", vm.state.value.selectedExperimentKey)
            vm.createExperiment(request) { successes.incrementAndGet() }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            vm.createExperiment(request) { successes.incrementAndGet() }
            assertEquals(2, posts.get())
            release.countDown()
            withTimeout(10_000) { vm.state.first { !it.experimentSaving && it.selectedExperimentKey == "new" } }
            assertEquals(1, successes.get())
            assertNull(vm.state.value.experimentSaveError)
            vm.updateExperiment("new", UpdateExperimentRequest(name = "Stale", expectedRevision = -1)) { successes.incrementAndGet() }
            withTimeout(10_000) { vm.state.first { !it.experimentSaving && it.experimentSaveError != null } }
            assertEquals(ErrorKind.Conflict, vm.state.value.experimentSaveError?.kind)
            assertEquals(1, successes.get())
        } finally {
            release.countDown(); scope.cancel(); server.stop(0); executor.shutdownNow()
            TokenStorage.clear(); TokenStorage.clearRefresh(); TokenStorage.clearUser(); TokenStorage.clearLastProjectId()
        }
    }
}
