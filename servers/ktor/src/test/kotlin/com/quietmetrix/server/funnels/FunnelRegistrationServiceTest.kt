package com.quietmetrix.server.funnels

import com.quietmetrix.server.persistence.FunnelRepository
import com.quietmetrix.server.persistence.ProjectRepository
import com.quietmetrix.server.persistence.UserRepository
import com.quietmetrix.server.persistence.tables.Funnels
import com.quietmetrix.server.persistence.tables.Projects
import com.quietmetrix.server.persistence.tables.Users
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FunnelRegistrationServiceTest {

    private fun freshRepo(): Pair<FunnelRepository, Long> {
        val postgresUrl = System.getenv("QM_FUNNEL_TEST_POSTGRES_URL")
        val db = if (postgresUrl == null) {
            Database.connect("jdbc:h2:mem:funnelreg_${java.util.UUID.randomUUID()};DB_CLOSE_DELAY=-1", "org.h2.Driver", "sa", "")
        } else {
            val schema = "test_" + java.util.UUID.randomUUID().toString().replace("-", "")
            val user = System.getenv("QM_FUNNEL_TEST_POSTGRES_USER") ?: "postgres"
            val password = System.getenv("QM_FUNNEL_TEST_POSTGRES_PASSWORD") ?: ""
            java.sql.DriverManager.getConnection(postgresUrl, user, password).use { it.createStatement().use { statement -> statement.execute("CREATE SCHEMA $schema") } }
            Database.connect(postgresUrl + if (postgresUrl.contains("?")) "&currentSchema=$schema" else "?currentSchema=$schema", "org.postgresql.Driver", user, password)
        }
        transaction(db) { SchemaUtils.create(Users, Projects, Funnels, com.quietmetrix.server.persistence.tables.FunnelDefinitionRevisions, com.quietmetrix.server.persistence.tables.FunnelManifests) }
        UserRepository(db).create("admin@test.com", "password")
        val projectRepo = ProjectRepository(db)
        val apiKey = projectRepo.create("demo", null, 1L)
        val projectId = projectRepo.validateApiKey(apiKey)!!
        return FunnelRepository(db) to projectId
    }

    private fun definition(
        key: String = "signup",
        steps: List<FunnelStepDefinition> = listOf(
            FunnelStepDefinition(key = "view", event = "screen_view"),
            FunnelStepDefinition(key = "submit", event = "signup_submitted"),
        ),
    ) = FunnelDefinition(funnelKey = key, name = "Signup", steps = steps)

    @Test
    fun `fence waits for a running registration before archive and stale registrations cannot restore`() {
        val (repo, project) = freshRepo()
        val service = FunnelRegistrationService(repo)
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val old = pool.submit {
                repo.withLockedProject(project) {
                    entered.countDown()
                    check(release.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    service.registerManifest(project, listOf(definition("retired")), "sobuu", 6)
                }
            }
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            val fence = pool.submit<RevisionedRegistrationResult> { service.registerManifest(project, emptyList(), "sobuu", 7) }
            kotlin.test.assertFailsWith<java.util.concurrent.TimeoutException> { fence.get(200, java.util.concurrent.TimeUnit.MILLISECONDS) }
            release.countDown()
            old.get(5, java.util.concurrent.TimeUnit.SECONDS)
            assertEquals(7L, fence.get(5, java.util.concurrent.TimeUnit.SECONDS).acceptedRevision)
            assertTrue(repo.archive(project, "retired"))
            assertTrue(service.registerManifest(project, listOf(definition("retired")), "sobuu", 6).stale)
            assertEquals(null, repo.findByKey(project, "retired"))
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test
    fun `concurrent fences do not lower accepted revision and failed transaction rolls back`() {
        val (repo, project) = freshRepo()
        val service = FunnelRegistrationService(repo)
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val newer = pool.submit {
                repo.withLockedProject(project) {
                    entered.countDown()
                    check(release.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    service.registerManifest(project, emptyList(), "sobuu", 9)
                }
            }
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            val older = pool.submit<RevisionedRegistrationResult> { service.registerManifest(project, emptyList(), "sobuu", 8) }
            kotlin.test.assertFailsWith<java.util.concurrent.TimeoutException> { older.get(200, java.util.concurrent.TimeUnit.MILLISECONDS) }
            release.countDown()
            newer.get(5, java.util.concurrent.TimeUnit.SECONDS)
            val result = older.get(5, java.util.concurrent.TimeUnit.SECONDS)
            assertTrue(result.stale)
            assertEquals(9L, result.acceptedRevision)
            kotlin.test.assertFailsWith<IllegalStateException> {
                repo.withLockedProject(project) {
                    service.registerManifest(project, listOf(definition("rollback")), "sobuu", 10)
                    error("simulate failed write")
                }
            }
            assertEquals(9L, repo.manifestStatus(project).single().revision)
            assertEquals(null, repo.findByKey(project, "rollback"))
        } finally { release.countDown(); pool.shutdownNow() }
    }

    @Test
    fun `legacy fence blocks payloads missing revision metadata`() {
        val (repo, project) = freshRepo()
        val service = FunnelRegistrationService(repo)
        assertEquals(listOf("retired"), service.registerManifest(project, listOf(definition("retired")), null, null).result.registered)
        assertEquals(1L, service.registerManifest(project, emptyList(), "legacy", 1).acceptedRevision)
        assertTrue(repo.archive(project, "retired"))
        for ((namespace, revision) in listOf(null to null, "sobuu" to null, null to 0L, "" to 0L, "legacy" to 0L)) {
            val result = service.registerManifest(project, listOf(definition("retired")), namespace, revision)
            assertTrue(result.stale)
            assertEquals(1L, result.acceptedRevision)
            assertEquals(null, repo.findByKey(project, "retired"))
        }
    }

    @Test
    fun `isolated twenty funnel migration fences retires restores and enforces capacity`() {
        val (repo, project) = freshRepo()
        val service = FunnelRegistrationService(repo)
        val oldKeys = listOf("password_recovery", "reading_abandonment", "account_deletion", "first_run_activation", "returning_session_to_progress") + (1..15).map { "existing_$it" }
        assertEquals(20, service.registerManifest(project, oldKeys.map { definition(it) }, "sobuu", 6).result.registered.size)
        for (key in oldKeys.slice(3..4)) repo.update(project, key, "Locked", null, null, null, lock = true)
        val locked = service.registerManifest(project, oldKeys.slice(3..4).map { definition(it) }, "other", 1)
        assertEquals(oldKeys.slice(3..4), locked.result.skippedLocked)
        service.registerManifest(project, emptyList(), "sobuu", 7)
        service.registerManifest(project, emptyList(), "legacy", 1)
        assertEquals(20, repo.countActive(project))
        oldKeys.take(5).forEach { assertTrue(repo.archive(project, it)) }
        assertEquals(15, repo.countActive(project))
        for ((ns, rev) in listOf("sobuu" to 6L, "legacy" to 0L, null to null)) {
            assertTrue(service.registerManifest(project, listOf(definition("password_recovery")), ns, rev).stale)
        }
        val finalKeys = oldKeys.drop(3) + listOf("external_library_import", "feedback_submission", "streak_reminder_activation")
        val result = service.registerManifest(project, finalKeys.map { definition(it) }, "sobuu", 8)
        assertEquals(20, result.result.registered.size)
        assertEquals(20, repo.countActive(project))
        val restored = repo.findByKey(project, "first_run_activation")!!
        assertEquals("sdk", restored.source)
        assertEquals(false, restored.locked)
        assertEquals(listOf(6, 8), repo.history(project, "first_run_activation").map { it.revision })
        val partial = service.registerManifest(project, listOf(definition("twenty_first")), "sobuu", 9)
        assertTrue("twenty_first" in partial.result.rejected)
        assertEquals(9L, partial.acceptedRevision)
        assertTrue(service.registerManifest(project, emptyList(), "sobuu", 9).stale)
    }

    @Test
    fun `SDK restore cannot replace a historical snapshot from another namespace`() {
        val (repo, project) = freshRepo()
        val service = FunnelRegistrationService(repo)
        service.registerManifest(project, listOf(definition("retired")), "first", 8)
        assertTrue(repo.archive(project, "retired"))
        val changed = definition("retired", threeStepReplacement())
        val outcome = service.registerManifest(project, listOf(changed), "other", 8)
        assertTrue("retired" in outcome.result.rejected)
        assertEquals(8L, outcome.acceptedRevision)
        assertEquals(null, repo.findByKey(project, "retired"))
        assertEquals(2, repo.history(project, "retired").single().steps.size)
    }

    @Test
    fun `registers a brand-new funnel with source sdk`() {
        val (repo, pid) = freshRepo()
        val service = FunnelRegistrationService(repo)

        val result = service.register(pid, listOf(definition()))

        assertEquals(listOf("signup"), result.registered)
        assertTrue(result.skippedLocked.isEmpty())
        assertTrue(result.rejected.isEmpty())
        val stored = repo.findByKey(pid, "signup")!!
        assertEquals("sdk", stored.source)
        assertEquals(false, stored.locked)
    }

    @Test
    fun `manifest revision is used for each SDK funnel regardless of prior definition revisions`() {
        val (repo, pid) = freshRepo()
        val service = FunnelRegistrationService(repo)
        service.register(pid, listOf(definition(), definition(key = "other")))
        service.register(pid, listOf(definition(steps = threeStepReplacement())))

        val result = service.register(pid, listOf(definition(), definition(key = "other")), sdkRevision = 6)

        assertEquals(listOf("signup", "other"), result.registered)
        assertEquals(6, repo.findByKey(pid, "signup")!!.revision)
        assertEquals(6, repo.findByKey(pid, "other")!!.revision)
        assertEquals(2, repo.findRevision(pid, "signup", 6)!!.steps.size)
    }

    @Test
    fun `re-registering an identical definition is idempotent`() {
        val (repo, pid) = freshRepo()
        val service = FunnelRegistrationService(repo)

        service.register(pid, listOf(definition()))
        val second = service.register(pid, listOf(definition()))

        assertEquals(listOf("signup"), second.registered)
        assertEquals(1, repo.countActive(pid))
        val stored = repo.findByKey(pid, "signup")!!
        assertEquals(2, stored.steps.size)
    }

    private fun threeStepReplacement() = listOf(
        FunnelStepDefinition(key = "start", event = "onboarding_started"),
        FunnelStepDefinition(key = "middle", event = "onboarding_step_2"),
        FunnelStepDefinition(key = "done", event = "onboarded"),
    )

    @Test
    fun `re-registering with changed steps updates the definition`() {
        val (repo, pid) = freshRepo()
        val service = FunnelRegistrationService(repo)
        service.register(pid, listOf(definition()))

        val changed = definition(steps = threeStepReplacement())
        service.register(pid, listOf(changed))

        val stored = repo.findByKey(pid, "signup")!!
        assertEquals(3, stored.steps.size)
        assertEquals("onboarded", stored.steps[2].event)
    }

    @Test
    fun `skips a funnel that was locked by a dashboard edit`() {
        val (repo, pid) = freshRepo()
        repo.create(pid, definition().copy(source = "dashboard", locked = true))
        val service = FunnelRegistrationService(repo)

        val changed = definition(steps = threeStepReplacement())
        val result = service.register(pid, listOf(changed))

        assertTrue(result.registered.isEmpty())
        assertEquals(listOf("signup"), result.skippedLocked)
        // Unchanged — the locked dashboard edit was not overwritten.
        val stored = repo.findByKey(pid, "signup")!!
        assertEquals(2, stored.steps.size)
        assertEquals("dashboard", stored.source)
    }

    @Test
    fun `rejects an individually invalid funnel but registers the rest of the batch`() {
        val (repo, pid) = freshRepo()
        val service = FunnelRegistrationService(repo)

        val bad = definition(key = "Bad Key")
        val good = definition(key = "ok")
        val result = service.register(pid, listOf(bad, good))

        assertEquals(listOf("ok"), result.registered)
        assertTrue(result.rejected.containsKey("Bad Key"))
    }

    @Test
    fun `rejects a new funnel that would exceed the per-project cap`() {
        val (repo, pid) = freshRepo()
        repeat(20) { i -> repo.create(pid, definition(key = "existing-$i")) }
        val service = FunnelRegistrationService(repo)

        val result = service.register(pid, listOf(definition(key = "one-too-many")))

        assertTrue(result.registered.isEmpty())
        assertTrue(result.rejected.containsKey("one-too-many"))
        assertEquals(20, repo.countActive(pid))
    }

    @Test
    fun `updating an existing funnel does not count against its own cap slot`() {
        val (repo, pid) = freshRepo()
        repeat(19) { i -> repo.create(pid, definition(key = "existing-$i")) }
        repo.create(pid, definition(key = "signup"))
        val service = FunnelRegistrationService(repo)

        // 20 funnels already exist, including "signup" itself — re-registering it must not
        // be rejected as if it were a 21st funnel.
        val result = service.register(pid, listOf(definition(key = "signup")))

        assertEquals(listOf("signup"), result.registered)
    }
}
