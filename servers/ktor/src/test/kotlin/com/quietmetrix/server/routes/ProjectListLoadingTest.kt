package com.quietmetrix.server.routes

import com.quietmetrix.server.config.AppConfig
import com.quietmetrix.server.config.AuthConfig
import com.quietmetrix.server.config.DbConfig
import com.quietmetrix.server.config.RateLimitConfig
import com.quietmetrix.server.persistence.AccessTokenRepository
import com.quietmetrix.server.persistence.ProjectMemberRepository
import com.quietmetrix.server.persistence.ProjectRepository
import com.quietmetrix.server.persistence.UserRepository
import com.quietmetrix.server.persistence.tables.AccessTokens
import com.quietmetrix.server.persistence.tables.CounterCellsV2
import com.quietmetrix.server.persistence.tables.Counters
import com.quietmetrix.server.persistence.tables.ProjectMembers
import com.quietmetrix.server.persistence.tables.Projects
import com.quietmetrix.server.persistence.tables.Users
import com.quietmetrix.server.plugins.configureSecurity
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.koin.dsl.module
import org.koin.ktor.plugin.Koin
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProjectListLoadingTest {
    @Test
    fun `lightweight list omits metadata and works without analytics tables`() = testApplication {
        val db = Database.connect("jdbc:h2:mem:project_loading_${UUID.randomUUID()};DB_CLOSE_DELAY=-1", "org.h2.Driver", "sa", "")
        transaction(db) { SchemaUtils.create(Users, Projects, ProjectMembers, AccessTokens, Counters, CounterCellsV2) }
        val users = UserRepository(db)
        val owner = users.create("owner@loading.test", "password")
        val other = users.create("other@loading.test", "password")
        val projects = ProjectRepository(db)
        projects.create("Mine", null, owner)
        projects.create("Other", null, other)
        val tokens = AccessTokenRepository(db)
        val token = tokens.create(owner, "project reader", setOf(TokenScopes.PROJECTS_READ)).token
        val noRead = tokens.create(owner, "analytics reader", setOf(TokenScopes.ANALYTICS_READ)).token
        val config = AppConfig(profile = AppConfig.Profile.SELFHOST,
            db = DbConfig("jdbc:h2:mem:unused", "sa", "", "org.h2.Driver", 5),
            auth = AuthConfig("test-project-loading-secret-at-least-32-characters", "qm", "api", 2),
            rateLimit = RateLimitConfig(false, 10, 60))
        application {
            install(ContentNegotiation) { json(Json { encodeDefaults = true }) }
            install(Koin) { modules(module {
                single { config }; single { users }; single { projects }; single { tokens }
                single { ProjectMemberRepository(db) }
            }) }
            configureSecurity(config)
            routing { configureProjectRoutes() }
        }
        val fields = setOf("last_received_at", "platforms", "sdk_versions", "activity_status")
        for (suffix in listOf("", "?include_activity=true")) {
            val response = client.get("/api/v1/projects$suffix") { header("Authorization", "Bearer $token") }
            assertEquals(HttpStatusCode.OK, response.status)
            val list = Json.parseToJsonElement(response.bodyAsText()).jsonObject.getValue("projects").jsonArray
            assertEquals(1, list.size)
            assertTrue(list.single().jsonObject.keys.containsAll(fields))
        }
        // If this path accidentally computes summaries, dropping analytics tables makes it fail.
        transaction(db) { SchemaUtils.drop(CounterCellsV2, Counters) }
        val response = client.get("/api/v1/projects?include_activity=false") { header("Authorization", "Bearer $token") }
        assertEquals(HttpStatusCode.OK, response.status)
        val list = Json.parseToJsonElement(response.bodyAsText()).jsonObject.getValue("projects").jsonArray
        assertEquals(1, list.size)
        assertEquals("Mine", list.single().jsonObject.getValue("name").jsonPrimitive.content)
        assertTrue(list.single().jsonObject.keys.intersect(fields).isEmpty())
        assertEquals(HttpStatusCode.Forbidden, client.get("/api/v1/projects?include_activity=false") {
            header("Authorization", "Bearer $noRead")
        }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/v1/projects?include_activity=false").status)
    }
}
