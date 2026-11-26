package com.quietmetrix.server.experiments

import com.quietmetrix.server.persistence.ExperimentKeyReservedException
import com.quietmetrix.server.persistence.ExperimentRecord
import com.quietmetrix.server.persistence.ExperimentRepository
import com.quietmetrix.server.persistence.ExperimentUpdate
import com.quietmetrix.server.persistence.ProjectRepository
import com.quietmetrix.server.ratelimit.QuotaEnforcer

/** The result of one [ExperimentService] operation: either a value, or an HTTP-shaped error. */
sealed class ExperimentOutcome<out T> {
    data class Ok<out T>(val value: T) : ExperimentOutcome<T>()
    data class Error(val status: Int, val code: String, val message: String) : ExperimentOutcome<Nothing>()
}

/** `list()` result: the project's experiments plus its current plan limit (null = unlimited). */
data class ExperimentListResult(val experiments: List<ExperimentRecord>, val limit: Int?)

/**
 * Orchestrates experiment CRUD: validation ([ExperimentValidation]), status-transition and
 * field-editability rules ([ExperimentStatus]), and the free-plan quota
 * ([QuotaEnforcer.experimentLimit]) — kept separate from [ExperimentRepository] (pure
 * persistence) and from the HTTP routes (thin request/response mapping only), so every rule
 * here is testable without standing up a server.
 */
