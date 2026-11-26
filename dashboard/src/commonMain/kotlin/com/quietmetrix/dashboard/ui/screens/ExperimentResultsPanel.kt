package com.quietmetrix.dashboard.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.quietmetrix.dashboard.api.ExperimentDto
import com.quietmetrix.dashboard.format.formatCount
import com.quietmetrix.dashboard.format.formatPercent
import com.quietmetrix.dashboard.format.formatWilsonRange
import com.quietmetrix.dashboard.format.wilsonInterval
import com.quietmetrix.dashboard.nav.WindowSizeClass
import com.quietmetrix.dashboard.resources.Res
import com.quietmetrix.dashboard.resources.experiment_confidence_note
import com.quietmetrix.dashboard.resources.experiment_confidence_title
import com.quietmetrix.dashboard.resources.experiment_conversions_label
import com.quietmetrix.dashboard.resources.experiment_exposures_label
import com.quietmetrix.dashboard.resources.experiment_goal_rate_label
import com.quietmetrix.dashboard.resources.experiment_impressions_label
import com.quietmetrix.dashboard.resources.experiment_installation_evidence_collecting
import com.quietmetrix.dashboard.resources.experiment_installation_unit_note
import com.quietmetrix.dashboard.resources.experiment_interactions_label
import com.quietmetrix.dashboard.resources.experiment_manage_duration_assumptions
import com.quietmetrix.dashboard.resources.experiment_manage_duration_draft
import com.quietmetrix.dashboard.resources.experiment_manage_duration_finished
import com.quietmetrix.dashboard.resources.experiment_manage_duration_insufficient
import com.quietmetrix.dashboard.resources.experiment_manage_duration_paused
import com.quietmetrix.dashboard.resources.experiment_manage_duration_reached
import com.quietmetrix.dashboard.resources.experiment_manage_duration_remaining
import com.quietmetrix.dashboard.resources.experiment_manage_duration_title
import com.quietmetrix.dashboard.resources.experiment_meter_max
import com.quietmetrix.dashboard.resources.experiment_meter_min
import com.quietmetrix.dashboard.resources.experiment_original_split
import com.quietmetrix.dashboard.resources.experiment_plain_tie
import com.quietmetrix.dashboard.resources.experiment_plain_winner
import com.quietmetrix.dashboard.resources.experiment_rate_label
import com.quietmetrix.dashboard.resources.experiment_raw_comparison
import com.quietmetrix.dashboard.resources.experiment_raw_stats
import com.quietmetrix.dashboard.resources.experiment_results_not_enough_data
import com.quietmetrix.dashboard.resources.experiment_results_unit_note
import com.quietmetrix.dashboard.resources.experiment_revision_cumulative_note
import com.quietmetrix.dashboard.resources.experiment_rollout_note
import com.quietmetrix.dashboard.resources.experiment_variant_letter
import com.quietmetrix.dashboard.resources.experiment_verdict_not_enough_data
import com.quietmetrix.dashboard.resources.experiment_winner_medal
import com.quietmetrix.dashboard.theme.LocalExtendedColors
import com.quietmetrix.dashboard.ui.components.ComparisonNote
import com.quietmetrix.dashboard.ui.components.DashboardCard
import com.quietmetrix.dashboard.ui.components.KpiSkeleton
import com.quietmetrix.dashboard.ui.components.ResponsiveRowOrColumn
import com.quietmetrix.dashboard.viewmodel.DashboardState
import com.quietmetrix.dashboard.viewmodel.DataSection
import com.quietmetrix.dashboard.viewmodel.isLoading
import org.jetbrains.compose.resources.stringResource
import com.quietmetrix.dashboard.ui.components.SelectableText as Text

