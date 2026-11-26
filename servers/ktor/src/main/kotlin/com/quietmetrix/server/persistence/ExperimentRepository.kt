package com.quietmetrix.server.persistence

import com.quietmetrix.server.experiments.ExperimentActivityDto
import com.quietmetrix.server.experiments.ExperimentDefinition
import com.quietmetrix.server.experiments.ExperimentPeriodDto
import com.quietmetrix.server.experiments.VariantSpec
import com.quietmetrix.server.persistence.tables.CounterCellsV2
import com.quietmetrix.server.persistence.tables.Counters
import com.quietmetrix.server.persistence.tables.ExperimentKeys
import com.quietmetrix.server.persistence.tables.Experiments
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.sql.SQLException
import java.time.LocalDateTime

class ExperimentKeyReservedException : IllegalStateException("Experiment key was already used")

/** A stored experiment definition, decoded from its row. */
data class ExperimentRecord(
    val experimentKey: String,
    val name: String,
    val screen: String?,
    val status: String,
    val trafficPercent: Int,
    val variants: List<VariantSpec>,
    val countries: List<String>?,
    val createdBy: String? = null,
    val creationSource: String? = null,
    val createdAt: String,
    val updatedAt: String,
    val startedAt: String?,
    val endedAt: String?,
    val selectedVariant: String? = null,
    val mode: String = "legacy",
    val placementKey: String? = null,
    val revision: Int = 0,
    val bPercent: Int? = null,
    val languages: List<String>? = null,
    val matchMode: String = "all",
    val goalEvent: String? = null,
    val goalLabel: String? = null,
    val iconKey: String? = null,
    val description: String? = null,
    val runNumber: Int = 1, val archived: Boolean = false,
    val history: List<ExperimentPeriodDto> = emptyList(), val configSchema: Int = 2,
    val activity: List<ExperimentActivityDto> = emptyList(),
)

/** Fields a [ExperimentRepository.update] call may change; a null field leaves it unchanged. */
data class ExperimentUpdate(
    val name: String? = null,
    val screen: String? = null,
    val trafficPercent: Int? = null,
    val variants: List<VariantSpec>? = null,
    val countries: List<String>? = null,
    val status: String? = null,
    val selectedVariant: String? = null,
    val expectedStatus: String? = null,
    val mode: String? = null,
    val placementKey: String? = null,
    val revision: Int? = null,
    val bPercent: Int? = null,
    val languages: List<String>? = null,
    val matchMode: String? = null,
    val goalEvent: String? = null,
    val goalLabel: String? = null,
    val iconKey: String? = null,
    val description: String? = null,
    val expectedRevision: Int? = null, val runNumber: Int? = null, val archived: Boolean? = null,
    val history: List<ExperimentPeriodDto>? = null, val configSchema: Int? = null,
    val resetRun: Boolean = false,
    val activityEntry: ExperimentActivityDto? = null,
)

/**
 * Persists A/B testing experiment definitions. The server never learns which device was
 * assigned which variant — this only stores what an operator configured (see
 * [com.quietmetrix.server.experiments.ExperimentDefinition]).
 */
class ExperimentRepository(private val database: Database) {

    private val json = Json { ignoreUnknownKeys = true }

    /** Serialize validation, metadata preservation and persistence against the same definition. */
    fun <T> withLockedExperiment(projectId: Long, experimentKey: String, operation: () -> T): T = transaction(database) {
        Experiments.selectAll().where { (Experiments.projectId eq projectId) and (Experiments.experimentKey eq experimentKey) }
            .forUpdate().toList()
        operation()
    }


    /** Creates a `draft` experiment. Caller must have already validated [definition]. */
    fun create(projectId: Long, definition: ExperimentDefinition, createdBy: String? = null, creationSource: String? = null): ExperimentRecord {
        val now = LocalDateTime.now()
        try { transaction(database) {
            ExperimentKeys.insert {
                it[this.projectId] = projectId
                it[experimentKey] = definition.experimentKey
            }
            Experiments.insert {
                it[this.projectId] = projectId
                it[experimentKey] = definition.experimentKey
                it[name] = definition.name
                it[screen] = definition.screen
                it[description] = definition.description
                it[status] = "draft"
                it[configSchema] = if (definition.variants.size > 2 || (definition.trafficPercent < 100 && definition.mode != "legacy")) 3 else 2
                it[trafficPercent] = definition.trafficPercent
                it[variants] = json.encodeToString(definition.variants)
                it[countries] = definition.countries?.let { c -> json.encodeToString(c) }
                it[mode] = definition.mode
                it[placementKey] = definition.placementKey
                it[revision] = if (definition.variants.size > 2 || (definition.trafficPercent < 100 && definition.mode != "legacy")) 1 else definition.revision
                it[bPercent] = definition.bPercent
                it[languages] = definition.languages?.let(json::encodeToString)
                it[matchMode] = definition.matchMode
                it[goalLabel] = definition.goalLabel
                it[activity] = json.encodeToString(listOf(ExperimentActivityDto("created", now.toString(), createdBy,
                    if (definition.variants.size > 2 || (definition.trafficPercent < 100 && definition.mode != "legacy")) 1 else definition.revision)))
                it[goalEvent] = definition.goalEvent
                it[iconKey] = definition.iconKey
                it[Experiments.createdBy] = createdBy
                it[Experiments.creationSource] = creationSource
                it[createdAt] = now
                it[updatedAt] = now
            }
        }
        } catch (e: SQLException) {
            if (e.sqlState == "23505" || (e.sqlState == "23000" && e.errorCode == 1062)) throw ExperimentKeyReservedException()
            throw e
        }
        return findByKey(projectId, definition.experimentKey)!!
    }

