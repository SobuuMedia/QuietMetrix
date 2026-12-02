package com.quietmetrix.server.routes

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.quietmetrix.server.config.AppConfig
import com.quietmetrix.server.config.AuthConfig
import com.quietmetrix.server.config.DbConfig
import com.quietmetrix.server.config.RateLimitConfig
import com.quietmetrix.server.funnels.FunnelRegistrationService
import com.quietmetrix.server.persistence.AccessTokenRepository
import com.quietmetrix.server.persistence.CounterRepository
import com.quietmetrix.server.persistence.CounterV2Repository
import com.quietmetrix.server.persistence.ExperimentRepository
import com.quietmetrix.server.persistence.FunnelRepository
import com.quietmetrix.server.persistence.ProjectMemberRepository
import com.quietmetrix.server.persistence.ProjectRepository
import com.quietmetrix.server.persistence.UserRepository
import com.quietmetrix.server.persistence.tables.AccessTokens
import com.quietmetrix.server.persistence.tables.AuthSessions
import com.quietmetrix.server.persistence.tables.CounterCellsV2
import com.quietmetrix.server.persistence.tables.Counters
import com.quietmetrix.server.persistence.tables.CountersQuarantine
import com.quietmetrix.server.persistence.tables.ExperimentKeys
import com.quietmetrix.server.persistence.tables.Experiments
import com.quietmetrix.server.persistence.tables.FunnelDefinitionRevisions
import com.quietmetrix.server.persistence.tables.FunnelManifests
import com.quietmetrix.server.persistence.tables.Funnels
import com.quietmetrix.server.persistence.tables.ProjectMembers
import com.quietmetrix.server.persistence.tables.Projects
import com.quietmetrix.server.persistence.tables.Users
import com.quietmetrix.server.plugins.configureSecurity
import com.quietmetrix.server.plugins.configureStatusPages
import com.quietmetrix.server.ratelimit.IpRateLimiter
import com.quietmetrix.server.ratelimit.RateLimiter
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.koin.dsl.module
import org.koin.ktor.plugin.Koin
import java.util.Date
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class McpAdminAccessIntegrationTest {
    private val secret = "test-mcp-delegation-secret-never-for-production-64-chars"
    private fun fixture(): Fixture {
        val db = Database.connect("jdbc:h2:mem:mcp_${UUID.randomUUID()};DB_CLOSE_DELAY=-1", "org.h2.Driver", "sa", "")
        transaction(db) { SchemaUtils.create(Users, AuthSessions, AccessTokens, Projects, ProjectMembers,
            Funnels, FunnelDefinitionRevisions, FunnelManifests, Experiments, ExperimentKeys, Counters, CounterCellsV2, CountersQuarantine) }
        val users = UserRepository(db)
        val owner = users.create("owner@test.com", "password")
        val projects = ProjectRepository(db)
        val key = projects.create("Test", null, owner)
        return Fixture(db, users, AccessTokenRepository(db), owner, projects.validateApiKey(key)!!)
    }
    private data class Fixture(val db: Database, val users: UserRepository, val tokens: AccessTokenRepository, val owner: Long, val project: Long)
    private fun jwt(user: Long, role: String = "admin") = JWT.create().withAudience("api").withIssuer("qm")
        .withClaim("userId", user.toString()).withClaim("role", role)
        .withExpiresAt(Date(System.currentTimeMillis() + 3600_000)).sign(Algorithm.HMAC256(secret))
    private fun Application.module(f: Fixture) {
        val config = AppConfig(profile = AppConfig.Profile.SELFHOST,
            db = DbConfig("jdbc:h2:mem:unused", "sa", "", "org.h2.Driver", 5),
            auth = AuthConfig(secret, "qm", "api", 2), rateLimit = RateLimitConfig(false, 10, 60))
        install(ContentNegotiation) { json() }
        install(Koin) { modules(module {
            single { config }; single { f.db }; single { f.users }; single { f.tokens }
            single { ProjectRepository(get()) }; single { ProjectMemberRepository(get()) }
            single { FunnelRepository(get()) }; single { FunnelRegistrationService(get()) }
            single { ExperimentRepository(get()) }; single { CounterRepository(get()) }; single { CounterV2Repository(get()) }
            single { RateLimiter(config.rateLimit, CoroutineScope(Dispatchers.Default + SupervisorJob())) }
            single { IpRateLimiter(config.ipRateLimit, CoroutineScope(Dispatchers.Default + SupervisorJob())) }
        }) }
        configureStatusPages(); configureSecurity(config)
        routing { configureTokenRoutes(); configureFunnelRoutes(); configureExperimentRoutes() }
    }
    private val experiment = """{"key":"book_prompt","name":"Book prompt","mode":"variants","placement_key":"book_prompt","b_percent":50,"variants":[{"name":"a","weight":50},{"name":"b","weight":50}]}"""
    private val funnel = """{"funnel_key":"book_start","name":"Start book","steps":[{"key":"shown","event":"shown"},{"key":"saved","event":"saved"}],"identity_scope":"session"}"""

    @Test
    fun `session opt in gates both resources and revocation takes effect on the next request`() = testApplication {
        val f = fixture(); val pat = f.tokens.create(f.owner, "MCP", setOf(TokenScopes.ANALYTICS_READ)).token
        application { module(f) }
        val base = "/api/v1/projects/proj_${f.project}"
        val settings = client.get("/api/v1/settings/mcp") { bearerAuth(jwt(f.owner)) }
        assertEquals(HttpStatusCode.OK, settings.status)
        assertTrue(settings.bodyAsText().contains("false"))
        for ((resource, body) in listOf("experiments" to experiment, "funnels" to funnel)) {
            assertEquals(HttpStatusCode.Forbidden, client.post("$base/$resource") { bearerAuth(pat); contentType(ContentType.Application.Json); setBody(body) }.status)
        }
        assertEquals(HttpStatusCode.Unauthorized, client.patch("/api/v1/settings/mcp") { bearerAuth(pat); contentType(ContentType.Application.Json); setBody("""{"admin_enabled":true}""") }.status)
        assertEquals(HttpStatusCode.OK, client.patch("/api/v1/settings/mcp") { bearerAuth(jwt(f.owner)); contentType(ContentType.Application.Json); setBody("""{"admin_enabled":true}""") }.status)
        assertEquals(HttpStatusCode.Created, client.post("$base/experiments") { bearerAuth(pat); contentType(ContentType.Application.Json); setBody(experiment) }.status)
        assertEquals("draft", ExperimentRepository(f.db).findByKey(f.project, "book_prompt")!!.status)
        assertEquals(HttpStatusCode.Created, client.post("$base/funnels") { bearerAuth(pat); contentType(ContentType.Application.Json); setBody(funnel) }.status)
        for (resource in listOf("experiments/book_prompt", "funnels/book_start")) {
            assertEquals(HttpStatusCode.OK, client.patch("$base/$resource") { bearerAuth(pat); contentType(ContentType.Application.Json); setBody("""{"name":"Updated"}""") }.status)

        }
        assertEquals(HttpStatusCode.Unauthorized, client.delete("$base/experiments/book_prompt") { bearerAuth(pat) }.status)
        assertTrue(FunnelRepository(f.db).findByKey(f.project, "book_start")!!.locked)
        assertEquals(HttpStatusCode.OK, client.patch("/api/v1/settings/mcp") { bearerAuth(jwt(f.owner)); contentType(ContentType.Application.Json); setBody("""{"admin_enabled":false}""") }.status)
        assertEquals(HttpStatusCode.Forbidden, client.patch("$base/experiments/book_prompt") { bearerAuth(pat); contentType(ContentType.Application.Json); setBody("""{"name":"Denied"}""") }.status)
        assertEquals(HttpStatusCode.Forbidden, client.patch("$base/funnels/book_start") { bearerAuth(pat); contentType(ContentType.Application.Json); setBody("""{"name":"Denied"}""") }.status)
    }

    @Test
    fun `manifest management requires opted in scoped project access`() = testApplication {
        val f = fixture()
        val pat = f.tokens.create(f.owner, "mcp", setOf(TokenScopes.ANALYTICS_READ)).token
        val unscoped = f.tokens.create(f.owner, "other", setOf(TokenScopes.PROJECTS_READ)).token
        val stranger = f.users.create("manifest-stranger@test.com", "password")
        f.users.setMcpAdminEnabled(stranger, true)
        val strangerPat = f.tokens.create(stranger, "other", setOf(TokenScopes.ANALYTICS_READ)).token
        application { module(f) }
        val base = "/api/v1/projects/proj_${f.project}/funnels"
        val body = """{"namespace":"sobuu","revision":7,"funnels":[]}"""
        assertEquals(HttpStatusCode.Forbidden, client.get("$base/manifest-status") { bearerAuth(pat) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.post("$base/manifest") { bearerAuth(pat); contentType(ContentType.Application.Json); setBody(body) }.status)
        f.users.setMcpAdminEnabled(f.owner, true)
        assertEquals(HttpStatusCode.Forbidden, client.get("$base/manifest-status") { bearerAuth(unscoped) }.status)
        assertEquals(HttpStatusCode.NotFound, client.get("$base/manifest-status") { bearerAuth(strangerPat) }.status)
        assertEquals(HttpStatusCode.NotFound, client.post("$base/manifest") { bearerAuth(strangerPat); contentType(ContentType.Application.Json); setBody(body) }.status)
        val accepted = client.post("$base/manifest") { bearerAuth(pat); contentType(ContentType.Application.Json); setBody(body) }
        assertEquals(HttpStatusCode.OK, accepted.status)
        assertTrue(accepted.bodyAsText().contains("\"accepted_revision\":7"))
        val stale = client.post("$base/manifest") { bearerAuth(pat); contentType(ContentType.Application.Json); setBody(body) }
        assertTrue(stale.bodyAsText().contains("\"ignored_stale_manifest\":true"))
        assertTrue(client.get("$base/manifest-status") { bearerAuth(pat) }.bodyAsText().contains("sobuu"))
    }

    @Test
    fun `funnel deletion supports delegated PATs and dashboard editors with project isolation`() = testApplication {
        val f = fixture()
        val repo = FunnelRepository(f.db)
        val steps = listOf(
            com.quietmetrix.server.funnels.FunnelStepDefinition("start", "opened"),
            com.quietmetrix.server.funnels.FunnelStepDefinition("end", "saved"),
        )
        fun create(key: String) = repo.create(f.project, com.quietmetrix.server.funnels.FunnelDefinition(key, key, steps = steps, source = if (key == "sdk_funnel") "sdk" else "dashboard"))
        create("sdk_funnel"); create("dashboard_funnel")
        val pat = f.tokens.create(f.owner, "MCP", setOf(TokenScopes.ANALYTICS_READ))
        val noScope = f.tokens.create(f.owner, "projects", setOf(TokenScopes.PROJECTS_READ))
        val stranger = f.users.create("outsider@test.com", "password")
        f.users.setMcpAdminEnabled(stranger, true)
        val strangerToken = f.tokens.create(stranger, "MCP", setOf(TokenScopes.ANALYTICS_READ))
        application { module(f) }
        val reviewer = f.users.create("funnel-reviewer@test.com", "password")
        f.users.updateRole(reviewer, "reviewer")
        val base = "/api/v1/projects/proj_${f.project}/funnels"
        assertEquals(HttpStatusCode.Unauthorized, client.delete("$base/sdk_funnel").status)
        assertEquals(HttpStatusCode.Forbidden, client.delete("$base/sdk_funnel") { bearerAuth(pat.token) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.delete("$base/sdk_funnel") { bearerAuth(jwt(reviewer, "reviewer")) }.status)
        f.users.setMcpAdminEnabled(f.owner, true)
        assertEquals(HttpStatusCode.Forbidden, client.delete("$base/sdk_funnel") { bearerAuth(noScope.token) }.status)
        assertEquals(HttpStatusCode.NotFound, client.delete("$base/sdk_funnel") { bearerAuth(strangerToken.token) }.status)
        assertEquals(HttpStatusCode.OK, client.patch("$base/sdk_funnel") {
            bearerAuth(pat.token); contentType(ContentType.Application.Json)
            setBody("""{"name":"Updated SDK funnel"}""")
        }.status)
        val edited = repo.findByKey(f.project, "sdk_funnel")!!
        assertEquals("Updated SDK funnel", edited.name)
        assertEquals("sdk", edited.source)
        assertEquals(1, edited.revision)
        assertTrue(edited.locked)
        assertEquals(HttpStatusCode.OK, client.delete("$base/sdk_funnel") { bearerAuth(pat.token) }.status)
        assertEquals(null, repo.findByKey(f.project, "sdk_funnel"))
        assertEquals(HttpStatusCode.OK, client.delete("$base/sdk_funnel") { bearerAuth(pat.token) }.status)
        f.users.setMcpAdminEnabled(f.owner, false)
        assertEquals(HttpStatusCode.Forbidden, client.delete("$base/dashboard_funnel") { bearerAuth(pat.token) }.status)
        f.users.updateRole(f.owner, "developer")
        assertEquals(HttpStatusCode.OK, client.delete("$base/dashboard_funnel") { bearerAuth(jwt(f.owner, "developer")) }.status)
        f.users.updateRole(f.owner, "admin")
        create("protected")
        f.users.setMcpAdminEnabled(f.owner, true)
        f.tokens.revoke(pat.id, f.owner)
        assertEquals(HttpStatusCode.Unauthorized, client.delete("$base/protected") { bearerAuth(pat.token) }.status)
        assertTrue(repo.findByKey(f.project, "protected") != null)
    }

    @Test
    fun `opt in cannot bypass scope project ownership token revocation or live role checks`() = testApplication {
        val f = fixture(); f.users.setMcpAdminEnabled(f.owner, true)
        val valid = f.tokens.create(f.owner, "MCP", setOf(TokenScopes.ANALYTICS_READ))
        val noScope = f.tokens.create(f.owner, "projects", setOf(TokenScopes.PROJECTS_READ))
        val stranger = f.users.create("stranger@test.com", "password")
        f.users.setMcpAdminEnabled(stranger, true)
        val strangerToken = f.tokens.create(stranger, "other", setOf(TokenScopes.ANALYTICS_READ))
        application { module(f) }
        val path = "/api/v1/projects/proj_${f.project}/experiments"
        assertEquals(HttpStatusCode.Forbidden, client.post(path) { bearerAuth(noScope.token); contentType(ContentType.Application.Json); setBody(experiment) }.status)
        assertEquals(HttpStatusCode.NotFound, client.post(path) { bearerAuth(strangerToken.token); contentType(ContentType.Application.Json); setBody(experiment) }.status)
        f.users.updateRole(f.owner, "developer")
        assertEquals(HttpStatusCode.Forbidden, client.post(path) { bearerAuth(valid.token); contentType(ContentType.Application.Json); setBody(experiment) }.status)
        assertEquals(false, f.users.findById(f.owner)!!["mcpAdminEnabled"])
        assertEquals(HttpStatusCode.Forbidden, client.patch("/api/v1/settings/mcp") { bearerAuth(jwt(f.owner, "developer")); contentType(ContentType.Application.Json); setBody("""{"admin_enabled":true}""") }.status)
        f.tokens.revoke(valid.id, f.owner)
        assertEquals(HttpStatusCode.Unauthorized, client.post(path) { bearerAuth(valid.token); contentType(ContentType.Application.Json); setBody(experiment) }.status)
    }
}