class ExperimentService(
    private val repo: ExperimentRepository,
    private val projectRepo: ProjectRepository,
    private val quotaEnforcer: QuotaEnforcer?,
    private val isCloud: Boolean,
) {

    private fun planIdFor(projectId: Long): String? =
        projectRepo.findById(projectId)?.get("planId") as? String

    /** All of the project's experiments, newest first, with the plan's current limit. */
    fun list(projectId: Long): ExperimentListResult {
        val limit = quotaEnforcer?.experimentLimit(planIdFor(projectId), isCloud)
        return ExperimentListResult(repo.listForProject(projectId), limit)
    }

    /** Active tests and shipped rollouts, projected by toConfigDto for the SDK endpoint. */
    fun activeConfig(projectId: Long): List<ExperimentRecord> = repo.listActive(projectId)

    fun create(projectId: Long, request: CreateExperimentRequest, createdBy: String? = null, creationSource: String? = null): ExperimentOutcome<ExperimentRecord> {
        val definition = ExperimentDefinition(
            experimentKey = request.key,
            name = request.name,
            screen = request.screen?.trim()?.ifBlank { null },
            description = request.description?.trim()?.ifBlank { null },
            trafficPercent = request.trafficPercent ?: 100,
            variants = request.variants ?: DEFAULT_VARIANTS,
            countries = ExperimentValidation.normalizeCountries(request.countries),
            mode = request.mode ?: "legacy",
            placementKey = request.placementKey?.trim()?.ifBlank { null },
            revision = if (request.mode == null || request.mode == "legacy") 0 else 1,
            bPercent = request.bPercent ?: request.variants?.takeIf { it.size == 2 }?.get(1)?.weight,
            languages = normalizeLanguages(request.languages),
            matchMode = request.matchMode?.lowercase() ?: "all",
            goalEvent = request.goalEvent?.trim()?.ifBlank { null },
            goalLabel = request.goalLabel?.trim()?.ifBlank { null },
            iconKey = request.iconKey?.trim()?.ifBlank { null },
        )

        val errors = ExperimentValidation.validate(definition)
        if (errors.isNotEmpty()) {
            return ExperimentOutcome.Error(400, "schema_violation", errors.joinToString("; "))
        }
        val v2Errors = validateV2(definition)
        if (v2Errors.isNotEmpty()) return ExperimentOutcome.Error(400, "schema_violation", v2Errors.joinToString("; "))

        if (repo.findByKey(projectId, definition.experimentKey) != null) {
            return ExperimentOutcome.Error(409, "experiment_exists", "An experiment with this key already exists")
        }

        if (repo.isKeyReserved(projectId, definition.experimentKey)) {
            return ExperimentOutcome.Error(409, "experiment_key_retired", "This key belongs to a deleted experiment; choose a new key")
        }
        val limit = quotaEnforcer?.experimentLimit(planIdFor(projectId), isCloud)
        if (limit != null && repo.countNonEnded(projectId) >= limit) {
            return ExperimentOutcome.Error(
                403,
                "experiment_limit_reached",
                "You have reached the maximum number of experiments allowed for your plan.",
            )
        }

        return try { ExperimentOutcome.Ok(repo.create(projectId, definition, createdBy, creationSource)) }
        catch (_: ExperimentKeyReservedException) { ExperimentOutcome.Error(409, "experiment_key_retired", "This key was already used; choose a new key") }
    }

    fun update(projectId: Long, experimentKey: String, request: UpdateExperimentRequest, actor: String? = null): ExperimentOutcome<ExperimentRecord> =
        repo.withLockedExperiment(projectId, experimentKey) { updateLocked(projectId, experimentKey, request, actor) }

    private fun updateLocked(projectId: Long, experimentKey: String, request: UpdateExperimentRequest, actor: String?): ExperimentOutcome<ExperimentRecord> {
        val existing = repo.findByKey(projectId, experimentKey)
            ?: return ExperimentOutcome.Error(404, "not_found", "Experiment not found")

        if (request.expectedRevision != null && request.expectedRevision != existing.revision)
            return ExperimentOutcome.Error(409, "stale_revision", "Experiment changed; refresh before retrying")
        if (request.action != null) {
            val terminal = existing.status in setOf("ended", "shipped", "closed")
            if (!terminal) return ExperimentOutcome.Error(409, "not_editable", "Finish the experiment first")
            val changes = when (request.action) {
                "archive" -> ExperimentUpdate(archived = true)
                "restore" -> ExperimentUpdate(archived = false)
                "rerun" -> ExperimentUpdate(status = "draft", archived = false, resetRun = true,
                    revision = existing.revision + 1, runNumber = existing.runNumber + 1, configSchema = 3,
                    history = existing.history + existing.periodSnapshot())
                else -> return ExperimentOutcome.Error(400, "invalid_action", "Unknown experiment action")
            }
            val updated = repo.update(projectId, experimentKey, changes.copy(expectedStatus = existing.status, expectedRevision = existing.revision,
                activityEntry = ExperimentActivityDto(request.action, java.time.LocalDateTime.now().toString(), actor, changes.revision ?: existing.revision, changes.runNumber ?: existing.runNumber)))
                ?: return ExperimentOutcome.Error(409, "stale_revision", "Experiment changed; refresh before retrying")
            return ExperimentOutcome.Ok(updated)
        }
        if (existing.archived) return ExperimentOutcome.Error(409, "not_editable", "Restore the experiment first")
        if (existing.status in setOf("shipped", "closed")) {
            return ExperimentOutcome.Error(409, "not_editable", "Resolved experiments are immutable")
        }

        if (request.status != null && !ExperimentStatus.canTransition(existing.status, request.status)) {
            return ExperimentOutcome.Error(409, "invalid_transition", "Cannot move from ${existing.status} to ${request.status}")
        }

        if ((request.status == "shipped" && request.selectedVariant !in existing.variants.map { it.name }) ||
            (request.selectedVariant != null && request.status != "shipped")) {
            return ExperimentOutcome.Error(400, "schema_violation", "Shipping requires a declared selected_variant; other transitions cannot select one")
        }

        val editable = ExperimentStatus.editableFields(existing.status)
        val requestedFieldEdits = buildList {
            if (request.name != null) add("name")
            if (request.screen != null) add("screen")
            if (request.description != null) add("description")
            if (request.trafficPercent != null) add("traffic_percent")
            if (request.variants != null) add("variants")
            if (request.countries != null) add("countries")
            if (request.mode != null) add("mode")
            if (request.placementKey != null) add("placement_key")
            if (request.bPercent != null) add("b_percent")
            if (request.languages != null) add("languages")
            if (request.matchMode != null) add("match_mode")
            if (request.goalEvent != null) add("goal_event")
            if (request.goalLabel != null) add("goal_label")
            if (request.iconKey != null) add("icon_key")
        }
        val disallowed = requestedFieldEdits.filterNot { it in editable }
        if (disallowed.isNotEmpty()) {
            return ExperimentOutcome.Error(409, "not_editable", "Cannot edit ${disallowed.joinToString(", ")} while ${existing.status}")
        }

        // Old clients send only IDs and weights. Preserve optional metadata they cannot edit.
        val requestedVariants = request.variants?.map { variant ->
            val previous = existing.variants.find { it.name == variant.name }
            variant.copy(label = variant.label ?: previous?.label, description = variant.description ?: previous?.description)
        }
        val mergedDefinition = ExperimentDefinition(
            experimentKey = existing.experimentKey,
            name = request.name ?: existing.name,
            screen = (request.screen ?: existing.screen)?.ifBlank { null },
            description = (request.description ?: existing.description)?.trim()?.ifBlank { null },
            trafficPercent = request.trafficPercent ?: existing.trafficPercent,
            variants = requestedVariants ?: existing.variants,
            countries = if (request.countries != null) ExperimentValidation.normalizeCountries(request.countries) else existing.countries,
            mode = request.mode ?: existing.mode,
            placementKey = request.placementKey ?: existing.placementKey,
            revision = existing.revision,
            bPercent = request.bPercent ?: request.variants?.takeIf { it.size == 2 }?.get(1)?.weight ?: existing.bPercent,
            languages = if (request.languages != null) normalizeLanguages(request.languages) else existing.languages,
            matchMode = request.matchMode?.lowercase() ?: existing.matchMode,
            goalEvent = if (request.goalEvent != null) request.goalEvent.trim().ifBlank { null } else existing.goalEvent,
            goalLabel = request.goalLabel ?: existing.goalLabel,
            iconKey = request.iconKey ?: existing.iconKey,
        )
        val errors = ExperimentValidation.validate(mergedDefinition)
        if (errors.isNotEmpty()) {
            return ExperimentOutcome.Error(400, "schema_violation", errors.joinToString("; "))
        }
        val v2Errors = validateV2(mergedDefinition)
        if (v2Errors.isNotEmpty()) return ExperimentOutcome.Error(400, "schema_violation", v2Errors.joinToString("; "))

        val newPeriod = existing.status in setOf("active", "paused") &&
            (mergedDefinition.variants.map { it.name to it.weight } != existing.variants.map { it.name to it.weight } || mergedDefinition.trafficPercent != existing.trafficPercent)
        if (newPeriod && request.variants != null && request.variants.map { it.name } != existing.variants.map { it.name })
            return ExperimentOutcome.Error(409, "not_editable", "Change variant names or count in a draft or rerun")
        val nextRevision = if (newPeriod) existing.revision + 1 else if (mergedDefinition.variants.size > 2) maxOf(1, existing.revision) else if (existing.status == "draft" && existing.mode == "legacy" && mergedDefinition.mode != "legacy") 1 else existing.revision
        val updated = repo.update(
            projectId,
            experimentKey,
            ExperimentUpdate(
                activityEntry = ExperimentActivityDto(
                    when {
                        request.status == "active" -> if (existing.status == "paused") "resumed" else "started"
                        request.status != null -> when (request.status) { "paused" -> "paused"; "ended" -> "ended"; "shipped" -> "shipped"; else -> "closed" }
                        newPeriod -> "distribution_updated"
                        request.variants != null -> "variants_updated"
                        else -> "details_updated"
                    }, java.time.LocalDateTime.now().toString(), actor, nextRevision, existing.runNumber,
                    request.selectedVariant,
                ),
                goalLabel = request.goalLabel?.trim(),
                name = request.name,
                screen = request.screen,
                description = request.description?.trim(),
                trafficPercent = request.trafficPercent,
                variants = requestedVariants,
                countries = if (request.countries != null) ExperimentValidation.normalizeCountries(request.countries) ?: emptyList() else null,
                status = request.status,
                selectedVariant = request.selectedVariant,
                expectedStatus = existing.status,
                mode = request.mode,
                placementKey = request.placementKey?.trim(),
                bPercent = if (request.variants != null) mergedDefinition.bPercent else request.bPercent,
                languages = if (request.languages != null) normalizeLanguages(request.languages) ?: emptyList() else null,
                matchMode = request.matchMode?.lowercase(),
                goalEvent = request.goalEvent?.trim(),
                iconKey = request.iconKey?.trim(),
                expectedRevision = existing.revision,
                history = if (newPeriod) existing.history + existing.periodSnapshot() else null,
                configSchema = if (newPeriod || mergedDefinition.variants.size > 2 || (mergedDefinition.trafficPercent < 100 && mergedDefinition.mode != "legacy")) 3 else null,
                revision = nextRevision,
            ),
        ) ?: return ExperimentOutcome.Error(409, "invalid_transition", "Experiment changed; refresh before retrying")

        return ExperimentOutcome.Ok(updated)
    }

    private fun validateV2(definition: ExperimentDefinition): List<String> = buildList {
        if (definition.mode !in setOf("legacy", "visibility", "variants")) add("mode must be legacy, visibility, or variants")
        if (definition.mode != "legacy" && definition.variants.size == 2 && definition.bPercent !in 0..100) add("b_percent must be between 0 and 100")
        if (definition.mode != "legacy" && definition.bPercent != null && definition.variants.size == 2 &&
            (definition.variants[0].weight != 100 - definition.bPercent || definition.variants[1].weight != definition.bPercent)) {
            add("variant weights must match b_percent (A = 100 - B, B = b_percent)")
        }
        if (definition.matchMode !in setOf("all", "any")) add("match_mode must be all or any")
        if (definition.mode != "legacy" && definition.placementKey.isNullOrBlank()) add("placement_key is required for v2 experiments")
        if ((definition.goalEvent?.length ?: 0) > 64) add("goal_event must be at most 64 characters")
        if (definition.goalEvent != null && !definition.goalEvent.matches(Regex("^[A-Za-z][A-Za-z0-9_.-]{0,63}$"))) add("goal_event must be a valid event key")
        if (definition.languages?.any { !it.matches(Regex("^[a-z]{2,3}$")) } == true) add("languages must contain normalized primary language codes")
    }

    private fun normalizeLanguages(values: List<String>?): List<String>? = values
        ?.map { it.trim().substringBefore('-').lowercase() }
        ?.distinct()?.sorted()?.takeIf { it.isNotEmpty() }

    fun delete(projectId: Long, experimentKey: String): ExperimentOutcome<Unit> {
        val existing = repo.findByKey(projectId, experimentKey)
            ?: return ExperimentOutcome.Error(404, "not_found", "Experiment not found")
        if (existing.status !in setOf("draft", "ended", "shipped", "closed")) {
            return ExperimentOutcome.Error(409, "not_editable", "Finish the experiment before deleting it")
        }
        if (!repo.deleteDraft(projectId, experimentKey)) return ExperimentOutcome.Error(409, "invalid_transition", "Experiment changed; refresh before retrying")
        return ExperimentOutcome.Ok(Unit)
    }
}

fun ExperimentRecord.periodSnapshot() = ExperimentPeriodDto(revision, runNumber, status, variants, startedAt, endedAt ?: java.time.LocalDateTime.now().toString(), configSchema, selectedVariant, trafficPercent, countries, languages, mode, placementKey, matchMode, goalEvent, goalLabel)