    fun isKeyReserved(projectId: Long, experimentKey: String): Boolean = transaction(database) {
        ExperimentKeys.selectAll().where { (ExperimentKeys.projectId eq projectId) and (ExperimentKeys.experimentKey eq experimentKey) }.limit(1).any()
    }

    fun findByKey(projectId: Long, experimentKey: String): ExperimentRecord? = transaction(database) {
        Experiments.selectAll()
            .where { (Experiments.projectId eq projectId) and (Experiments.experimentKey eq experimentKey) }
            .limit(1)
            .map(::rowToRecord)
            .singleOrNull()
    }

    fun listForProject(projectId: Long): List<ExperimentRecord> = transaction(database) {
        Experiments.selectAll()
            .where { Experiments.projectId eq projectId }
            .orderBy(Experiments.createdAt, SortOrder.DESC)
            .map(::rowToRecord)
    }

    /** Config readers include live tests and persisted rollouts. */
    fun listActive(projectId: Long): List<ExperimentRecord> = transaction(database) {
        Experiments.selectAll()
            .where { (Experiments.projectId eq projectId) and (Experiments.status inList listOf("active", "shipped", "draft")) }
            .orderBy(Experiments.createdAt, SortOrder.DESC)
            .map(::rowToRecord).mapNotNull { current ->
                if (current.status != "draft") current else current.history.lastOrNull()?.takeIf { it.status == "shipped" }?.let { period ->
                    current.copy(status = "shipped", revision = period.revision, runNumber = period.runNumber,
                        variants = period.variants, selectedVariant = period.selectedVariant,
                        trafficPercent = period.trafficPercent, countries = period.countries, languages = period.languages,
                        mode = period.mode, placementKey = period.placementKey, matchMode = period.matchMode,
                        goalEvent = period.goalEvent, configSchema = period.configSchema)
                }
            }
    }

    /** Non-ended experiments (draft+active+paused) — what counts against the free-plan limit. */
    fun countNonEnded(projectId: Long): Long = transaction(database) {
        Experiments.selectAll()
            .where { (Experiments.projectId eq projectId) and (Experiments.status inList listOf("draft", "active", "paused")) }
            .count()
    }

    /**
     * Partial update. Sets `started_at` the first time [ExperimentUpdate.status] becomes
     * "active" (never overwrites an existing value), and `ended_at` when it becomes "ended".
     * Returns null if missing or the guarded prior status changed; terminal resolution preserves an existing ended_at.
     */
    fun update(projectId: Long, experimentKey: String, changes: ExperimentUpdate): ExperimentRecord? {
        val changed = transaction(database) {
            val existing = Experiments.selectAll().where { (Experiments.projectId eq projectId) and (Experiments.experimentKey eq experimentKey) }
                .forUpdate().singleOrNull()?.let(::rowToRecord) ?: return@transaction 0
            Experiments.update({
                (Experiments.projectId eq projectId) and (Experiments.experimentKey eq experimentKey) and
                    (Experiments.status eq (changes.expectedStatus ?: existing.status)) and
                    (Experiments.revision eq (changes.expectedRevision ?: existing.revision))
            }) {
                if (changes.runNumber != null) it[runNumber] = changes.runNumber
                if (changes.archived != null) it[archived] = changes.archived
                if (changes.history != null) it[history] = json.encodeToString(changes.history)
                if (changes.configSchema != null) it[configSchema] = changes.configSchema
                if (changes.resetRun) { it[startedAt] = null; it[endedAt] = null; it[selectedVariant] = null }
                if (changes.revision != null && changes.revision != existing.revision && !changes.resetRun) it[startedAt] = LocalDateTime.now()
                changes.activityEntry?.let { entry -> it[activity] = json.encodeToString(existing.activity + entry) }
                if (changes.goalLabel != null) it[goalLabel] = changes.goalLabel.ifBlank { null }
                if (changes.name != null) it[name] = changes.name
                if (changes.description != null) it[description] = changes.description.ifBlank { null }
                if (changes.screen != null) it[screen] = changes.screen.ifBlank { null }
                if (changes.trafficPercent != null) it[trafficPercent] = changes.trafficPercent
                if (changes.variants != null) it[variants] = json.encodeToString(changes.variants)
                if (changes.countries != null) {
                    it[countries] = changes.countries.takeIf { c -> c.isNotEmpty() }?.let { c -> json.encodeToString(c) }
                }
                if (changes.mode != null) it[mode] = changes.mode
                if (changes.placementKey != null) it[placementKey] = changes.placementKey
                if (changes.revision != null) it[revision] = changes.revision
                if (changes.bPercent != null) it[bPercent] = changes.bPercent
                if (changes.languages != null) it[languages] = changes.languages.takeIf { c -> c.isNotEmpty() }?.let(json::encodeToString)
                if (changes.matchMode != null) it[matchMode] = changes.matchMode
                if (changes.goalEvent != null) it[goalEvent] = changes.goalEvent.ifBlank { null }
                if (changes.iconKey != null) it[iconKey] = changes.iconKey
                if (changes.selectedVariant != null) it[selectedVariant] = changes.selectedVariant
                if (changes.status != null) {
                    it[status] = changes.status
                    if (changes.status == "active" && existing.startedAt == null) it[startedAt] = LocalDateTime.now()
                    if (changes.status in setOf("ended", "shipped", "closed") && existing.endedAt == null) it[endedAt] = LocalDateTime.now()
                }
                it[updatedAt] = LocalDateTime.now()
            }
        }
        return if (changed > 0) findByKey(projectId, experimentKey) else null
    }

