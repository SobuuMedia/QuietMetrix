package com.quietmetrix.server.routes

import com.quietmetrix.server.config.AppConfig
import com.quietmetrix.server.domain.ErrorResponse
import com.quietmetrix.server.funnels.CreateFunnelRequest
import com.quietmetrix.server.funnels.FunnelBreakdownDto
import com.quietmetrix.server.funnels.FunnelBreakdownValueDto
import com.quietmetrix.server.funnels.FunnelCounterAnalyzer
import com.quietmetrix.server.funnels.FunnelDefinition
import com.quietmetrix.server.funnels.FunnelManifestStatus
import com.quietmetrix.server.funnels.FunnelRangeDto
import com.quietmetrix.server.funnels.FunnelRegistrationService
import com.quietmetrix.server.funnels.FunnelResponse
import com.quietmetrix.server.funnels.FunnelResultsResponse
import com.quietmetrix.server.funnels.FunnelSdkConfigResponse
import com.quietmetrix.server.funnels.FunnelSdkDefinitionDto
import com.quietmetrix.server.funnels.FunnelStepCell
import com.quietmetrix.server.funnels.FunnelStepResult
import com.quietmetrix.server.funnels.FunnelStepResultDto
import com.quietmetrix.server.funnels.FunnelSummaryDto
import com.quietmetrix.server.funnels.FunnelTrendPointDto
import com.quietmetrix.server.funnels.FunnelValidation
import com.quietmetrix.server.funnels.FunnelValidationResult
import com.quietmetrix.server.funnels.FunnelsResponse
import com.quietmetrix.server.funnels.ManagedFunnelStatus
import com.quietmetrix.server.funnels.ManagedManifestRequest
import com.quietmetrix.server.funnels.ManagedManifestResult
import com.quietmetrix.server.funnels.RegisterFunnelsRequest
import com.quietmetrix.server.funnels.RegisterFunnelsResponse
import com.quietmetrix.server.funnels.UpdateFunnelRequest
import com.quietmetrix.server.persistence.AccessTokenRepository
import com.quietmetrix.server.persistence.CounterRepository
import com.quietmetrix.server.persistence.CounterV2Repository
import com.quietmetrix.server.persistence.FunnelRecord
import com.quietmetrix.server.persistence.FunnelRepository
import com.quietmetrix.server.persistence.ProjectMemberRepository
import com.quietmetrix.server.persistence.ProjectRepository
import com.quietmetrix.server.ratelimit.RateLimiter
import com.quietmetrix.server.util.clientIp
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.header
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.Routing
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import org.koin.ktor.ext.inject
import com.quietmetrix.server.util.receiveBounded as receive

private data class FunnelMutationOutcome(val record: FunnelRecord? = null, val status: HttpStatusCode, val error: ErrorResponse? = null)

