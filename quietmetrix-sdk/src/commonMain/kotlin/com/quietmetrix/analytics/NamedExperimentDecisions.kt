package com.quietmetrix.analytics

import com.quietmetrix.analytics.internal.Gate
import com.quietmetrix.analytics.internal.context.loadOrCreateBucketingId
import com.quietmetrix.analytics.internal.experiments.ExperimentClient
import com.quietmetrix.analytics.internal.experiments.ExperimentTracker
import com.quietmetrix.analytics.internal.experiments.experimentAudienceMatches
import com.quietmetrix.analytics.internal.experiments.experimentV3IsEnrolled
import com.quietmetrix.analytics.internal.experiments.experimentV3VariantForSeed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** A named variant supports two through five app-authored alternatives. */
sealed interface NamedExperimentDecision {
    data object Pending : NamedExperimentDecision
    data object NotEligible : NamedExperimentDecision
    data class Unavailable(val reason: UnavailableReason) : NamedExperimentDecision
    data class Ready(val key: String, val revision: Int, val variantId: String, val label: String) : NamedExperimentDecision
}

private val namedDecisions = mutableMapOf<String, NamedExperimentDecision.Ready>()
internal fun resetNamedExperimentDecisions() { namedDecisions.clear() }

private val namedExposureScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

/** Resolves without counting exposure. Allocation and revision stay fixed until SDK restart. */
fun resolveNamedExperiment(key: String): NamedExperimentDecision {
    if (!key.matches(Regex("^[a-z0-9_]{1,32}$"))) return NamedExperimentDecision.Unavailable(UnavailableReason.INVALID_KEY)
    if (!QuietMetrix.isInitialized) return NamedExperimentDecision.Unavailable(UnavailableReason.NOT_INITIALIZED)
    if (!Gate.shouldTrack()) return NamedExperimentDecision.Unavailable(UnavailableReason.ANALYTICS_DISABLED)
    val spec = ExperimentClient.v3SpecFor(key) ?: return if (ExperimentClient.isV3ConfigLoaded()) {
        NamedExperimentDecision.Unavailable(UnavailableReason.CONFIGURATION_MISSING)
    } else NamedExperimentDecision.Pending
    if (!experimentAudienceMatches(spec.audience, currentAudienceCountryCode(), currentAudienceLanguageTag())) return NamedExperimentDecision.NotEligible
    val seed = loadOrCreateBucketingId() ?: return NamedExperimentDecision.Unavailable(UnavailableReason.ANALYTICS_DISABLED)
    if (!experimentV3IsEnrolled(spec, seed)) return NamedExperimentDecision.NotEligible
    val variant = spec.variants.first { it.id == experimentV3VariantForSeed(spec, seed) }
    return NamedExperimentDecision.Ready(key, spec.revision, variant.id, variant.label).also { namedDecisions[key] = it }
}

/** Count only when the chosen alternative is actually shown. Forged decisions are ignored. */
fun recordNamedExperimentExposure(decision: NamedExperimentDecision.Ready) {
    if (namedDecisions[decision.key] != decision || !Gate.shouldTrack()) return
    val spec = ExperimentClient.v3SpecFor(decision.key) ?: return
    if (spec.revision != decision.revision || spec.status != "active") return
    namedExposureScope.launch { ExperimentTracker.onV2Exposure(decision.key, decision.revision, decision.variantId) }
}

/** Observe initial loading and config availability; close the registration when leaving the view. */
fun observeNamedExperiment(key: String, listener: (NamedExperimentDecision) -> Unit): ExperimentSubscription =
    observeExperiment(key) { listener(resolveNamedExperiment(key)) }
