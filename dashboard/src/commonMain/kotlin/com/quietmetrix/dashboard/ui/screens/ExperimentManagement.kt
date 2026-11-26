package com.quietmetrix.dashboard.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.quietmetrix.dashboard.api.ExperimentDto
import com.quietmetrix.dashboard.api.UpdateExperimentRequest
import com.quietmetrix.dashboard.api.VariantDto
import com.quietmetrix.dashboard.resources.Res
import com.quietmetrix.dashboard.resources.experiment_manage_add_option
import com.quietmetrix.dashboard.resources.experiment_manage_allocation_confirm
import com.quietmetrix.dashboard.resources.experiment_manage_allocation_help
import com.quietmetrix.dashboard.resources.experiment_manage_archive
import com.quietmetrix.dashboard.resources.experiment_manage_archive_confirm
import com.quietmetrix.dashboard.resources.experiment_manage_archived_suffix
import com.quietmetrix.dashboard.resources.experiment_manage_baseline_option
import com.quietmetrix.dashboard.resources.experiment_manage_baseline_suffix
import com.quietmetrix.dashboard.resources.experiment_manage_config_details
import com.quietmetrix.dashboard.resources.experiment_manage_configuration
import com.quietmetrix.dashboard.resources.experiment_manage_confirm
import com.quietmetrix.dashboard.resources.experiment_manage_confirm_change
import com.quietmetrix.dashboard.resources.experiment_manage_current_period
import com.quietmetrix.dashboard.resources.experiment_manage_draft_help
import com.quietmetrix.dashboard.resources.experiment_manage_duplicate
import com.quietmetrix.dashboard.resources.experiment_manage_edit_percentages
import com.quietmetrix.dashboard.resources.experiment_manage_finished_help
import com.quietmetrix.dashboard.resources.experiment_manage_history
import com.quietmetrix.dashboard.resources.experiment_manage_history_details
import com.quietmetrix.dashboard.resources.experiment_manage_history_help
import com.quietmetrix.dashboard.resources.experiment_manage_option
import com.quietmetrix.dashboard.resources.experiment_manage_paused_help
import com.quietmetrix.dashboard.resources.experiment_manage_period
import com.quietmetrix.dashboard.resources.experiment_manage_period_short
import com.quietmetrix.dashboard.resources.experiment_manage_remove
import com.quietmetrix.dashboard.resources.experiment_manage_rerun
import com.quietmetrix.dashboard.resources.experiment_manage_rerun_confirm
import com.quietmetrix.dashboard.resources.experiment_manage_restore
import com.quietmetrix.dashboard.resources.experiment_manage_rollout_confirm
import com.quietmetrix.dashboard.resources.experiment_manage_rollout_help
import com.quietmetrix.dashboard.resources.experiment_manage_rollout_submit
import com.quietmetrix.dashboard.resources.experiment_manage_rollout_title
import com.quietmetrix.dashboard.resources.experiment_manage_running_help
import com.quietmetrix.dashboard.resources.experiment_manage_save_allocation
import com.quietmetrix.dashboard.resources.experiment_manage_sdk_help
import com.quietmetrix.dashboard.resources.experiment_manage_share
import com.quietmetrix.dashboard.resources.experiment_manage_shipped_help
import com.quietmetrix.dashboard.resources.experiment_manage_split_equally
import com.quietmetrix.dashboard.resources.experiment_manage_total
import com.quietmetrix.dashboard.resources.experiment_manage_traffic
import com.quietmetrix.dashboard.resources.experiment_manage_traffic_help
import com.quietmetrix.dashboard.ui.components.ConfirmDialog
import com.quietmetrix.dashboard.ui.components.DashboardCard
import com.quietmetrix.dashboard.viewmodel.DashboardState
import com.quietmetrix.dashboard.viewmodel.DashboardViewModel
import org.jetbrains.compose.resources.stringResource

/** Shared validation for create and live allocation editing. */
internal fun validVariantAllocation(variants: List<VariantDto>): Boolean =
    variants.size in 2..5 && variants.all { isValidVariantName(it.name) && it.weight in 0..100 } &&
        variants.map { it.name }.distinct().size == variants.size && variants.sumOf { it.weight } == 100

