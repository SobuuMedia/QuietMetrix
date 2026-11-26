package com.quietmetrix.server.experiments

import com.quietmetrix.server.persistence.ExperimentRecord
import com.quietmetrix.server.persistence.ExperimentRepository
import com.quietmetrix.server.persistence.ProjectRepository
import com.quietmetrix.server.persistence.UserRepository
import com.quietmetrix.server.persistence.tables.CounterCellsV2
import com.quietmetrix.server.persistence.tables.Counters
import com.quietmetrix.server.persistence.tables.ExperimentKeys
import com.quietmetrix.server.persistence.tables.Experiments
import com.quietmetrix.server.persistence.tables.Projects
import com.quietmetrix.server.persistence.tables.Users
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExperimentEditorMetadataTest {
    private fun fixture(): Pair<ExperimentService, Pair<Long, ExperimentRepository>> {
        val db = Database.connect("jdbc:h2:mem:editor_${java.util.UUID.randomUUID()};DB_CLOSE_DELAY=-1", "org.h2.Driver", "sa", "")
        transaction(db) { SchemaUtils.create(Users, Projects, Experiments, ExperimentKeys, Counters, CounterCellsV2) }
        val user = UserRepository(db).create("editor@example.com", "password123")
        val projects = ProjectRepository(db)
        val key = projects.create("Editor", null, 1L)
        val pid = projects.validateApiKey(key)!!
        val repo = ExperimentRepository(db)
        return ExperimentService(repo, projects, null, false) to (pid to repo)
    }

    @Test fun `metadata edits keep assignments and legacy edits preserve labels`() {
        val (service, data) = fixture(); val (pid, repo) = data
        val created = assertIs<ExperimentOutcome.Ok<ExperimentRecord>>(service.create(pid, CreateExperimentRequest("editor", "Friendly experiment", goalLabel = "Books added",
            variants = listOf(VariantSpec("a", 50, "Original", "Current experience"), VariantSpec("b", 50, "Improved", "New experience"))), "operator")).value
        assertEquals("created", created.activity.single().action)
        assertEquals("operator", created.activity.single().actor)
        service.update(pid, "editor", UpdateExperimentRequest(status = "active"), "operator")
        val renamed = assertIs<ExperimentOutcome.Ok<ExperimentRecord>>(service.update(pid, "editor", UpdateExperimentRequest(
            variants = listOf(VariantSpec("a", 50, "New label"), VariantSpec("b", 50))), "editor2")).value
        assertEquals(created.revision, renamed.revision)
        assertTrue(renamed.history.isEmpty())
        assertEquals("New label", renamed.variants[0].label)
        assertEquals("Current experience", renamed.variants[0].description)
        assertEquals("Improved", renamed.variants[1].label)
        assertEquals("variants_updated", renamed.activity.last().action)
        val allocated = assertIs<ExperimentOutcome.Ok<ExperimentRecord>>(service.update(pid, "editor", UpdateExperimentRequest(
            variants = listOf(VariantSpec("a", 60), VariantSpec("b", 40)), expectedRevision = renamed.revision), "operator")).value
        assertEquals(renamed.revision + 1, allocated.revision)
        assertEquals("New label", allocated.variants[0].label)
        assertEquals("New label", allocated.history.single().variants[0].label)
        assertEquals("Books added", allocated.history.single().goalLabel)
        assertEquals("distribution_updated", allocated.activity.last().action)
        val cleared = assertIs<ExperimentOutcome.Ok<ExperimentRecord>>(service.update(pid, "editor", UpdateExperimentRequest(
            variants = listOf(VariantSpec("a", 60, "", ""), VariantSpec("b", 40))), "operator")).value
        assertEquals(allocated.revision, cleared.revision)
        assertEquals("", cleared.variants[0].label)
        assertEquals("a", cleared.toConfigV3Dto().variants[0].label)
        val before = cleared.activity.size
        assertIs<ExperimentOutcome.Error>(service.update(pid, "editor", UpdateExperimentRequest(name = "stale", expectedRevision = allocated.revision - 1)))
        assertEquals(before, repo.findByKey(pid, "editor")!!.activity.size)
    }

    @Test fun `draft goal can clear while terminal definitions stay immutable`() {
        val (service, data) = fixture(); val (pid, _) = data
        service.create(pid, CreateExperimentRequest("goal", "Goal", goalEvent = "book_added", goalLabel = "Books added"))
        val cleared = assertIs<ExperimentOutcome.Ok<ExperimentRecord>>(service.update(pid, "goal", UpdateExperimentRequest(goalEvent = "", goalLabel = ""))).value
        assertNull(cleared.goalEvent); assertNull(cleared.goalLabel)
        service.update(pid, "goal", UpdateExperimentRequest(status = "active"))
        assertIs<ExperimentOutcome.Error>(service.update(pid, "goal", UpdateExperimentRequest(goalLabel = "Changed")))
        service.update(pid, "goal", UpdateExperimentRequest(status = "shipped", selectedVariant = "b"))
        assertIs<ExperimentOutcome.Error>(service.update(pid, "goal", UpdateExperimentRequest(name = "Changed")))
        val rerun = assertIs<ExperimentOutcome.Ok<ExperimentRecord>>(service.update(pid, "goal", UpdateExperimentRequest(action = "rerun"))).value
        assertEquals("rerun", rerun.activity.last().action)
        assertEquals(2, rerun.activity.last().runNumber)
        assertEquals("shipped", rerun.history.last().status)
    }

    @Test fun `optional fields decode old records and enforce metadata bounds`() {
        val variant = Json.decodeFromString<VariantSpec>("""{"name":"a","weight":50}""")
        assertNull(variant.label); assertNull(variant.description)
        val (service, data) = fixture(); val (pid, _) = data
        assertIs<ExperimentOutcome.Error>(service.create(pid, CreateExperimentRequest("invalid", "Invalid", variants = listOf(VariantSpec("a", 50, "x".repeat(101)), VariantSpec("b", 50)))))
        assertIs<ExperimentOutcome.Error>(service.create(pid, CreateExperimentRequest("invalid", "Invalid", goalLabel = "x".repeat(101))))
    }
}