fun Routing.configureFunnelRoutes() {
    val funnelRepo by inject<FunnelRepository>()
    val projectRepo by inject<ProjectRepository>()
    val memberRepo by inject<ProjectMemberRepository>()
    val registrationService by inject<FunnelRegistrationService>()
    val counterRepo by inject<CounterRepository>()
    val counterV2Repo by inject<CounterV2Repository>()
    val rateLimiter by inject<RateLimiter>()
    val accessTokenRepo by inject<AccessTokenRepository>()
    val config by inject<AppConfig>()

    /** Resolves a project and checks access for dashboard sessions and scoped PATs. */
    suspend fun ApplicationCall.resolveAccessibleProjectId(principal: ApiPrincipal): Long? {
        val projectIdStr = parameters["projectId"] ?: run {
            respond(HttpStatusCode.BadRequest, ErrorResponse("bad_request", "Missing projectId"))
            return null
        }
        val id = projectIdStr.removePrefix("proj_").toLongOrNull() ?: run {
            respond(HttpStatusCode.BadRequest, ErrorResponse("bad_request", "Invalid projectId format"))
            return null
        }
        val project = projectRepo.findById(id) ?: run {
            respond(HttpStatusCode.NotFound, ErrorResponse("not_found", "Project not found"))
            return null
        }
        val isAdmin = principal.isAdmin()
        val isOwner = project["ownerUserId"].toString() == principal.userId.toString()
        val membership = if (!isAdmin && !isOwner) memberRepo.findMembership(id, principal.userId) else null
        if (!isAdmin && !isOwner && membership == null) {
            respond(HttpStatusCode.NotFound, ErrorResponse("not_found", "Project not found"))
            return null
        }
        return id
    }

    fun FunnelStepResult.toDto() = FunnelStepResultDto(
        key = key, name = name, count = count,
        conversionFromEntry = conversionFromEntry, conversionFromPrevious = conversionFromPrevious,
        dropped = dropped, dropRate = dropRate,
        medianMsFromPrevious = medianMsFromPrevious, p90MsFromPrevious = p90MsFromPrevious,
    )

    fun FunnelRecord.toResponse() = FunnelResponse(
        funnelKey = funnelKey,
        name = name,
        description = description,
        steps = steps,
        windowSeconds = windowSeconds,
        source = source,
        locked = locked,
        countMode = countMode,
        identityScope = identityScope,
        correlationProperty = correlationProperty,
        revision = revision,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    route("/api/v1/projects/{projectId}/funnels") {
        // Read-only: accepts either a dashboard session JWT or a `qm_pat_…` token scoped
        // analytics:read. Deliberately NOT inside authenticate("auth-jwt") — see
        // resolveApiPrincipal's doc comment. Create/edit uses the opt-in management gate;
        // deletion uses the same management gate.
        get {
            val principal = resolveApiPrincipal(call, config, accessTokenRepo) ?: run {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized", "Missing or invalid Authorization header"))
                return@get
            }
            if (!principal.canReadAnalytics()) {
                call.respond(HttpStatusCode.Forbidden, ErrorResponse("forbidden", "This token cannot read analytics"))
                return@get
            }
            val projectId = call.resolveAccessibleProjectId(principal) ?: return@get
            call.respond(FunnelsResponse(funnelRepo.listActive(projectId).map { it.toResponse() }))
        }

        get("/manifest-status") {
            val principal = resolveApiPrincipal(call, config, accessTokenRepo) ?: run {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized", "Missing or invalid Authorization header")); return@get
            }
            if (!principal.canManageAnalytics()) { call.respond(HttpStatusCode.Forbidden, ErrorResponse("forbidden", "Management access required")); return@get }
            val projectId = call.resolveAccessibleProjectId(principal) ?: return@get
            call.respond(FunnelManifestStatus(funnelRepo.manifestStatus(projectId), funnelRepo.listAll(projectId).map { (record, archivedAt) ->
                ManagedFunnelStatus(record.toResponse(), archivedAt, funnelRepo.history(projectId, record.funnelKey))
            }))
        }

        post("/manifest") {
            val principal = resolveApiPrincipal(call, config, accessTokenRepo) ?: run {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized", "Missing or invalid Authorization header")); return@post
            }
            if (!principal.canManageAnalytics()) { call.respond(HttpStatusCode.Forbidden, ErrorResponse("forbidden", "Management access required")); return@post }
            val projectId = call.resolveAccessibleProjectId(principal) ?: return@post
            val request = try { call.receive<ManagedManifestRequest>() } catch (exception: Exception) {
                if (exception is com.quietmetrix.server.util.RequestTooLarge || exception is com.quietmetrix.server.util.RequestBodyTimedOut) throw exception
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid_json", "Invalid manifest")); return@post
            }
            val namespace = request.namespace
            val revision = request.revision
            if (namespace.isBlank() || namespace.length > 128 || revision !in 0..Int.MAX_VALUE.toLong()) {
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("bad_request", "Valid namespace and revision required")); return@post
            }
            val definitions = request.funnels.map { FunnelDefinition(it.funnelKey, it.name, it.description, it.steps, it.windowSeconds, countMode = it.countMode, identityScope = it.identityScope, correlationProperty = it.correlationProperty) }
            val outcome = registrationService.registerManifest(projectId, definitions, namespace, revision)
            val result = outcome.result
            call.respond(ManagedManifestResult(result.registered, result.skippedLocked, result.rejected, stale = outcome.stale, acceptedRevision = outcome.acceptedRevision))
        }

        get("/{funnelKey}/results") {
            val principal = resolveApiPrincipal(call, config, accessTokenRepo) ?: run {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized", "Missing or invalid Authorization header"))
                return@get
            }
            if (!principal.canReadAnalytics()) {
                call.respond(HttpStatusCode.Forbidden, ErrorResponse("forbidden", "This token cannot read analytics"))
                return@get
            }
            val projectId = call.resolveAccessibleProjectId(principal) ?: return@get
            val userId = principal.userId.toString()
            if (!rateLimiter.tryConsume("dashboard:$userId")) {
                call.response.header("Retry-After", "60")
                call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("rate_limit_exceeded", "Dashboard rate limit exceeded"))
                return@get
            }

            val funnelKey = call.parameters["funnelKey"] ?: run {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("bad_request", "Missing funnelKey"))
                    return@get
                }
                val currentFunnel = funnelRepo.findByKey(projectId, funnelKey) ?: run {
                    call.respond(HttpStatusCode.NotFound, ErrorResponse("not_found", "Funnel not found"))
                    return@get
                }

                val revisionRaw = call.request.queryParameters["revision"]
                val revision = revisionRaw?.toIntOrNull()
                if (revisionRaw != null && (revision == null || revision < 1)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponse("bad_request", "Invalid revision")); return@get
                }
                val funnel = if (revision == null) currentFunnel else funnelRepo.findRevision(projectId, funnelKey, revision)
                if (funnel == null) { call.respond(HttpStatusCode.NotFound, ErrorResponse("not_found", "Revision not found")); return@get }
                val rangeSeconds = parseRangeSeconds(call.parameters["range"])
                // Breakdown/trend query params are accepted (unrecognized query params are
                // otherwise ignored across this API) but no longer honored: aggregate-only
                // ingest doesn't carry per-step timing or a dimensional breakdown any more —
                // see FunnelCounterAnalyzer's class doc for what's gone versus deferred.

                val window = call.requestAnalyticsWindow(rangeSeconds) ?: return@get
                val fromJava = window.fromInstant
                val toJava = window.toInstant
                val fromDay = window.fromDay
                val toDay = window.toDay
                val cells = if (funnel.source == "dashboard" && funnel.revision > 0) {
                    counterV2Repo.readDashboardFunnelSteps(projectId, funnel.funnelKey, funnel.revision, fromDay, toDay)
                } else {
                    counterRepo.readCells(projectId, "funnel_step", fromDay, toDay)
                        .filter { it.dims["f"] == funnel.funnelKey && it.dims["rev"] == funnel.revision.toString() }
                        .mapNotNull { cell -> cell.dims["step"]?.toIntOrNull()?.let { step -> FunnelStepCell(step, cell.n) } }
                }

                val analyzed = FunnelCounterAnalyzer.analyze(
                    steps = funnel.steps,
                    cells = cells,
                    countMode = funnel.countMode,
                )

                call.respond(
                    FunnelResultsResponse(
                        funnel = FunnelSummaryDto(funnel.funnelKey, funnel.name, funnel.windowSeconds, funnel.steps, funnel.countMode, funnel.identityScope, funnel.correlationProperty, funnel.revision),
                        range = FunnelRangeDto(fromJava.toString(), toJava.toString()),
                        countedBy = analyzed.countedBy,
                        entered = analyzed.entered,
                        converted = analyzed.converted,
                        overallConversion = analyzed.overallConversion,
                        medianTotalMs = analyzed.medianTotalMs,
                        steps = analyzed.steps.map { it.toDto() },
                        breakdown = analyzed.breakdown?.let { b ->
                            FunnelBreakdownDto(b.dimension, b.values.map {
                                FunnelBreakdownValueDto(it.value, it.entered, it.overallConversion, it.steps.map { s -> s.toDto() })
                            })
                        },
                        trend = analyzed.trend?.map { FunnelTrendPointDto(it.bucket, it.entered, it.converted, it.conversion) },
                        // No row cap under an aggregate read — counters are already the
                        // rolled-up result, not a set of rows that can overflow.
                        truncated = false,
                    )
                )
            }

        // Mutations accept dashboard sessions or explicitly delegated analytics PATs.
        post {
            val principal = resolveApiPrincipal(call, config, accessTokenRepo) ?: run {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized", "Missing or invalid Authorization header"))
                return@post
            }
            if (!principal.canManageAnalytics()) {
                call.respond(HttpStatusCode.Forbidden, ErrorResponse("forbidden", "You do not have permission to create funnels"))
                return@post
            }
            val projectId = call.resolveAccessibleProjectId(principal) ?: return@post

            val request = try {
                call.receive<CreateFunnelRequest>()
            } catch (exception: Exception) {
            if (exception is com.quietmetrix.server.util.RequestTooLarge || exception is com.quietmetrix.server.util.RequestBodyTimedOut) throw exception
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid_json", "Request body is not valid JSON"))
                return@post
            }

            val definition = FunnelDefinition(
                funnelKey = request.funnelKey,
                name = request.name,
                description = request.description,
                steps = request.steps,
                windowSeconds = request.windowSeconds,
                source = "dashboard",
                countMode = request.countMode,
                identityScope = request.identityScope,
                correlationProperty = request.correlationProperty,
            )
            val outcome = funnelRepo.withLockedProject(projectId) {
                if (funnelRepo.findByKey(projectId, request.funnelKey) != null) {
                    FunnelMutationOutcome(status = HttpStatusCode.Conflict, error = ErrorResponse("funnel_exists", "A funnel with this key already exists"))
                } else {
                    val validation = FunnelValidation.validate(definition, funnelRepo.countActive(projectId))
                    if (validation is FunnelValidationResult.Invalid) {
                        FunnelMutationOutcome(status = HttpStatusCode.BadRequest, error = ErrorResponse("schema_violation", validation.errors.joinToString("; ")))
                    } else FunnelMutationOutcome(record = funnelRepo.create(projectId, definition), status = HttpStatusCode.Created)
                }
            }
            if (outcome.error != null) call.respond(outcome.status, outcome.error) else call.respond(outcome.status, outcome.record!!.toResponse())
        }

        patch("/{funnelKey}") {
            val principal = resolveApiPrincipal(call, config, accessTokenRepo) ?: run {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized", "Missing or invalid Authorization header"))
                return@patch
            }
            if (!principal.canManageAnalytics()) {
                call.respond(HttpStatusCode.Forbidden, ErrorResponse("forbidden", "You do not have permission to edit funnels"))
                return@patch
            }
            val projectId = call.resolveAccessibleProjectId(principal) ?: return@patch
            val funnelKey = call.parameters["funnelKey"] ?: run {
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("bad_request", "Missing funnelKey"))
                return@patch
            }
            val request = try {
                call.receive<UpdateFunnelRequest>()
            } catch (exception: Exception) {
            if (exception is com.quietmetrix.server.util.RequestTooLarge || exception is com.quietmetrix.server.util.RequestBodyTimedOut) throw exception
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid_json", "Request body is not valid JSON"))
                return@patch
            }

            val outcome = funnelRepo.withLockedProject(projectId) {
                val existing = funnelRepo.findByKey(projectId, funnelKey)
                if (existing == null) {
                    FunnelMutationOutcome(status = HttpStatusCode.NotFound, error = ErrorResponse("not_found", "Funnel not found"))
                } else {
                    val merged = FunnelDefinition(
                        funnelKey = funnelKey, name = request.name ?: existing.name,
                        description = request.description ?: existing.description, steps = request.steps ?: existing.steps,
                        windowSeconds = request.windowSeconds ?: existing.windowSeconds, source = existing.source, locked = true,
                        countMode = request.countMode ?: existing.countMode, identityScope = request.identityScope ?: existing.identityScope,
                        correlationProperty = if (request.countMode == "actor") null else request.correlationProperty ?: existing.correlationProperty,
                    )
                    val validation = FunnelValidation.validate(merged, funnelRepo.countActive(projectId) - 1)
                    if (validation is FunnelValidationResult.Invalid) {
                        FunnelMutationOutcome(status = HttpStatusCode.BadRequest, error = ErrorResponse("schema_violation", validation.errors.joinToString("; ")))
                    } else {
                        funnelRepo.update(projectId, funnelKey, name = request.name, description = request.description,
                            steps = request.steps, windowSeconds = request.windowSeconds, lock = true,
                            countMode = request.countMode, identityScope = request.identityScope, correlationProperty = request.correlationProperty)
                        FunnelMutationOutcome(record = funnelRepo.findByKey(projectId, funnelKey), status = HttpStatusCode.OK)
                    }
                }
            }
            if (outcome.error != null) call.respond(outcome.status, outcome.error) else call.respond(outcome.status, outcome.record!!.toResponse())
        }

        delete("/{funnelKey}") {
            val principal = resolveApiPrincipal(call, config, accessTokenRepo) ?: run {
                call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized", "Missing or invalid Authorization header"))
                return@delete
            }
            if (!principal.canManageAnalytics()) {
                call.respond(HttpStatusCode.Forbidden, ErrorResponse("forbidden", "You do not have permission to delete funnels"))
                return@delete
            }
            val projectId = call.resolveAccessibleProjectId(principal) ?: return@delete
            val funnelKey = call.parameters["funnelKey"] ?: run {
                call.respond(HttpStatusCode.BadRequest, ErrorResponse("bad_request", "Missing funnelKey"))
                return@delete
            }
            val archiveStatus = funnelRepo.withLockedProject(projectId) {
                if (funnelRepo.archive(projectId, funnelKey)) 1
                else if (funnelRepo.listAll(projectId).any { it.first.funnelKey == funnelKey }) 0 else -1
            }
            when (archiveStatus) {
                -1 -> call.respond(HttpStatusCode.NotFound, ErrorResponse("not_found", "Funnel not found"))
                0 -> call.respond(HttpStatusCode.OK, mapOf("archived" to true, "already_archived" to true))
                else -> call.respond(HttpStatusCode.OK, mapOf("deleted" to true, "archived" to true, "already_archived" to false))
            }
        }
    }

    // SDK auto-registration — API-key authenticated, like /api/v1/track. Not under
    // /projects/{projectId}/ because the project is derived from the key, matching /track.
    post("/api/v1/funnels/register") {
        val apiKey = call.request.header("X-QM-Api-Key")
        if (apiKey.isNullOrBlank()) {
            call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized", "Invalid or missing API key"))
            return@post
        }
        val projectId = projectRepo.validateApiKey(apiKey)
        if (projectId == null) {
            call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized", "Invalid or missing API key"))
            return@post
        }
        if (!rateLimiter.tryConsume("funnels:register:$projectId")) {
            call.response.header("Retry-After", "60")
            call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("rate_limit_exceeded", "Rate limit exceeded. Retry after 60 seconds."))
            return@post
        }

        val request = try {
            call.receive<RegisterFunnelsRequest>()
        } catch (exception: Exception) {
                if (exception is com.quietmetrix.server.util.RequestTooLarge || exception is com.quietmetrix.server.util.RequestBodyTimedOut) throw exception
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("invalid_json", "Request body is not valid JSON"))
            return@post
        }

        val namespace = request.namespace
        val revision = request.revision
        if (revision != null && revision !in 0..Int.MAX_VALUE.toLong()) {
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("bad_request", "Invalid manifest revision")); return@post
        }
        val definitions = request.funnels.map {
            FunnelDefinition(
                funnelKey = it.funnelKey, name = it.name, description = it.description,
                steps = it.steps, windowSeconds = it.windowSeconds, countMode = it.countMode,
                identityScope = it.identityScope, correlationProperty = it.correlationProperty,
            )
        }
        val outcome = registrationService.registerManifest(projectId, definitions, namespace, revision)
        val result = outcome.result
        call.respond(RegisterFunnelsResponse(result.registered, result.skippedLocked, result.rejected, ignoredStaleManifest = outcome.stale))
    }

    get("/api/v2/sdk/funnels") {
        val apiKey = call.request.header("X-QM-Api-Key")
        if (apiKey.isNullOrBlank()) {
            call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized", "Invalid or missing API key"))
            return@get
        }
        val projectId = projectRepo.validateApiKey(apiKey)
        if (projectId == null) {
            call.respond(HttpStatusCode.Unauthorized, ErrorResponse("unauthorized", "Invalid or missing API key"))
            return@get
        }
        val clientIp = call.clientIp(config.trustedProxies)
        if (config.ipRateLimit.enabled && !rateLimiter.tryConsume("funnels:config:ip:$clientIp")) {
            call.response.header("Retry-After", "60")
            call.respond(HttpStatusCode.TooManyRequests, ErrorResponse("rate_limit_exceeded", "IP rate limit exceeded"))
            return@get
        }
        call.response.header("Cache-Control", "private, max-age=300")
        val definitions = funnelRepo.listActive(projectId)
            .filter { it.source == "dashboard" && it.revision > 0 }
            .map { FunnelSdkDefinitionDto(it.funnelKey, it.revision, it.steps, it.windowSeconds, it.countMode, it.identityScope, it.correlationProperty) }
        call.respond(FunnelSdkConfigResponse(funnels = definitions))
    }
}
