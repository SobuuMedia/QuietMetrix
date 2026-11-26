package com.quietmetrix.dashboard.ui.screens

import com.quietmetrix.dashboard.api.ExperimentDto
import com.quietmetrix.dashboard.api.ExperimentResultsResponse
import com.quietmetrix.dashboard.api.ExperimentVariantResultDto
import com.quietmetrix.dashboard.api.VariantDto
import kotlin.math.round
import kotlin.random.Random

internal enum class ExperimentListFilter { All, Running, Draft, Archived }
internal enum class ExperimentView { Setup, Results, Settings, History }

internal fun workspaceExperiments(experiments: List<ExperimentDto>, filter: ExperimentListFilter, query: String): List<ExperimentDto> =
    experiments.filter { e ->
        (if (filter == ExperimentListFilter.Archived) e.archived else !e.archived) &&
            (filter != ExperimentListFilter.Running || e.status in setOf("active", "paused")) &&
            (filter != ExperimentListFilter.Draft || e.status == "draft") &&
            (query.isBlank() || listOfNotNull(e.name, e.key, e.screen).any { it.contains(query.trim(), ignoreCase = true) })
    }.sortedBy { when (it.status) { "active", "paused" -> 0; "draft" -> 1; else -> 2 } }

internal fun VariantDto.displayLabel(): String = label?.takeIf { it.isNotBlank() } ?: name
internal fun humanizeExperimentKey(value: String): String = value.replace('_', ' ').replace('-', ' ').trim()
    .replaceFirstChar { it.uppercase() }
internal fun experimentGoalLabel(e: ExperimentDto): String? = e.goalLabel?.takeIf { it.isNotBlank() }
    ?: e.goalEvent?.takeIf { it.isNotBlank() }?.let(::humanizeExperimentKey)

/** Opaque suffix also avoids retired keys, whose reservations are intentionally not listed. */
internal fun suggestedExperimentKey(name: String): String {
    val slug = name.lowercase().map { if (it in 'a'..'z' || it in '0'..'9') it else '_' }.joinToString("")
        .replace(Regex("_+"), "_").trim('_').take(23).ifEmpty { "experiment" }
    val suffix = List(8) { "abcdefghijklmnopqrstuvwxyz0123456789"[Random.nextInt(36)] }.joinToString("")
    return "${slug}_$suffix"
}

internal data class ExperimentSummary(val exposures: Long?, val goals: Long?, val relativeImprovement: Double?)

/** Never reconstruct suppressed rates, treat missing cells as zero, or publish partial totals. */
internal fun experimentSummary(e: ExperimentDto, result: ExperimentResultsResponse?): ExperimentSummary {
    val metrics = e.variants.map { variant -> result?.variants?.singleOrNull { it.name == variant.name } }
    fun sum(read: (ExperimentVariantResultDto) -> Long?): Long? {
        if (metrics.isEmpty() || metrics.any { it == null || read(it) == null }) return null
        return metrics.sumOf { read(it!!)!! }
    }
    val rates = metrics.map { it?.rate }
    val base = rates.firstOrNull()
    val uplift = if (rates.size == 2 && base != null && base > 0 && rates[1] != null) (rates[1]!! / base) - 1 else null
    return ExperimentSummary(sum { it.impressions }, sum { it.interactions }, uplift?.takeIf { it.isFinite() })
}

internal fun validWorkspaceVariants(variants: List<VariantDto>, mode: String): Boolean =
    validVariantAllocation(variants) && (mode != "visibility" || variants.size == 2) &&
        (mode != "legacy" || variants.all { it.weight in 1..99 }) &&
        variants.all { (it.label?.length ?: 0) <= 100 && (it.description?.length ?: 0) <= 500 }

/** Uplift may be negative or greater than 100%; the bounded conversion formatter is unsuitable. */
internal fun formatWorkspaceImprovement(value: Double): String =
    (if (value > 0) "+" else "") + (round(value * 1000) / 10.0).toString() + "%"