/** Explicit actions describe their effects before changing distribution or historical state. */
@Composable
internal fun ExperimentManagement(
    experiment: ExperimentDto,
    state: DashboardState,
    viewModel: DashboardViewModel,
    onDuplicate: () -> Unit,
) {
    val texts = experimentManagementStrings()
    var editing by remember(experiment.key, experiment.revision) { mutableStateOf(false) }
    var variants by remember(experiment.key, experiment.revision) { mutableStateOf(experiment.variants) }
    var traffic by remember(experiment.key, experiment.revision) { mutableStateOf(experiment.trafficPercent.toString()) }
    var confirmation by remember(experiment.key) { mutableStateOf<Pair<String, UpdateExperimentRequest>?>(null) }
    var rollout by remember(experiment.key) { mutableStateOf<String?>(null) }
    val finished = experiment.status in setOf("ended", "shipped", "closed")
    DashboardCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(experiment.name, style = MaterialTheme.typography.headlineSmall)
            Text(texts.message("experiment_manage_period", experiment.runNumber, experiment.revision) + if (experiment.archived) texts.getValue("experiment_manage_archived_suffix") else "", style = MaterialTheme.typography.labelLarge)
            experiment.description?.let { Text(it) }
            Text(when (experiment.status) {
                "draft" -> texts.getValue("experiment_manage_draft_help")
                "active" -> texts.getValue("experiment_manage_running_help")
                "paused" -> texts.getValue("experiment_manage_paused_help")
                "shipped" -> texts.message("experiment_manage_shipped_help", experiment.selectedVariant.orEmpty())
                else -> texts.getValue("experiment_manage_finished_help")
            })
            Text(texts.message("experiment_manage_traffic_help", experiment.trafficPercent), style = MaterialTheme.typography.bodySmall)
            experiment.variants.forEachIndexed { index, v -> Text("${v.name}: ${v.weight}%" + if (index == 0) texts.getValue("experiment_manage_baseline_suffix") else "", style = MaterialTheme.typography.titleMedium) }
            if (experiment.configSchema >= 3 || experiment.variants.size > 2) Text(texts.getValue("experiment_manage_sdk_help"), style = MaterialTheme.typography.bodySmall)
            if (state.canWriteExperiments && !experiment.archived) {
                if (experiment.status in setOf("draft", "active", "paused")) {
                    TextButton(onClick = { editing = !editing }) { Text(texts.getValue("experiment_manage_edit_percentages")) }
                    if (editing) {
                        VariantAllocationEditor(variants, { variants = it }, allowNames = experiment.status == "draft", allowCount = experiment.status == "draft" && experiment.mode != "visibility")
                        OutlinedTextField(traffic, { traffic = it.filter(Char::isDigit).take(3) }, label = { Text(texts.getValue("experiment_manage_traffic")) }, isError = traffic.toIntOrNull() !in 1..100)
                        Text(texts.getValue("experiment_manage_allocation_help"), style = MaterialTheme.typography.bodySmall)
                        Button(enabled = validVariantAllocation(variants) && traffic.toIntOrNull() in 1..100, onClick = {
                            confirmation = texts.getValue("experiment_manage_allocation_confirm") to
                                UpdateExperimentRequest(variants = variants, trafficPercent = traffic.toInt(), bPercent = if (variants.size == 2) variants[1].weight else null, expectedRevision = experiment.revision)
                        }) { Text(texts.getValue("experiment_manage_save_allocation")) }
                    }
                }
                if (experiment.status in setOf("active", "paused", "ended")) {
                    Text(texts.getValue("experiment_manage_rollout_title"), style = MaterialTheme.typography.titleMedium)
                    Text(texts.getValue("experiment_manage_rollout_help"), style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        experiment.variants.forEach { v -> FilterChip(selected = rollout == v.name, onClick = { rollout = v.name }, label = { Text(v.name) }) }
                    }
                    Button(enabled = rollout != null, onClick = { confirmation = texts.message("experiment_manage_rollout_confirm", rollout.orEmpty()) to UpdateExperimentRequest(status = "shipped", selectedVariant = rollout, expectedRevision = experiment.revision) }) { Text(texts.getValue("experiment_manage_rollout_submit")) }
                }
            }
            if (state.canWriteExperiments) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onDuplicate) { Text(texts.getValue("experiment_manage_duplicate")) }
                    if (finished) {
                        if (!experiment.archived) {
                            TextButton(onClick = { confirmation = texts.getValue("experiment_manage_rerun_confirm") to UpdateExperimentRequest(action = "rerun", expectedRevision = experiment.revision) }) { Text(texts.getValue("experiment_manage_rerun")) }
                            TextButton(onClick = { confirmation = texts.getValue("experiment_manage_archive_confirm") to UpdateExperimentRequest(action = "archive", expectedRevision = experiment.revision) }) { Text(texts.getValue("experiment_manage_archive")) }
                        } else TextButton(onClick = { viewModel.updateExperiment(experiment.key, UpdateExperimentRequest(action = "restore", expectedRevision = experiment.revision)) }) { Text(texts.getValue("experiment_manage_restore")) }
                    }
                }
            }
            if (experiment.history.isNotEmpty()) {
                Text(texts.getValue("experiment_manage_history"), style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = state.selectedExperimentRevision == null, onClick = { viewModel.selectExperimentRevision(null) }, label = { Text(texts.getValue("experiment_manage_current_period")) })
                    experiment.history.forEach { period -> FilterChip(selected = state.selectedExperimentRevision == period.revision,
                        onClick = { viewModel.selectExperimentRevision(period.revision) }, label = { Text(texts.message("experiment_manage_period_short", period.runNumber, period.revision)) }) }
                }
                Text(texts.getValue("experiment_manage_history_help"), style = MaterialTheme.typography.bodySmall)
            }
            if (state.expertMode) {
                Text(texts.getValue("experiment_manage_configuration"), style = MaterialTheme.typography.titleMedium)
                Text(texts.message("experiment_manage_config_details", experiment.key, experiment.mode, experiment.placementKey ?: "—", experiment.screen ?: "—", experiment.goalEvent ?: "—", experiment.countries?.joinToString() ?: "—", experiment.languages?.joinToString() ?: "—", experiment.matchMode, experiment.selectedVariant ?: "—", experiment.createdAt ?: "—", experiment.createdBy ?: "—", experiment.creationSource ?: "—", experiment.configSchema, experiment.iconKey ?: "—", experiment.bPercent ?: "—"), style = MaterialTheme.typography.bodySmall)
                experiment.history.forEach { Text(texts.message("experiment_manage_history_details", it.runNumber, it.revision, it.status, it.startedAt ?: "—", it.endedAt ?: "—", it.variants.joinToString { v -> "${v.name} ${v.weight}%" }), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
    confirmation?.let { pending -> ConfirmDialog(emoji = "🧪", title = texts.getValue("experiment_manage_confirm_change"), body = pending.first, confirmLabel = texts.getValue("experiment_manage_confirm"), danger = false,
        onDismiss = { confirmation = null }, onConfirm = { viewModel.updateExperiment(experiment.key, pending.second); confirmation = null; editing = false }) }
}

@Composable
internal fun VariantAllocationEditor(variants: List<VariantDto>, onChange: (List<VariantDto>) -> Unit, allowNames: Boolean = true, allowCount: Boolean = true) {
    val texts = experimentManagementStrings()
    variants.forEachIndexed { index, v ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(v.name, { value -> onChange(variants.mapIndexed { i, row -> if (i == index) row.copy(name = value.trim()) else row }) }, label = { Text(if (index == 0) texts.getValue("experiment_manage_baseline_option") else texts.message("experiment_manage_option", index + 1)) }, enabled = allowNames, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(v.weight.takeIf { it >= 0 }?.toString().orEmpty(), { value -> onChange(variants.mapIndexed { i, row -> if (i == index) row.copy(weight = value.filter(Char::isDigit).take(3).toIntOrNull() ?: -1) else row }) }, label = { Text(texts.getValue("experiment_manage_share")) }, singleLine = true, modifier = Modifier.weight(1f))
            if (allowCount && variants.size > 2) TextButton(onClick = { onChange(variants.filterIndexed { i, _ -> i != index }) }) { Text(texts.getValue("experiment_manage_remove")) }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (allowCount && variants.size < 5) TextButton(onClick = {
            val name = ('a'..'z').map(Char::toString).first { candidate -> variants.none { it.name == candidate } }
            onChange(variants + VariantDto(name, 0))
        }) { Text(texts.getValue("experiment_manage_add_option")) }
        TextButton(onClick = { onChange(variants.mapIndexed { index, row -> row.copy(weight = 100 / variants.size + if (index < 100 % variants.size) 1 else 0) }) }) { Text(texts.getValue("experiment_manage_split_equally")) }
    }
    Text(texts.message("experiment_manage_total", variants.sumOf { it.weight.coerceAtLeast(0) }), color = if (validVariantAllocation(variants)) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun experimentManagementStrings(): Map<String, String> = mapOf(
    "experiment_manage_add_option" to stringResource(Res.string.experiment_manage_add_option),
    "experiment_manage_allocation_confirm" to stringResource(Res.string.experiment_manage_allocation_confirm),
    "experiment_manage_allocation_help" to stringResource(Res.string.experiment_manage_allocation_help),
    "experiment_manage_archive" to stringResource(Res.string.experiment_manage_archive),
    "experiment_manage_archive_confirm" to stringResource(Res.string.experiment_manage_archive_confirm),
    "experiment_manage_baseline_option" to stringResource(Res.string.experiment_manage_baseline_option),
    "experiment_manage_configuration" to stringResource(Res.string.experiment_manage_configuration),
    "experiment_manage_confirm" to stringResource(Res.string.experiment_manage_confirm),
    "experiment_manage_confirm_change" to stringResource(Res.string.experiment_manage_confirm_change),
    "experiment_manage_current_period" to stringResource(Res.string.experiment_manage_current_period),
    "experiment_manage_draft_help" to stringResource(Res.string.experiment_manage_draft_help),
    "experiment_manage_duplicate" to stringResource(Res.string.experiment_manage_duplicate),
    "experiment_manage_edit_percentages" to stringResource(Res.string.experiment_manage_edit_percentages),
    "experiment_manage_finished_help" to stringResource(Res.string.experiment_manage_finished_help),
    "experiment_manage_history" to stringResource(Res.string.experiment_manage_history),
    "experiment_manage_history_help" to stringResource(Res.string.experiment_manage_history_help),
    "experiment_manage_paused_help" to stringResource(Res.string.experiment_manage_paused_help),
    "experiment_manage_remove" to stringResource(Res.string.experiment_manage_remove),
    "experiment_manage_rerun" to stringResource(Res.string.experiment_manage_rerun),
    "experiment_manage_rerun_confirm" to stringResource(Res.string.experiment_manage_rerun_confirm),
    "experiment_manage_restore" to stringResource(Res.string.experiment_manage_restore),
    "experiment_manage_rollout_help" to stringResource(Res.string.experiment_manage_rollout_help),
    "experiment_manage_rollout_submit" to stringResource(Res.string.experiment_manage_rollout_submit),
    "experiment_manage_rollout_title" to stringResource(Res.string.experiment_manage_rollout_title),
    "experiment_manage_running_help" to stringResource(Res.string.experiment_manage_running_help),
    "experiment_manage_save_allocation" to stringResource(Res.string.experiment_manage_save_allocation),
    "experiment_manage_sdk_help" to stringResource(Res.string.experiment_manage_sdk_help),
    "experiment_manage_share" to stringResource(Res.string.experiment_manage_share),
    "experiment_manage_split_equally" to stringResource(Res.string.experiment_manage_split_equally),
    "experiment_manage_traffic" to stringResource(Res.string.experiment_manage_traffic),
    "experiment_manage_period" to stringResource(Res.string.experiment_manage_period),
    "experiment_manage_archived_suffix" to stringResource(Res.string.experiment_manage_archived_suffix),
    "experiment_manage_baseline_suffix" to stringResource(Res.string.experiment_manage_baseline_suffix),
    "experiment_manage_shipped_help" to stringResource(Res.string.experiment_manage_shipped_help),
    "experiment_manage_traffic_help" to stringResource(Res.string.experiment_manage_traffic_help),
    "experiment_manage_rollout_confirm" to stringResource(Res.string.experiment_manage_rollout_confirm),
    "experiment_manage_period_short" to stringResource(Res.string.experiment_manage_period_short),
    "experiment_manage_option" to stringResource(Res.string.experiment_manage_option),
    "experiment_manage_total" to stringResource(Res.string.experiment_manage_total),
    "experiment_manage_config_details" to stringResource(Res.string.experiment_manage_config_details),
    "experiment_manage_history_details" to stringResource(Res.string.experiment_manage_history_details),
)

private fun Map<String, String>.message(key: String, vararg values: Any): String {
    var result = getValue(key)
    values.forEachIndexed { index, value -> result = result.replace("%${index + 1}\$s", value.toString()) }
    return result
}
