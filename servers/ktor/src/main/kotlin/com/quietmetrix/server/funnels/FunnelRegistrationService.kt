package com.quietmetrix.server.funnels

import com.quietmetrix.server.persistence.FunnelRepository

data class RegisterFunnelsResult(
    val registered: List<String>,
    val skippedLocked: List<String>,
    val rejected: Map<String, String>,
)

data class RevisionedRegistrationResult(
    val result: RegisterFunnelsResult,
    val stale: Boolean,
    val acceptedRevision: Long?,
)

/**
 * The SDK-registration algorithm, called once per app launch when the app's declared funnels
 * change. Per funnel: skip silently if a dashboard edit has locked it (an analyst's edit must
 * never be silently overwritten); otherwise upsert by key with `source = "sdk"`. One invalid
 * or over-cap definition in a batch is rejected on its own — it does not fail the rest.
 */
class FunnelRegistrationService(private val funnelRepo: FunnelRepository) {

    fun registerManifest(projectId: Long, definitions: List<FunnelDefinition>, namespace: String?, revision: Long?): RevisionedRegistrationResult =
        funnelRepo.withLockedProject(projectId) {
            val unversioned = namespace.isNullOrEmpty() || revision == null
            val legacyFloor = if (unversioned) funnelRepo.manifestStatus(projectId).find { it.namespace == "legacy" }?.revision else null
            if (legacyFloor != null) {
                RevisionedRegistrationResult(RegisterFunnelsResult(emptyList(), emptyList(), emptyMap()), true, legacyFloor)
            } else if (!unversioned && !funnelRepo.acceptManifestRevision(projectId, namespace, revision)) {
                RevisionedRegistrationResult(RegisterFunnelsResult(emptyList(), emptyList(), emptyMap()), true,
                    funnelRepo.manifestStatus(projectId).find { it.namespace == namespace }?.revision)
            } else {
                RevisionedRegistrationResult(register(projectId, definitions, revision?.toInt()), false,
                    if (namespace != null && revision != null) revision else null)
            }
        }

    fun register(projectId: Long, definitions: List<FunnelDefinition>, sdkRevision: Int? = null): RegisterFunnelsResult =
        funnelRepo.withLockedProject(projectId) { registerLocked(projectId, definitions, sdkRevision) }

    private fun registerLocked(projectId: Long, definitions: List<FunnelDefinition>, sdkRevision: Int?): RegisterFunnelsResult {
        val registered = mutableListOf<String>()
        val skippedLocked = mutableListOf<String>()
        val rejected = mutableMapOf<String, String>()

        for (definition in definitions) {
            val existing = funnelRepo.findByKey(projectId, definition.funnelKey)
            if (existing != null && existing.locked) {
                skippedLocked += definition.funnelKey
                continue
            }

            val sameCurrentSemantics = existing != null && existing.revision == sdkRevision &&
                existing.steps == definition.steps && existing.windowSeconds == definition.windowSeconds &&
                existing.countMode == definition.countMode && existing.identityScope == definition.identityScope &&
                existing.correlationProperty == definition.correlationProperty
            if (sdkRevision != null && !sameCurrentSemantics && funnelRepo.hasRevision(projectId, definition.funnelKey, sdkRevision)) {
                rejected[definition.funnelKey] = "Revision already exists in funnel history; use a newer coordinated revision"
                continue
            }

            val sdkDefinition = definition.copy(source = "sdk", locked = false)
            val existingCountExcludingThis = funnelRepo.countActive(projectId) - (if (existing != null) 1 else 0)
            val result = FunnelValidation.validate(sdkDefinition, existingCountExcludingThis)
            if (result is FunnelValidationResult.Invalid) {
                rejected[definition.funnelKey] = result.errors.joinToString("; ")
                continue
            }

            if (existing == null) {
                // A deleted SDK funnel retains its unique row. Restore it instead of trying
                // to insert the same key again (which used to fail permanently after delete).
                if (!funnelRepo.restore(projectId, sdkDefinition, sdkRevision)) {
                    funnelRepo.create(projectId, sdkDefinition, sdkRevision)
                }
            } else {
                funnelRepo.replaceSdkDefinition(projectId, sdkDefinition, sdkRevision)
            }
            registered += definition.funnelKey
        }

        return RegisterFunnelsResult(registered, skippedLocked, rejected)
    }
}