/** Declared variants, honest unavailable previews, a confidence meter and opt-in raw statistics. */
@OptIn(kotlin.time.ExperimentalTime::class)
@Composable
internal fun ExperimentResultsPanel(state: DashboardState, experiment: ExperimentDto, sizeClass: WindowSizeClass) {
    val results = currentExperimentResults(state, experiment)
    val shownExperiment = results?.experiment ?: experiment
    val winner = experimentWinner(shownExperiment, results?.comparison)
    val verdict = verdictFor(results?.comparison).let { candidate ->
        if (candidate is ExperimentVerdict.Winner && shownExperiment.variants.none { it.name == candidate.variantName })
            ExperimentVerdict.NotEnoughData else candidate
    }
    val colors = LocalExtendedColors.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ExperimentDurationGuidance(shownExperiment, results, state.expertMode)
        if (state.expertMode) DashboardCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Experiment details", style = MaterialTheme.typography.titleSmall)
                Text("Created: ${shownExperiment.createdAt ?: "Unknown"}", style = MaterialTheme.typography.bodySmall)
                Text("Created by: ${shownExperiment.createdBy?.let { "User $it" } ?: "Unknown"}", style = MaterialTheme.typography.bodySmall)
                Text("Creation method: ${when (shownExperiment.creationSource) { "dashboard" -> "Dashboard session"; "api_token" -> "API token (automation / CLI / AI)"; else -> "Unknown" }}", style = MaterialTheme.typography.bodySmall)
                Text("Started: ${shownExperiment.startedAt ?: "Not started"}", style = MaterialTheme.typography.bodySmall)
                shownExperiment.endedAt?.let { Text("Ended: $it", style = MaterialTheme.typography.bodySmall) }
                val elapsed = runCatching {
                    val start = parseExperimentTimestamp(shownExperiment.startedAt ?: return@runCatching null)
                    val end = shownExperiment.endedAt?.let { parseExperimentTimestamp(it) } ?: kotlin.time.Clock.System.now()
                    (end - start).inWholeHours.coerceAtLeast(0)
                }.getOrNull()
                elapsed?.let { Text("Elapsed since first start: ${it / 24} days, ${it % 24} hours", style = MaterialTheme.typography.bodySmall) }
            }
        }
        if (results?.basis == "since_revision_started") {
            Text(stringResource(Res.string.experiment_revision_cumulative_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (shownExperiment.status == "shipped") {
            Text(stringResource(Res.string.experiment_rollout_note, shownExperiment.selectedVariant.orEmpty()),
                style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(Res.string.experiment_original_split), style = MaterialTheme.typography.labelMedium)
        }
        ResponsiveRowOrColumn(if (shownExperiment.variants.size > 3) WindowSizeClass.Compact else sizeClass) {
            shownExperiment.variants.forEachIndexed { index, variant ->
                DashboardCard(
                    modifier = Modifier.fillSlot().testTag("experiment-variant-${variant.name}"),
                    border = BorderStroke(if (winner == variant.name) 2.dp else 1.dp,
                        if (winner == variant.name) colors.lime else colors.hairline),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(Res.string.experiment_variant_letter, ('A' + index).toString(), variant.name),
                                modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                                color = if (index == 1) colors.lavender else MaterialTheme.colorScheme.onSurface)
                            if (winner == variant.name) Text(stringResource(Res.string.experiment_winner_medal), Modifier.testTag("experiment-winner-${variant.name}"))
                        }
                        val metric = results?.variants?.firstOrNull { it.name == variant.name }
                        if (state.isLoading(DataSection.ExperimentResults) && results == null) KpiSkeleton(Modifier.fillMaxWidth())
                        else {
                            Text(metric?.rate?.let { formatPercent(it) } ?: stringResource(Res.string.experiment_results_not_enough_data),
                                style = MaterialTheme.typography.headlineMedium)
                            Text(stringResource(if (results?.unit == "installations") Res.string.experiment_goal_rate_label else Res.string.experiment_rate_label), style = MaterialTheme.typography.labelMedium)
                            Text(stringResource(if (results?.unit == "installations") Res.string.experiment_exposures_label else Res.string.experiment_impressions_label) + ": " + (metric?.impressions?.let(::formatCount) ?: "—"), style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(if (results?.unit == "installations") Res.string.experiment_conversions_label else Res.string.experiment_interactions_label) + ": " + (metric?.interactions?.let(::formatCount) ?: "—"), style = MaterialTheme.typography.bodySmall)
                            if (state.compare && shownExperiment.mode == "legacy") ComparisonNote(state.comparison.experiment?.variants?.firstOrNull { it.name == variant.name }?.rate?.let(::formatPercent))
                        }
                    }
                }
            }
        }
        if (shownExperiment.variants.size > 2 && results != null) {
            results.comparisons.forEach { comparison ->
                Text("${comparison.baseline} → ${comparison.challenger}: " + stringResource(if (comparison.significant) Res.string.experiment_plain_winner else Res.string.experiment_plain_tie, comparison.winner.orEmpty()), style = MaterialTheme.typography.bodyMedium)
            }
        }
        DashboardCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.experiment_confidence_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text(confidenceScoreFor(verdict)?.let { "$it%" } ?: "—", style = MaterialTheme.typography.headlineSmall)
                }
                if (results?.unit == "installations" && results.comparison == null) {
                    Text(stringResource(Res.string.experiment_installation_evidence_collecting), style = MaterialTheme.typography.bodySmall)
                } else {
                    ConfidenceMeter(confidenceScoreFor(verdict))
                }
                if (state.compare && shownExperiment.mode == "legacy") ComparisonNote(confidenceScoreFor(verdictFor(state.comparison.experiment?.comparison))?.let { "$it%" })
                Text(when (verdict) {
                    is ExperimentVerdict.NotEnoughData -> stringResource(Res.string.experiment_verdict_not_enough_data)
                    is ExperimentVerdict.NoDifference -> stringResource(Res.string.experiment_plain_tie)
                    is ExperimentVerdict.Winner -> stringResource(Res.string.experiment_plain_winner, verdict.variantName)
                }, style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(if (results?.unit == "installations") Res.string.experiment_installation_unit_note else Res.string.experiment_results_unit_note), style = MaterialTheme.typography.bodySmall)
                if (state.expertMode && results != null) {
                    Column(Modifier.testTag("experiment-raw-statistics"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(Res.string.experiment_raw_stats), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(Res.string.experiment_confidence_note), style = MaterialTheme.typography.bodySmall)
                        results.comparisons.forEach { comparison ->
                            Text("${comparison.baseline} → ${comparison.challenger}: p = ${formatPValue(comparison.pValue)}; ${if (comparison.significant) comparison.winner ?: "—" else "—"}")
                        }
                        results.comparison?.let {
                            Text(stringResource(Res.string.experiment_raw_comparison, it.z.toString(), formatPValue(it.pValue)))
                        }
                        results.variants.forEach { metric ->
                            Text(metric.name, style = MaterialTheme.typography.titleSmall)
                            Text(stringResource(if (results.unit == "installations") Res.string.experiment_exposures_label else Res.string.experiment_impressions_label) + ": " +
                                (metric.impressions?.let { formatCount(it) } ?: "—"))
                            Text(stringResource(if (results.unit == "installations") Res.string.experiment_conversions_label else Res.string.experiment_interactions_label) + ": " +
                                (metric.interactions?.let { formatCount(it) } ?: "—"))
                            if (metric.impressions != null && metric.interactions != null) {
                                wilsonInterval(metric.interactions, metric.impressions)?.let { Text(formatWilsonRange(it)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A bounded 0–100 score track with the actual 95 significance boundary marked independently. */
@Composable
internal fun ConfidenceMeter(score: Int?) {
    val colors = LocalExtendedColors.current
    val track = MaterialTheme.colorScheme.surfaceVariant
    val marker = MaterialTheme.colorScheme.onSurface
    Column(Modifier.fillMaxWidth().testTag("experiment-confidence-meter")) {
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            drawRoundRect(track, topLeft = Offset(0f, 5.dp.toPx()), size = Size(size.width, 8.dp.toPx()))
            if (score != null) drawRoundRect(colors.lime, topLeft = Offset(0f, 5.dp.toPx()),
                size = Size(size.width * score.coerceIn(0, 100) / 100f, 8.dp.toPx()))
            drawLine(marker, Offset(size.width * .95f, 0f), Offset(size.width * .95f, size.height), 2.dp.toPx())
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(Res.string.experiment_meter_min), style = MaterialTheme.typography.labelSmall)
            Text(stringResource(Res.string.experiment_meter_max), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@OptIn(kotlin.time.ExperimentalTime::class)
@Composable
internal fun ExperimentDurationGuidance(experiment: ExperimentDto, results: com.quietmetrix.dashboard.api.ExperimentResultsResponse?, expert: Boolean) {
    val days = runCatching {
        val start = parseExperimentTimestamp(experiment.startedAt ?: return@runCatching null)
        val now = kotlin.time.Clock.System.now()
        val end = results?.range?.to?.let { runCatching { parseExperimentTimestamp(it) }.getOrNull() }?.coerceAtMost(now) ?: now
        val stopped = experiment.endedAt?.let { parseExperimentTimestamp(it) }?.coerceAtMost(end) ?: end
        (stopped - start).inWholeSeconds.toDouble() / 86400
    }.getOrNull()
    val estimate = if (results?.unit == "installations" && results.basis == "since_revision_started" && days != null)
        com.quietmetrix.dashboard.api.estimateExperimentDuration(experiment.variants, results.variants, days) else null
    DashboardCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.experiment_manage_duration_title), style = MaterialTheme.typography.titleMedium)
            Text(when {
                experiment.status == "draft" -> stringResource(Res.string.experiment_manage_duration_draft)
                experiment.status in setOf("ended", "closed", "shipped") -> stringResource(Res.string.experiment_manage_duration_finished)
                estimate == null -> stringResource(Res.string.experiment_manage_duration_insufficient)
                experiment.status == "paused" -> stringResource(Res.string.experiment_manage_duration_paused)
                estimate.remainingDays <= 0 -> stringResource(Res.string.experiment_manage_duration_reached)
                else -> stringResource(Res.string.experiment_manage_duration_remaining, kotlin.math.ceil(estimate.remainingDays).toLong().toString())
            })
            Text(stringResource(Res.string.experiment_manage_duration_assumptions), style = MaterialTheme.typography.bodySmall)
            if (expert && estimate != null) Text("Observed period: ${days?.toInt()} days · Baseline rate: ${estimate.baselineRate} · Comparisons: ${estimate.comparisons} · Target participants: ${estimate.requiredParticipants}", style = MaterialTheme.typography.bodySmall)
        }
    }
}
