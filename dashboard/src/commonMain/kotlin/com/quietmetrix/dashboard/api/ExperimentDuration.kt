package com.quietmetrix.dashboard.api

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

internal data class ExperimentDurationEstimate(
    val remainingDays: Double,
    val requiredParticipants: Long,
    val baselineRate: Double,
    val comparisons: Int,
)

/** Planning guidance for independent binary outcomes, not a sequential stopping rule.
 * Normal approximation for two proportions (unequal allocation), Bonferroni family alpha .05,
 * 80% power, 20% relative improvement. See https://www.stata.com/manuals/pss-2powertwoproportions.pdf.
 * Call only with one allocation period's cumulative, unsuppressed installation counts.
 */
internal fun estimateExperimentDuration(
    variants: List<VariantDto>,
    results: List<ExperimentVariantResultDto>,
    observedDays: Double,
): ExperimentDurationEstimate? {
    if (!observedDays.isFinite() || observedDays < 1 || variants.size !in 2..5 ||
        variants.sumOf { it.weight } != 100 || variants.any { it.weight <= 0 } ||
        variants.map { it.name }.distinct().size != variants.size) return null
    val counts = variants.map { variant ->
        results.singleOrNull { it.name == variant.name } ?: return null
    }
    if (counts.any { it.impressions == null || it.interactions == null ||
            it.impressions < 20 || it.interactions < 0 || it.interactions > it.impressions }) return null
    val baseline = counts.first()
    val successes = baseline.interactions!!
    val n = baseline.impressions!!
    if (successes < 10 || n - successes < 10) return null
    val p = successes.toDouble() / n
    val alternative = p * 1.2
    if (alternative >= 1) return null
    val delta = alternative - p
    val z = listOf(1.9599639845, 2.2414027276, 2.3939797998, 2.4977054744)[variants.size - 2]
    val targets = MutableList(variants.size) { 0.0 }
    for (i in 1 until variants.size) {
        val ratio = variants[i].weight.toDouble() / variants.first().weight
        val pooled = (p + ratio * alternative) / (1 + ratio)
        val nullError = sqrt(pooled * (1 - pooled) * (1 + 1 / ratio))
        val alternativeError = sqrt(p * (1 - p) + alternative * (1 - alternative) / ratio)
        val numerator = z * nullError + 0.8416212336 * alternativeError
        val baselineTarget = ceil(numerator * numerator / (delta * delta))
        targets[0] = max(targets[0], baselineTarget)
        targets[i] = ceil(baselineTarget * ratio)
    }
    val remaining = targets.indices.maxOf { i ->
        max(0.0, targets[i] - counts[i].impressions!!) / (counts[i].impressions!! / observedDays)
    }
    if (!remaining.isFinite() || targets.sum() > Long.MAX_VALUE.toDouble()) return null
    return ExperimentDurationEstimate(remaining, ceil(targets.sum()).toLong(), p, variants.size - 1)
}