    /** Hard-deletes a `draft` experiment. Returns false if it doesn't exist or isn't a draft. */
    fun deleteDraft(projectId: Long, experimentKey: String): Boolean = transaction(database) {
        val removed = Experiments.deleteWhere(limit = null) {
            (Experiments.projectId eq projectId) and (Experiments.experimentKey eq experimentKey) and (Experiments.status inList listOf("draft", "ended", "shipped", "closed"))
        } > 0
        if (removed) {
            val hashes = Counters.selectAll().where { (Counters.projectId eq projectId) and (Counters.metric eq "experiment") }
                .filter { runCatching { json.decodeFromString<Map<String, String>>(it[Counters.dims])["exp"] == experimentKey }.getOrDefault(false) }
                .map { it[Counters.dimsHash] }.distinct()
            if (hashes.isNotEmpty()) Counters.deleteWhere { (Counters.projectId eq projectId) and (Counters.dimsHash inList hashes) }
            val v2Hashes = CounterCellsV2.selectAll().where { (CounterCellsV2.projectId eq projectId) and
                (CounterCellsV2.metric inList listOf("experiment_exposure_v2", "experiment_goal_v2")) }
                .filter { runCatching { json.decodeFromString<Map<String, String>>(it[CounterCellsV2.dims])["exp"] == experimentKey }.getOrDefault(false) }
                .map { it[CounterCellsV2.dimsHash] }.distinct()
            if (v2Hashes.isNotEmpty()) CounterCellsV2.deleteWhere { (CounterCellsV2.projectId eq projectId) and (CounterCellsV2.dimsHash inList v2Hashes) }
        }
        removed
    }

    private fun rowToRecord(row: ResultRow) = ExperimentRecord(
        runNumber = row[Experiments.runNumber], archived = row[Experiments.archived],
        history = json.decodeFromString(row[Experiments.history]), configSchema = row[Experiments.configSchema],
        experimentKey = row[Experiments.experimentKey],
        name = row[Experiments.name],
        screen = row[Experiments.screen],
        description = row[Experiments.description],
        status = row[Experiments.status],
        trafficPercent = row[Experiments.trafficPercent],
        variants = json.decodeFromString(row[Experiments.variants]),
        countries = row[Experiments.countries]?.let { json.decodeFromString(it) },
        createdAt = row[Experiments.createdAt].toString(),
        updatedAt = row[Experiments.updatedAt].toString(),
        startedAt = row[Experiments.startedAt]?.toString(),
        endedAt = row[Experiments.endedAt]?.toString(),
        selectedVariant = row[Experiments.selectedVariant],
        mode = row[Experiments.mode],
        placementKey = row[Experiments.placementKey],
        revision = row[Experiments.revision],
        bPercent = row[Experiments.bPercent],
        languages = row[Experiments.languages]?.let { json.decodeFromString(it) },
        matchMode = row[Experiments.matchMode],
        goalEvent = row[Experiments.goalEvent],
        goalLabel = row[Experiments.goalLabel],
        activity = row[Experiments.activity]?.let { json.decodeFromString(it) } ?: emptyList(),
        iconKey = row[Experiments.iconKey],
        createdBy = row[Experiments.createdBy],
        creationSource = row[Experiments.creationSource],
    )
}
