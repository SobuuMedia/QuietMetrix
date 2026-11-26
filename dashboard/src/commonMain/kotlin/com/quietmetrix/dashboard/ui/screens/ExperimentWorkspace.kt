package com.quietmetrix.dashboard.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quietmetrix.dashboard.api.CreateExperimentRequest
import com.quietmetrix.dashboard.api.ExperimentActivityDto
import com.quietmetrix.dashboard.api.ExperimentDto
import com.quietmetrix.dashboard.api.UpdateExperimentRequest
import com.quietmetrix.dashboard.api.VariantDto
import com.quietmetrix.dashboard.format.formatCount
import com.quietmetrix.dashboard.format.formatPercent
import com.quietmetrix.dashboard.nav.WindowSizeClass
import com.quietmetrix.dashboard.resources.Res
import com.quietmetrix.dashboard.resources.exp_activity
import com.quietmetrix.dashboard.resources.exp_activity_archive
import com.quietmetrix.dashboard.resources.exp_activity_closed
import com.quietmetrix.dashboard.resources.exp_activity_created
import com.quietmetrix.dashboard.resources.exp_activity_details
import com.quietmetrix.dashboard.resources.exp_activity_distribution
import com.quietmetrix.dashboard.resources.exp_activity_ended
import com.quietmetrix.dashboard.resources.exp_activity_paused
import com.quietmetrix.dashboard.resources.exp_activity_rerun
import com.quietmetrix.dashboard.resources.exp_activity_restore
import com.quietmetrix.dashboard.resources.exp_activity_resumed
import com.quietmetrix.dashboard.resources.exp_activity_shipped
import com.quietmetrix.dashboard.resources.exp_activity_started
import com.quietmetrix.dashboard.resources.exp_activity_variants
import com.quietmetrix.dashboard.resources.exp_actor
import com.quietmetrix.dashboard.resources.exp_adjust
import com.quietmetrix.dashboard.resources.exp_adjust_distribution
import com.quietmetrix.dashboard.resources.exp_advanced_setup
import com.quietmetrix.dashboard.resources.exp_ahead
import com.quietmetrix.dashboard.resources.exp_all
import com.quietmetrix.dashboard.resources.exp_all_versions
import com.quietmetrix.dashboard.resources.exp_any_screen
import com.quietmetrix.dashboard.resources.exp_back_setup
import com.quietmetrix.dashboard.resources.exp_baseline
import com.quietmetrix.dashboard.resources.exp_collecting
import com.quietmetrix.dashboard.resources.exp_collecting_title
import com.quietmetrix.dashboard.resources.exp_comparing
import com.quietmetrix.dashboard.resources.exp_completed
import com.quietmetrix.dashboard.resources.exp_connected_acknowledgment
import com.quietmetrix.dashboard.resources.exp_conversion
import com.quietmetrix.dashboard.resources.exp_create_description
import com.quietmetrix.dashboard.resources.exp_create_hint
import com.quietmetrix.dashboard.resources.exp_created_at
import com.quietmetrix.dashboard.resources.exp_created_by
import com.quietmetrix.dashboard.resources.exp_created_via
import com.quietmetrix.dashboard.resources.exp_current_version
import com.quietmetrix.dashboard.resources.exp_deleted
import com.quietmetrix.dashboard.resources.exp_distribution
import com.quietmetrix.dashboard.resources.exp_distribution_draft
import com.quietmetrix.dashboard.resources.exp_distribution_live
import com.quietmetrix.dashboard.resources.exp_distribution_summary
import com.quietmetrix.dashboard.resources.exp_duplicate
import com.quietmetrix.dashboard.resources.exp_edit_variants
import com.quietmetrix.dashboard.resources.exp_end_body
import com.quietmetrix.dashboard.resources.exp_end_experiment
import com.quietmetrix.dashboard.resources.exp_evidence_body
import com.quietmetrix.dashboard.resources.exp_experiment_details
import com.quietmetrix.dashboard.resources.exp_experiment_key
import com.quietmetrix.dashboard.resources.exp_exposed
import com.quietmetrix.dashboard.resources.exp_exposed_installations
import com.quietmetrix.dashboard.resources.exp_find
import com.quietmetrix.dashboard.resources.exp_goal_label
import com.quietmetrix.dashboard.resources.exp_history
import com.quietmetrix.dashboard.resources.exp_in_progress
import com.quietmetrix.dashboard.resources.exp_integration
import com.quietmetrix.dashboard.resources.exp_invalid_field
import com.quietmetrix.dashboard.resources.exp_key_help
import com.quietmetrix.dashboard.resources.exp_label_count
import com.quietmetrix.dashboard.resources.exp_more_actions
import com.quietmetrix.dashboard.resources.exp_new_version
import com.quietmetrix.dashboard.resources.exp_no_experiments
import com.quietmetrix.dashboard.resources.exp_no_matches
import com.quietmetrix.dashboard.resources.exp_not_started
import com.quietmetrix.dashboard.resources.exp_pair_collecting
import com.quietmetrix.dashboard.resources.exp_pair_significant
import com.quietmetrix.dashboard.resources.exp_pause_body
import com.quietmetrix.dashboard.resources.exp_pause_question
import com.quietmetrix.dashboard.resources.exp_percentage
import com.quietmetrix.dashboard.resources.exp_planned
import com.quietmetrix.dashboard.resources.exp_raw_comparison
import com.quietmetrix.dashboard.resources.exp_reached_goal
import com.quietmetrix.dashboard.resources.exp_read_results
import com.quietmetrix.dashboard.resources.exp_ready
import com.quietmetrix.dashboard.resources.exp_relative_explanation
import com.quietmetrix.dashboard.resources.exp_relative_improvement
import com.quietmetrix.dashboard.resources.exp_restore_body
import com.quietmetrix.dashboard.resources.exp_results
import com.quietmetrix.dashboard.resources.exp_results_explanation
import com.quietmetrix.dashboard.resources.exp_results_here
import com.quietmetrix.dashboard.resources.exp_resume_body
import com.quietmetrix.dashboard.resources.exp_retained_rollout
import com.quietmetrix.dashboard.resources.exp_rollout_body
import com.quietmetrix.dashboard.resources.exp_runs_periods
import com.quietmetrix.dashboard.resources.exp_save_details
import com.quietmetrix.dashboard.resources.exp_save_distribution
import com.quietmetrix.dashboard.resources.exp_saved
import com.quietmetrix.dashboard.resources.exp_sdk_schema
import com.quietmetrix.dashboard.resources.exp_search_hint
import com.quietmetrix.dashboard.resources.exp_selected_range
import com.quietmetrix.dashboard.resources.exp_sessions
import com.quietmetrix.dashboard.resources.exp_settings
import com.quietmetrix.dashboard.resources.exp_setup
import com.quietmetrix.dashboard.resources.exp_setup_guide
import com.quietmetrix.dashboard.resources.exp_setup_saved
import com.quietmetrix.dashboard.resources.exp_ship_body
import com.quietmetrix.dashboard.resources.exp_ship_question
import com.quietmetrix.dashboard.resources.exp_ship_version
import com.quietmetrix.dashboard.resources.exp_side_by_side
import com.quietmetrix.dashboard.resources.exp_start
import com.quietmetrix.dashboard.resources.exp_start_body
import com.quietmetrix.dashboard.resources.exp_start_question
import com.quietmetrix.dashboard.resources.exp_start_to_compare
import com.quietmetrix.dashboard.resources.exp_subtitle
import com.quietmetrix.dashboard.resources.exp_success
import com.quietmetrix.dashboard.resources.exp_traffic_participates
import com.quietmetrix.dashboard.resources.exp_traffic_split
import com.quietmetrix.dashboard.resources.exp_unique_installations
import com.quietmetrix.dashboard.resources.exp_variant_id
import com.quietmetrix.dashboard.resources.exp_variant_name
import com.quietmetrix.dashboard.resources.exp_variant_share
import com.quietmetrix.dashboard.resources.exp_variation
import com.quietmetrix.dashboard.resources.exp_version
import com.quietmetrix.dashboard.resources.exp_version_description
import com.quietmetrix.dashboard.resources.exp_version_label
import com.quietmetrix.dashboard.resources.exp_version_live
import com.quietmetrix.dashboard.resources.exp_versions_distribution
import com.quietmetrix.dashboard.resources.exp_view_results
import com.quietmetrix.dashboard.resources.exp_viewing_period
import com.quietmetrix.dashboard.resources.exp_vs_baseline
import com.quietmetrix.dashboard.resources.exp_waiting
import com.quietmetrix.dashboard.resources.exp_waiting_body
import com.quietmetrix.dashboard.resources.exp_where
import com.quietmetrix.dashboard.resources.exp_winner
import com.quietmetrix.dashboard.resources.exp_winner_body
import com.quietmetrix.dashboard.resources.exp_your_experiments
import com.quietmetrix.dashboard.resources.experiment_action_delete
import com.quietmetrix.dashboard.resources.experiment_action_pause
import com.quietmetrix.dashboard.resources.experiment_action_resume
import com.quietmetrix.dashboard.resources.experiment_audience_everyone
import com.quietmetrix.dashboard.resources.experiment_audience_help
import com.quietmetrix.dashboard.resources.experiment_delete_confirm_body
import com.quietmetrix.dashboard.resources.experiment_description_label
import com.quietmetrix.dashboard.resources.experiment_editor_cancel
import com.quietmetrix.dashboard.resources.experiment_editor_countries_label
import com.quietmetrix.dashboard.resources.experiment_editor_name_label
import com.quietmetrix.dashboard.resources.experiment_editor_screen_label
import com.quietmetrix.dashboard.resources.experiment_editor_submit
import com.quietmetrix.dashboard.resources.experiment_editor_title
import com.quietmetrix.dashboard.resources.experiment_explain_question
import com.quietmetrix.dashboard.resources.experiment_goal_event_label
import com.quietmetrix.dashboard.resources.experiment_goal_exposure_only
import com.quietmetrix.dashboard.resources.experiment_impressions_label
import com.quietmetrix.dashboard.resources.experiment_interactions_label
import com.quietmetrix.dashboard.resources.experiment_languages_label
import com.quietmetrix.dashboard.resources.experiment_limit_reached_message
import com.quietmetrix.dashboard.resources.experiment_manage_add_option
import com.quietmetrix.dashboard.resources.experiment_manage_archive
import com.quietmetrix.dashboard.resources.experiment_manage_archive_confirm
import com.quietmetrix.dashboard.resources.experiment_manage_archived
import com.quietmetrix.dashboard.resources.experiment_manage_current_period
import com.quietmetrix.dashboard.resources.experiment_manage_duplicate
import com.quietmetrix.dashboard.resources.experiment_manage_paused_help
import com.quietmetrix.dashboard.resources.experiment_manage_period
import com.quietmetrix.dashboard.resources.experiment_manage_placement
import com.quietmetrix.dashboard.resources.experiment_manage_remove
import com.quietmetrix.dashboard.resources.experiment_manage_rerun
import com.quietmetrix.dashboard.resources.experiment_manage_rerun_confirm
import com.quietmetrix.dashboard.resources.experiment_manage_restore
import com.quietmetrix.dashboard.resources.experiment_manage_share
import com.quietmetrix.dashboard.resources.experiment_manage_split_equally
import com.quietmetrix.dashboard.resources.experiment_manage_total
import com.quietmetrix.dashboard.resources.experiment_manage_traffic
import com.quietmetrix.dashboard.resources.experiment_match_all
import com.quietmetrix.dashboard.resources.experiment_match_any
import com.quietmetrix.dashboard.resources.experiment_match_mode_label
import com.quietmetrix.dashboard.resources.experiment_mode_label
import com.quietmetrix.dashboard.resources.experiment_mode_variants
import com.quietmetrix.dashboard.resources.experiment_mode_visibility
import com.quietmetrix.dashboard.resources.experiment_new
import com.quietmetrix.dashboard.resources.experiment_original_split
import com.quietmetrix.dashboard.resources.experiment_results_unit_note
import com.quietmetrix.dashboard.resources.experiment_revision_cumulative_note
import com.quietmetrix.dashboard.resources.experiment_status_closed
import com.quietmetrix.dashboard.resources.experiment_status_draft
import com.quietmetrix.dashboard.resources.experiment_status_finished
import com.quietmetrix.dashboard.resources.experiment_status_paused
import com.quietmetrix.dashboard.resources.experiment_status_running
import com.quietmetrix.dashboard.resources.experiment_status_shipped
import com.quietmetrix.dashboard.resources.experiment_usage_line
import com.quietmetrix.dashboard.resources.experiments_title
import com.quietmetrix.dashboard.theme.LocalExtendedColors
import com.quietmetrix.dashboard.ui.components.CodeSnippetPanel
import com.quietmetrix.dashboard.ui.components.InlineErrorNotice
import com.quietmetrix.dashboard.ui.components.MaxWidthContainer
import com.quietmetrix.dashboard.ui.components.handCursor
import com.quietmetrix.dashboard.viewmodel.DashboardState
import com.quietmetrix.dashboard.viewmodel.DashboardViewModel
import com.quietmetrix.dashboard.viewmodel.DataSection
import com.quietmetrix.dashboard.viewmodel.Toast
import com.quietmetrix.dashboard.viewmodel.isLoading
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal data class ExperimentWorkspaceActions(
    val select: (String) -> Unit = {},
    val revision: (Int?) -> Unit = {},
    val create: (CreateExperimentRequest, () -> Unit) -> Unit = { _, _ -> },
    val update: (String, UpdateExperimentRequest, () -> Unit) -> Unit = { _, _, _ -> },
    val delete: (String, () -> Unit) -> Unit = { _, _ -> },
    val clearError: () -> Unit = {},
    val help: () -> Unit = {},
    val explain: () -> Unit = {},
    val retry: () -> Unit = {},
)

@Composable
internal fun ExperimentWorkspace(viewModel: DashboardViewModel, state: DashboardState, sizeClass: WindowSizeClass) {
    val explainQuestion = stringResource(Res.string.experiment_explain_question, state.experiments.find { it.key == state.selectedExperimentKey }?.name.orEmpty())
    val createdLabel = stringResource(Res.string.exp_activity_created)
    val savedLabel = stringResource(Res.string.exp_saved)
    val deletedLabel = stringResource(Res.string.exp_deleted)
    MaxWidthContainer(sizeClass = sizeClass, maxWidth = 1436.dp, modifier = Modifier.fillMaxSize()) {
        ExperimentWorkspaceContent(state, ExperimentWorkspaceActions(
            select = viewModel::selectExperiment, revision = viewModel::selectExperimentRevision,
            create = { request, done -> viewModel.createExperiment(request) { viewModel.showToast(Toast("✓", createdLabel)); done() } },
            update = { key, request, done -> viewModel.updateExperiment(key, request) { viewModel.showToast(Toast("✓", savedLabel)); done() } },
            delete = { key, done -> viewModel.deleteExperiment(key) { viewModel.showToast(Toast("✓", deletedLabel)); done() } },
            clearError = viewModel::clearExperimentSaveError, help = viewModel::openExperimentsGuide, explain = { viewModel.openAskDrawer(explainQuestion) },
            retry = { viewModel.navigateTo(state.activeDestination) },
        ))
    }
}

private data class WorkspaceAction(val kind: String, val experiment: ExperimentDto)

/** The production workspace follows the approved HTML; data and mutations come from the existing view model. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExperimentWorkspaceContent(state: DashboardState, actions: ExperimentWorkspaceActions = ExperimentWorkspaceActions()) {
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        ExperimentWorkspaceBody(state, actions)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExperimentWorkspaceBody(state: DashboardState, actions: ExperimentWorkspaceActions) {
    var query by remember(state.currentProjectId) { mutableStateOf("") }
    var filter by remember(state.currentProjectId) { mutableStateOf(ExperimentListFilter.All) }
    var view by remember(state.currentProjectId) { mutableStateOf(ExperimentView.Setup) }
    var createOpen by remember(state.currentProjectId) { mutableStateOf(false) }
    var duplicate by remember { mutableStateOf<ExperimentDto?>(null) }
    var pending by remember { mutableStateOf<WorkspaceAction?>(null) }
    val visible = workspaceExperiments(state.experiments, filter, query)
    val experiment = visible.find { it.key == state.selectedExperimentKey } ?: visible.firstOrNull()
    LaunchedEffect(experiment?.key) {
        if (experiment != null && experiment.key != state.selectedExperimentKey) actions.select(experiment.key)
        view = if (experiment?.status == "draft") ExperimentView.Setup else ExperimentView.Results
    }
    fun open(kind: String, e: ExperimentDto) { actions.clearError(); pending = WorkspaceAction(kind, e) }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("experiment-workspace")) {
        val wide = maxWidth >= 1000.dp
        val body: @Composable () -> Unit = {
            val list: @Composable (Boolean) -> Unit = { horizontal ->
                WorkspaceExperimentList(state, visible, experiment?.key, filter, query,
                    onQuery = { query = it }, onFilter = { filter = it }, onSelect = actions.select, horizontal = horizontal)
            }
            val detail: @Composable () -> Unit = {
                if (experiment == null) {
                    WorkspaceEmpty(stringResource(if (state.experiments.isEmpty()) Res.string.exp_no_experiments else Res.string.exp_no_matches),
                        stringResource(if (state.experiments.isEmpty()) Res.string.exp_create_hint else Res.string.exp_search_hint))
                } else {
                    WorkspaceDetail(experiment, state, view, onView = { view = it; actions.clearError() },
                        onAction = { open(it, experiment) }, onDuplicate = { duplicate = experiment; createOpen = true; actions.clearError() }, actions = actions)
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(34.dp)) {
                    Column(Modifier.width(280.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(end = 24.dp)) { list(false) }
                    Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f)))
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) { detail() }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    list(true)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    detail()
                }
            }
        }
        Column(if (wide) Modifier.fillMaxSize().padding(top = 30.dp) else Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.experiments_title), fontSize = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp)
                    Text(stringResource(Res.string.exp_subtitle), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp)
                }
                if (state.canWriteExperiments) WorkspaceButton(stringResource(Res.string.experiment_new), onClick = { duplicate = null; createOpen = true; actions.clearError() }, enabled = !state.experimentSaving)
            }
            state.sectionErrors[DataSection.Experiments]?.let { InlineErrorNotice(it, actions.retry) }
            if (state.experimentLimitReached) Text(stringResource(Res.string.experiment_limit_reached_message, state.experimentLimit ?: 0), color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
            if (state.isLoading(DataSection.Experiments) && state.experiments.isEmpty()) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = LocalExtendedColors.current.lime)
            } else if (wide) {
                Box(Modifier.weight(1f)) { body() }
            } else body()
        }
    }
    if (createOpen) WorkspaceCreateDialog(duplicate, state, actions, onDismiss = { createOpen = false }, onCreated = { createOpen = false; view = ExperimentView.Setup; query = ""; filter = ExperimentListFilter.All })
    pending?.let { action ->
        WorkspaceActionDialog(action, state, actions, onDismiss = { pending = null }, onSuccess = {
            pending = null
            if (action.kind in setOf("start", "resume", "ship", "end")) view = ExperimentView.Results
            if (action.kind in setOf("rerun", "restore")) { filter = ExperimentListFilter.All; view = ExperimentView.Setup }
        })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkspaceExperimentList(state: DashboardState, visible: List<ExperimentDto>, selected: String?, filter: ExperimentListFilter, query: String,
    onQuery: (String) -> Unit, onFilter: (ExperimentListFilter) -> Unit, onSelect: (String) -> Unit, horizontal: Boolean) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(13.dp)) {
        if (!horizontal) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(Res.string.exp_your_experiments), fontSize = 14.sp, color = muted)
            Text(state.experiments.count { !it.archived }.toString(), fontSize = 14.sp, color = muted)
        }
        OutlinedTextField(query, onQuery, Modifier.fillMaxWidth().testTag("experiment-search"), placeholder = { Text(stringResource(Res.string.exp_find), fontSize = 14.sp) }, singleLine = true,
            shape = RoundedCornerShape(9.dp), textStyle = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for ((option, label) in listOf(ExperimentListFilter.All to Res.string.exp_all, ExperimentListFilter.Running to Res.string.experiment_status_running, ExperimentListFilter.Draft to Res.string.experiment_status_draft)) {
                val count = workspaceExperiments(state.experiments, option, "").size
                TextButton({ onFilter(option) }, shape = RoundedCornerShape(7.dp), contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp),
                    colors = ButtonDefaults.textButtonColors(containerColor = if (filter == option) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                        contentColor = if (filter == option) MaterialTheme.colorScheme.onSurface else muted), modifier = Modifier.height(32.dp)) {
                    Text(stringResource(Res.string.exp_label_count, stringResource(label), count), fontSize = 13.sp)
                }
            }
            if (state.experiments.any { it.archived }) TextButton({ onFilter(if (filter == ExperimentListFilter.Archived) ExperimentListFilter.All else ExperimentListFilter.Archived) }, modifier = Modifier.height(32.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(stringResource(Res.string.experiment_manage_archived), color = if (filter == ExperimentListFilter.Archived) workspaceLavenderInk() else muted, fontSize = 13.sp)
            }
        }
        if (visible.isEmpty()) Text(stringResource(Res.string.exp_no_matches), color = muted, fontSize = 14.sp)
        else if (horizontal) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(visible, key = { it.key }) { e -> WorkspaceListItem(e, selected == e.key, { onSelect(e.key) }, Modifier.width(235.dp)) }
        } else {
            var previous = -1
            for (e in visible) {
                val group = when (e.status) { "active", "paused" -> 0; "draft" -> 1; else -> 2 }
                if (group != previous) {
                    Text(stringResource(listOf(Res.string.exp_in_progress, Res.string.exp_planned, Res.string.exp_completed)[group]).uppercase(), fontSize = 12.sp, letterSpacing = 1.2.sp,
                        color = muted, modifier = Modifier.padding(start = 12.dp, top = if (previous == -1) 0.dp else 17.dp, bottom = 4.dp))
                    previous = group
                }
                WorkspaceListItem(e, selected == e.key, { onSelect(e.key) })
            }
        }
        usageLabelArgs(state.experiments.count { it.status in setOf("draft", "active", "paused") }, state.experimentLimit)?.let { (count, limit) ->
            Text(stringResource(Res.string.experiment_usage_line, count, limit), color = muted, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun WorkspaceListItem(e: ExperimentDto, selected: Boolean, onSelect: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalExtendedColors.current
    Surface(modifier.fillMaxWidth().testTag("experiment-list-${e.key}").handCursor().clip(RoundedCornerShape(11.dp)).clickable(onClick = onSelect),
        color = if (selected) c.lime.copy(alpha = .065f) else Color.Transparent,
        shape = RoundedCornerShape(11.dp), border = if (selected) BorderStroke(1.dp, c.lime.copy(alpha = .22f)) else null) {
        Row(Modifier.heightIn(min = 78.dp)) {
            Box(Modifier.padding(top = 17.dp, bottom = 17.dp).width(3.dp).height(43.dp).background(if (selected) c.lime else Color.Transparent))
            Column(Modifier.padding(horizontal = 11.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(e.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    e.screen?.let { Text(humanizeExperimentKey(it), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(WorkspaceGlyph.Separator, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text(workspaceStatus(e.status), fontSize = 12.sp, color = if (e.status == "active") workspaceLimeInk() else if (e.status == "shipped") workspaceLavenderInk() else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun WorkspaceDetail(e: ExperimentDto, state: DashboardState, view: ExperimentView, onView: (ExperimentView) -> Unit, onAction: (String) -> Unit, onDuplicate: () -> Unit, actions: ExperimentWorkspaceActions) {
    val canEdit = state.canWriteExperiments && !e.archived
    var menu by remember(e.key) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(25.dp)) {
        BoxWithConstraints {
            val compact = maxWidth < 540.dp
            val heading: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WorkspaceStatusBadge(e.status)
                    Text(e.name, fontSize = 29.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.7).sp, lineHeight = 35.sp)
                    val date = e.endedAt ?: e.startedAt
                    Text(listOfNotNull(e.screen?.let(::humanizeExperimentKey), date?.take(10) ?: stringResource(Res.string.exp_not_started)).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                }
            }
            val buttons: @Composable () -> Unit = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (state.canWriteExperiments) {
                        val primary = when { e.archived -> "restore"; e.status == "draft" -> "start"; e.status == "active" -> "pause"; e.status == "paused" -> "resume"; else -> "duplicate" }
                        WorkspaceButton(stringResource(workspaceActionLabel(primary)), primary = primary in setOf("start", "resume"), enabled = !state.experimentSaving,
                            onClick = { if (primary == "duplicate") onDuplicate() else onAction(primary) })
                        Box {
                            WorkspaceButton("⋯", onClick = { menu = true }, enabled = !state.experimentSaving, modifier = Modifier.testTag("experiment-more-actions"), description = stringResource(Res.string.exp_more_actions))
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text(stringResource(Res.string.experiment_manage_duplicate)) }, onClick = { menu = false; onDuplicate() })
                                if (canEdit && e.status in setOf("active", "paused", "ended")) DropdownMenuItem(text = { Text(stringResource(Res.string.exp_ship_version)) }, onClick = { menu = false; onAction("ship") })
                                if (canEdit && e.status in setOf("active", "paused")) DropdownMenuItem(text = { Text(stringResource(Res.string.exp_end_experiment)) }, onClick = { menu = false; onAction("end") })
                                if (canEdit && e.status in setOf("ended", "shipped", "closed")) {
                                    DropdownMenuItem(text = { Text(stringResource(Res.string.experiment_manage_rerun)) }, onClick = { menu = false; onAction("rerun") })
                                    DropdownMenuItem(text = { Text(stringResource(Res.string.experiment_manage_archive)) }, onClick = { menu = false; onAction("archive") })
                                }
                                if (!e.archived && e.status in setOf("draft", "ended", "shipped", "closed")) DropdownMenuItem(text = { Text(stringResource(Res.string.experiment_action_delete), color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onAction("delete") })
                            }
                        }
                    }
                }
            }
            if (compact) Column(verticalArrangement = Arrangement.spacedBy(15.dp)) { heading(Modifier.fillMaxWidth()); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { buttons() } }
            else Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Top) { heading(Modifier.weight(1f)); Box(Modifier.padding(top = 36.dp)) { buttons() } }
        }
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(25.dp)) {
                for ((option, label) in listOf(ExperimentView.Setup to Res.string.exp_setup, ExperimentView.Results to Res.string.exp_results, ExperimentView.Settings to Res.string.exp_settings, ExperimentView.History to Res.string.exp_history)) {
                    Column(Modifier.testTag("experiment-tab-${option.name.lowercase()}").handCursor().clickable { onView(option) }) {
                        Text(stringResource(label), fontSize = 14.sp, fontWeight = if (view == option) FontWeight.SemiBold else FontWeight.Normal, color = if (view == option) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 14.dp))
                        if (view == option) HorizontalDivider(Modifier.width(44.dp), thickness = 2.dp, color = LocalExtendedColors.current.lime)
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        if (state.experimentSaving) LinearProgressIndicator(Modifier.fillMaxWidth(), color = LocalExtendedColors.current.lime)
        state.experimentSaveError?.let { InlineErrorNotice(it) }
        when (view) {
            ExperimentView.Setup -> WorkspaceSetup(e, canEdit && e.status in setOf("draft", "active", "paused"), onAction)
            ExperimentView.Results -> WorkspaceResults(e, state, onSetup = { onView(ExperimentView.Setup) })
            ExperimentView.Settings -> WorkspaceSettings(e, state, actions, onAction)
            ExperimentView.History -> WorkspaceHistory(e, state.selectedExperimentRevision, onRevision = { actions.revision(it); onView(ExperimentView.Results) })
        }
        if (view != ExperimentView.History && view != ExperimentView.Results) WorkspaceIntegration(e, actions.help, actions.explain)
    }
}

@Composable
private fun WorkspaceStatusBadge(status: String) {
    val c = LocalExtendedColors.current
    val ink = if (status == "active") workspaceLimeInk() else if (status == "shipped") workspaceLavenderInk() else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(color = if (status in setOf("active", "shipped")) ink.copy(alpha = .08f) else MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(6.dp)) {
        Text(workspaceStatus(status), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ink, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
    }
}

@Composable
private fun workspaceStatus(status: String): String = stringResource(when (status) {
    "active" -> Res.string.experiment_status_running; "paused" -> Res.string.experiment_status_paused; "ended" -> Res.string.experiment_status_finished
    "shipped" -> Res.string.experiment_status_shipped; "closed" -> Res.string.experiment_status_closed; else -> Res.string.experiment_status_draft
})

private fun workspaceActionLabel(action: String): StringResource = when (action) {
    "start" -> Res.string.exp_start; "pause" -> Res.string.experiment_action_pause; "resume" -> Res.string.experiment_action_resume
    "ship" -> Res.string.exp_ship_version; "end" -> Res.string.exp_end_experiment; "delete" -> Res.string.experiment_action_delete
    "rerun" -> Res.string.experiment_manage_rerun; "archive" -> Res.string.experiment_manage_archive; "restore" -> Res.string.experiment_manage_restore
    else -> Res.string.exp_duplicate
}

@Composable
private fun WorkspaceButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, description: String? = null) {
    val c = LocalExtendedColors.current
    OutlinedButton(onClick, modifier.heightIn(min = 42.dp).handCursor().then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier), enabled = enabled,
        shape = RoundedCornerShape(9.dp), border = BorderStroke(1.dp, if (primary) c.lime else MaterialTheme.colorScheme.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = if (primary) c.lime else MaterialTheme.colorScheme.surface, contentColor = if (primary) c.onLime else MaterialTheme.colorScheme.onSurface),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp)) { Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun WorkspacePanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shape = RoundedCornerShape(16.dp)) { Column(content = content) }
}

@Composable
private fun WorkspaceEmpty(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 45.dp, horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(WorkspaceGlyph.Chart, fontSize = 38.sp, color = workspaceLavenderInk())
        Text(title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
    }
}

@Composable
private fun WorkspaceSectionHeading(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onAction) { Text(action, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkspaceSetup(e: ExperimentDto, editable: Boolean, onAction: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        WorkspaceSectionHeading(stringResource(Res.string.exp_comparing), if (editable) stringResource(Res.string.exp_edit_variants) else null, { onAction("variants") })
        WorkspacePanel {
            BoxWithConstraints {
                val stacked = maxWidth < 440.dp || e.variants.size > 3
                val cells: @Composable (Boolean) -> Unit = { vertical ->
                    for ((index, variant) in e.variants.withIndex()) {
                        val modifier = if (vertical) Modifier.fillMaxWidth() else Modifier.widthIn(min = 0.dp)
                        WorkspaceVariant(variant, index, e.status in setOf("ended", "shipped", "closed"), modifier)
                        if (index < e.variants.lastIndex && vertical) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
                if (stacked) Column { cells(true) }
                else Row {
                    e.variants.forEachIndexed { index, variant ->
                        if (index > 0) Box(Modifier.width(1.dp).height(210.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        WorkspaceVariant(variant, index, e.status in setOf("ended", "shipped", "closed"), Modifier.weight(1f))
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal = 23.dp, vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.exp_traffic_participates, "${e.trafficPercent}%"), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (editable) TextButton({ onAction("allocation") }) { Text(stringResource(Res.string.exp_adjust), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            WorkspaceFact(stringResource(Res.string.exp_success), experimentGoalLabel(e) ?: stringResource(Res.string.experiment_goal_exposure_only), Modifier.weight(1f))
            WorkspaceFact(stringResource(Res.string.exp_where), e.screen?.let(::humanizeExperimentKey) ?: stringResource(Res.string.exp_any_screen), Modifier.weight(1f))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
        val retained = e.status == "draft" && e.history.lastOrNull()?.status == "shipped"
        Text(stringResource(when { retained -> Res.string.exp_retained_rollout; e.status == "draft" -> Res.string.exp_ready; e.status == "paused" -> Res.string.experiment_manage_paused_help; e.status == "active" -> Res.string.exp_collecting; else -> Res.string.exp_setup_saved }), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WorkspaceVariant(v: VariantDto, index: Int, finished: Boolean, modifier: Modifier) {
    val accent = if (index == 0) MaterialTheme.colorScheme.onSurfaceVariant else workspaceLavenderInk()
    Column(modifier.padding(23.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
            WorkspaceLetter(index)
            Text(stringResource(if (index == 0) Res.string.exp_baseline else Res.string.exp_variation), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
        Text(v.displayLabel(), fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Text(v.description.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.heightIn(min = 42.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(if (finished) Res.string.experiment_original_split else Res.string.exp_traffic_split), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(stringResource(Res.string.exp_percentage, v.weight), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            Box(Modifier.fillMaxWidth(v.weight.coerceIn(0,100) / 100f).fillMaxHeight().background(accent))
        }
    }
}

@Composable
private fun WorkspaceLetter(index: Int) {
    Surface(shape = RoundedCornerShape(7.dp), color = if (index == 0) MaterialTheme.colorScheme.surfaceVariant else workspaceLavenderInk().copy(alpha = .07f),
        border = BorderStroke(1.dp, if (index == 0) MaterialTheme.colorScheme.outlineVariant else workspaceLavenderInk().copy(alpha = .25f))) {
        Box(Modifier.size(27.dp), contentAlignment = Alignment.Center) { Text(('A' + index).toString(), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (index == 0) MaterialTheme.colorScheme.onSurface else workspaceLavenderInk()) }
    }
}

@Composable
private fun WorkspaceFact(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(value, fontSize = 15.sp) }
}

@Composable
private fun WorkspaceResults(e: ExperimentDto, state: DashboardState, onSetup: () -> Unit) {
    val result = currentExperimentResults(state, e)
    val shown = result?.experiment ?: e
    val metrics = result?.variants.orEmpty()
    val c = LocalExtendedColors.current
    Column(verticalArrangement = Arrangement.spacedBy(23.dp)) {
        state.sectionErrors[DataSection.ExperimentResults]?.let { InlineErrorNotice(it) }
        if (state.isLoading(DataSection.ExperimentResults) && result == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.lime)
        } else if (e.status == "draft" && state.selectedExperimentRevision == null) {
            WorkspaceEmpty(stringResource(Res.string.exp_results_here), stringResource(Res.string.exp_start_to_compare))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { WorkspaceButton(stringResource(Res.string.exp_back_setup), onSetup) }
        } else {
            if (state.selectedExperimentRevision != null) Text(stringResource(Res.string.exp_viewing_period, shown.runNumber, shown.revision), color = workspaceLavenderInk(), fontSize = 14.sp)
            val shipped = shown.status == "shipped"
            val selectedVariant = shown.variants.find { it.name == shown.selectedVariant }
            val comparison = result?.comparison
            val ahead = if (shown.variants.size == 2) shown.variants.mapNotNull { v -> metrics.find { it.name == v.name }?.rate?.let { v to it } }.takeIf { it.size == 2 && it[0].second != it[1].second }?.maxByOrNull { it.second }?.first else null
            val winner = comparison?.takeIf { it.significant }?.winner?.let { id -> shown.variants.find { it.name == id } }
            val title = when {
                shipped && selectedVariant != null -> stringResource(Res.string.exp_version_live, selectedVariant.displayLabel())
                winner != null -> stringResource(Res.string.exp_winner, winner.displayLabel())
                ahead != null -> stringResource(Res.string.exp_ahead, ahead.displayLabel())
                else -> stringResource(Res.string.exp_collecting_title)
            }
            val body = when {
                shipped -> stringResource(Res.string.exp_rollout_body)
                winner != null -> stringResource(Res.string.exp_winner_body)
                else -> stringResource(Res.string.exp_evidence_body)
            }
            WorkspacePanel {
                Row(Modifier.padding(22.dp), horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                    Text(if (shipped) "✓" else "◷", fontSize = 22.sp, color = if (shipped) workspaceLimeInk() else workspaceLavenderInk())
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                    }
                }
            }
            if (metrics.isEmpty() || metrics.all { it.impressions == null && it.interactions == null }) {
                WorkspaceEmpty(stringResource(Res.string.exp_waiting), stringResource(Res.string.exp_waiting_body))
            } else {
                val summary = experimentSummary(shown, result)
                val installations = result?.unit == "installations"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    WorkspaceMetric(stringResource(if (installations) Res.string.exp_exposed_installations else Res.string.experiment_impressions_label), summary.exposures?.let(::formatCount) ?: "—", stringResource(Res.string.exp_all_versions), Modifier.weight(1f))
                    WorkspaceMetric(stringResource(if (installations) Res.string.exp_reached_goal else Res.string.experiment_interactions_label), summary.goals?.let(::formatCount) ?: "—", stringResource(if (installations) Res.string.exp_unique_installations else Res.string.exp_sessions), Modifier.weight(1f))
                    if (shown.variants.size == 2) WorkspaceMetric(stringResource(Res.string.exp_vs_baseline), summary.relativeImprovement?.let(::formatWorkspaceImprovement) ?: "—", stringResource(Res.string.exp_relative_improvement), Modifier.weight(1f), lavender = true)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                WorkspaceSectionHeading(stringResource(Res.string.exp_side_by_side))
                WorkspacePanel {
                    BoxWithConstraints {
                        Column(Modifier.horizontalScroll(rememberScrollState()).width(maxOf(560.dp, maxWidth))) {
                            Row(Modifier.fillMaxWidth().padding(17.dp)) {
                                Text(stringResource(Res.string.exp_version), Modifier.weight(1.8f), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                for (id in listOf(Res.string.exp_exposed, Res.string.exp_reached_goal, Res.string.exp_conversion)) Text(stringResource(id), Modifier.weight(1f), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            shown.variants.forEachIndexed { index, v ->
                                val metric = metrics.find { it.name == v.name }
                                Row(Modifier.fillMaxWidth().padding(18.dp).testTag("experiment-result-${v.name}"), verticalAlignment = Alignment.CenterVertically) {
                                    Row(Modifier.weight(1.8f), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                                        WorkspaceLetter(index)
                                        Column(Modifier.weight(1f)) { Text(v.displayLabel(), fontSize = 14.sp); Text(stringResource(if (index == 0) Res.string.exp_baseline else Res.string.exp_variation), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
                                    }
                                    Text(metric?.impressions?.let(::formatCount) ?: "—", Modifier.weight(1f), fontSize = 15.sp)
                                    Text(metric?.interactions?.let(::formatCount) ?: "—", Modifier.weight(1f), fontSize = 15.sp)
                                    Text(metric?.rate?.let { formatPercent(it, 2) } ?: "—", Modifier.weight(1f), fontSize = 15.sp, color = if (index == 0) MaterialTheme.colorScheme.onSurface else workspaceLavenderInk())
                                }
                                if (index != shown.variants.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f))
                            }
                        }
                    }
                }
                if (shown.variants.size > 2) result?.comparisons?.forEach { comparison ->
                    val label = shown.variants.find { it.name == comparison.challenger }?.displayLabel() ?: comparison.challenger
                    Text(stringResource(if (comparison.significant) Res.string.exp_pair_significant else Res.string.exp_pair_collecting, label), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(stringResource(if (result?.basis == "since_revision_started") Res.string.experiment_revision_cumulative_note else Res.string.exp_selected_range), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            WorkspaceDisclosure(stringResource(Res.string.exp_read_results)) {
                Text(stringResource(if (result?.unit == "installations") Res.string.exp_results_explanation else Res.string.experiment_results_unit_note), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(Res.string.exp_relative_explanation), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                result?.comparisons.orEmpty().ifEmpty { listOfNotNull(result?.comparison) }.forEach { comparison ->
                    Text(stringResource(Res.string.exp_raw_comparison, comparison.baseline, comparison.challenger, formatPValue(comparison.pValue)), fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                }
                ExperimentDurationGuidance(shown, result, state.expertMode)
            }
        }
    }
}

@Composable
private fun WorkspaceMetric(label: String, value: String, subtitle: String, modifier: Modifier, lavender: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        Text(value, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.8).sp, color = if (lavender) workspaceLavenderInk() else MaterialTheme.colorScheme.onSurface)
        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    }
}

@Composable
private fun WorkspaceDisclosure(title: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by remember(title) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
        Row(Modifier.fillMaxWidth().handCursor().clickable { expanded = !expanded }.padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(if (expanded) "−" else "+", fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (expanded) content()
    }
}

@Composable
private fun WorkspaceIntegration(e: ExperimentDto, onHelp: () -> Unit, onExplain: () -> Unit) {
    WorkspaceDisclosure(stringResource(Res.string.exp_integration)) {
        for ((label, value) in listOf(Res.string.exp_experiment_key to e.key, Res.string.experiment_editor_screen_label to (e.screen ?: "—"), Res.string.experiment_goal_event_label to (e.goalEvent ?: "—"), Res.string.experiment_manage_placement to (e.placementKey ?: "—"),
            Res.string.experiment_mode_label to e.mode,
            Res.string.experiment_editor_countries_label to (e.countries?.joinToString(", ") ?: stringResource(Res.string.experiment_audience_everyone)),
            Res.string.experiment_languages_label to (e.languages?.joinToString(", ") ?: stringResource(Res.string.experiment_audience_everyone)),
            Res.string.experiment_match_mode_label to e.matchMode,
            Res.string.exp_sdk_schema to e.configSchema.toString(),
            Res.string.exp_created_at to (e.createdAt ?: "—"), Res.string.exp_created_by to (e.createdBy ?: "—"),
            Res.string.exp_created_via to (e.creationSource ?: "—"))) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Text(stringResource(label), Modifier.width(145.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(value, fontSize = 13.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f)) }
        }
        Text(stringResource(Res.string.experiment_manage_period, e.runNumber, e.revision), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        CodeSnippetPanel(e, onExplain = onExplain)
        TextButton(onHelp) { Text(stringResource(Res.string.exp_setup_guide)) }
    }
}

@Composable
private fun WorkspaceHistory(e: ExperimentDto, selectedRevision: Int?, onRevision: (Int?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        WorkspaceSectionHeading(stringResource(Res.string.exp_runs_periods))
        WorkspaceButton(stringResource(Res.string.experiment_manage_current_period), { onRevision(null) }, primary = selectedRevision == null)
        for (period in e.history.asReversed()) WorkspacePanel {
            Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(stringResource(Res.string.experiment_manage_period, period.runNumber, period.revision), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(listOfNotNull(period.startedAt?.take(10), period.endedAt?.take(10)).joinToString(" – "), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                WorkspaceButton(stringResource(Res.string.exp_view_results), { onRevision(period.revision) })
            }
        }
        WorkspaceSectionHeading(stringResource(Res.string.exp_activity))
        val creation = if (e.activity.none { it.action == "created" }) listOfNotNull(e.createdAt?.let { ExperimentActivityDto("created", it, e.createdBy, 0) }) else emptyList()
        val events = creation + e.activity
        for (event in events.asReversed()) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                Text(WorkspaceGlyph.Clock, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 20.sp)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(stringResource(activityLabel(event.action)), fontSize = 15.sp)
                    Text(listOfNotNull(event.at.replace('T', ' ').take(19), event.actor?.let { stringResource(Res.string.exp_actor, it) }).joinToString(" · "), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    event.details?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f))
        }
    }
}

private fun activityLabel(action: String): StringResource = when (action) {
    "created" -> Res.string.exp_activity_created; "started" -> Res.string.exp_activity_started; "resumed" -> Res.string.exp_activity_resumed
    "paused" -> Res.string.exp_activity_paused; "ended" -> Res.string.exp_activity_ended; "shipped" -> Res.string.exp_activity_shipped
    "closed" -> Res.string.exp_activity_closed; "distribution_updated" -> Res.string.exp_activity_distribution
    "variants_updated" -> Res.string.exp_activity_variants; "rerun" -> Res.string.exp_activity_rerun; "archive" -> Res.string.exp_activity_archive
    "restore" -> Res.string.exp_activity_restore; else -> Res.string.exp_activity_details
}

@Stable
private class WorkspaceEditor(e: ExperimentDto?, copy: Boolean = false) {
    val icon = e?.iconKey
    var name by mutableStateOf(e?.name?.let { if (copy) "$it copy" else it }.orEmpty())
    var key by mutableStateOf(e?.key?.takeIf { !copy } ?: suggestedExperimentKey(name))
    var screen by mutableStateOf(e?.screen.orEmpty())
    var description by mutableStateOf(e?.description.orEmpty())
    var goal by mutableStateOf(e?.goalEvent.orEmpty())
    var goalLabel by mutableStateOf(e?.goalLabel.orEmpty())
    var placement by mutableStateOf(e?.placementKey.orEmpty())
    var mode by mutableStateOf(e?.mode ?: "variants")
    var countries by mutableStateOf(e?.countries?.joinToString(", ").orEmpty())
    var languages by mutableStateOf(e?.languages?.joinToString(", ").orEmpty())
    var match by mutableStateOf(e?.matchMode ?: "all")
    var traffic by mutableStateOf((e?.trafficPercent ?: 100).toString())
    var variants by mutableStateOf(e?.variants ?: listOf(VariantDto("a", 50), VariantDto("b", 50)))
    val countryCodes get() = parseCountryList(countries)
    val languageCodes get() = languages.split(',', ' ', '\n').map { it.trim().substringBefore('-').lowercase() }.filter { it.isNotEmpty() }.distinct()
    val valid get() = name.isNotBlank() && name.length <= 255 && isValidExperimentKey(key) && screen.length <= 128 &&
        goalLabel.length <= 100 && (goal.isBlank() || goal.matches(Regex("^[A-Za-z][A-Za-z0-9_.-]{0,63}$"))) &&
        placement.length <= 64 && countryCodes.invalidTokens.isEmpty() && languageCodes.all { it.matches(Regex("^[a-z]{2,3}$")) } &&
        traffic.toIntOrNull() in 1..100 && validWorkspaceVariants(variants, mode)
    fun create() = CreateExperimentRequest(key = key, name = name.trim(), screen = screen.trim().takeIf { it.isNotEmpty() }, description = description.trim().takeIf { it.isNotEmpty() },
        variants = variants, iconKey = icon, trafficPercent = traffic.toInt(), countries = countryCodes.normalized.takeIf { it.isNotEmpty() }, mode = mode,
        placementKey = placement.trim().ifBlank { screen.trim().ifBlank { key } }, bPercent = variants.takeIf { it.size == 2 }?.get(1)?.weight,
        languages = languageCodes.takeIf { it.isNotEmpty() }, matchMode = match, goalEvent = goal.trim().takeIf { it.isNotEmpty() }, goalLabel = goalLabel.trim().takeIf { it.isNotEmpty() })
}

@Composable
private fun WorkspaceCreateDialog(source: ExperimentDto?, state: DashboardState, actions: ExperimentWorkspaceActions, onDismiss: () -> Unit, onCreated: () -> Unit) {
    val currentLabel = stringResource(Res.string.exp_current_version)
    val newLabel = stringResource(Res.string.exp_new_version)
    val editor = remember(source?.key) { WorkspaceEditor(source, copy = source != null).apply {
        if (source == null) variants = listOf(VariantDto("a", 50, currentLabel), VariantDto("b", 50, newLabel))
    } }
    WorkspaceDialog(stringResource(if (source == null) Res.string.experiment_editor_title else Res.string.experiment_manage_duplicate), state,
        stringResource(Res.string.experiment_editor_submit), enabled = editor.valid, onDismiss = onDismiss,
        onSave = { actions.create(editor.create(), onCreated) }) {
        Text(stringResource(Res.string.exp_create_description), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        WorkspaceDefinitionFields(editor, draft = true, editable = true)
        WorkspaceDisclosure(stringResource(Res.string.exp_versions_distribution)) {
            WorkspaceVariantEditor(editor.variants, { editor.variants = it }, allowIds = true, mode = editor.mode)
            WorkspaceField(stringResource(Res.string.experiment_manage_traffic), editor.traffic, { editor.traffic = it }, error = editor.traffic.toIntOrNull() !in 1..100)
        }
        WorkspaceDisclosure(stringResource(Res.string.exp_advanced_setup)) {
            WorkspaceField(stringResource(Res.string.exp_experiment_key), editor.key, { editor.key = it }, error = !isValidExperimentKey(editor.key))
            Text(stringResource(Res.string.exp_key_help), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            WorkspaceAudienceFields(editor)
        }
    }
}

@Composable
private fun WorkspaceSettings(e: ExperimentDto, state: DashboardState, actions: ExperimentWorkspaceActions, onAction: (String) -> Unit) {
    val editor = remember(e.key, e.revision, e.name, e.screen, e.description, e.goalEvent, e.goalLabel) { WorkspaceEditor(e) }
    val editable = state.canWriteExperiments && !e.archived && e.status in setOf("draft", "active", "paused")
    val draft = e.status == "draft"
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        WorkspaceSectionHeading(stringResource(Res.string.exp_experiment_details))
        WorkspaceDefinitionFields(editor, draft, editable)
        if (draft && editable) WorkspaceDisclosure(stringResource(Res.string.exp_advanced_setup)) { WorkspaceAudienceFields(editor) }
        WorkspaceSectionHeading(stringResource(Res.string.exp_distribution))
        WorkspacePanel {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.exp_distribution_summary, e.trafficPercent, e.variants.mapIndexed { i, v -> "${'A' + i} ${v.weight}%" }.joinToString(" / ")), fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (editable) TextButton({ onAction("allocation") }) { Text(stringResource(Res.string.exp_adjust)) }
            }
        }
        if (editable) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            WorkspaceButton(stringResource(Res.string.exp_save_details), primary = true, enabled = editor.valid && !state.experimentSaving, onClick = {
                actions.update(e.key, UpdateExperimentRequest(name = editor.name.trim(), screen = editor.screen.trim(), description = editor.description.trim(),
                    goalEvent = editor.goal.takeIf { draft }, goalLabel = editor.goalLabel.takeIf { draft },
                    variants = editor.variants.takeIf { draft }, bPercent = editor.variants.takeIf { draft && it.size == 2 }?.get(1)?.weight,
                    countries = editor.countryCodes.normalized.takeIf { draft }, languages = editor.languageCodes.takeIf { draft },
                    mode = editor.mode.takeIf { draft }, placementKey = editor.placement.trim().ifBlank { editor.screen.trim().ifBlank { e.key } }.takeIf { draft }, matchMode = editor.match.takeIf { draft },
                    expectedRevision = e.revision), {})
            })
        }
    }
}

@Composable
private fun WorkspaceDefinitionFields(editor: WorkspaceEditor, draft: Boolean, editable: Boolean) {
    WorkspaceField(stringResource(Res.string.experiment_editor_name_label), editor.name, { editor.name = it }, enabled = editable, error = editor.name.length > 255)
    WorkspaceField(stringResource(Res.string.experiment_editor_screen_label), editor.screen, { editor.screen = it }, enabled = editable, error = editor.screen.length > 128)
    WorkspaceField(stringResource(Res.string.experiment_description_label), editor.description, { editor.description = it }, enabled = editable, multiline = true)
    WorkspaceField(stringResource(Res.string.experiment_goal_event_label), editor.goal, { editor.goal = it }, enabled = editable && draft,
        error = editor.goal.isNotBlank() && !editor.goal.matches(Regex("^[A-Za-z][A-Za-z0-9_.-]{0,63}$")))
    if (draft && editor.goal.isBlank()) Text(stringResource(Res.string.experiment_goal_exposure_only), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    WorkspaceField(stringResource(Res.string.exp_goal_label), editor.goalLabel, { editor.goalLabel = it }, enabled = editable && draft, error = editor.goalLabel.length > 100)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkspaceAudienceFields(editor: WorkspaceEditor) {
    WorkspaceField(stringResource(Res.string.experiment_manage_placement), editor.placement, { editor.placement = it }, error = editor.placement.length > 64)
    Text(stringResource(Res.string.experiment_mode_label), fontSize = 14.sp)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((mode, label) in listOf("variants" to Res.string.experiment_mode_variants, "visibility" to Res.string.experiment_mode_visibility)) FilterChip(editor.mode == mode, {
            editor.mode = mode
            if (mode == "visibility" && editor.variants.size != 2) editor.variants = listOf(editor.variants[0].copy(weight = 50), editor.variants[1].copy(weight = 50))
        }, label = { Text(stringResource(label), fontSize = 14.sp) })
    }
    WorkspaceField(stringResource(Res.string.experiment_editor_countries_label), editor.countries, { editor.countries = it }, error = editor.countryCodes.invalidTokens.isNotEmpty())
    WorkspaceField(stringResource(Res.string.experiment_languages_label), editor.languages, { editor.languages = it }, error = editor.languageCodes.any { !it.matches(Regex("^[a-z]{2,3}$")) })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((mode, label) in listOf("all" to Res.string.experiment_match_all, "any" to Res.string.experiment_match_any)) FilterChip(editor.match == mode, { editor.match = mode }, label = { Text(stringResource(label), fontSize = 14.sp) })
    }
    Text(stringResource(Res.string.experiment_audience_help), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun WorkspaceField(label: String, value: String, onChange: (String) -> Unit, enabled: Boolean = true, error: Boolean = false, multiline: Boolean = false) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label, fontSize = 14.sp) }, enabled = enabled, isError = error,
        singleLine = !multiline, minLines = if (multiline) 2 else 1, shape = RoundedCornerShape(9.dp),
        textStyle = MaterialTheme.typography.bodyMedium, supportingText = if (error) ({ Text(stringResource(Res.string.exp_invalid_field)) }) else null)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkspaceVariantEditor(variants: List<VariantDto>, onChange: (List<VariantDto>) -> Unit, allowIds: Boolean, mode: String) {
    for ((index, v) in variants.withIndex()) {
        fun update(next: VariantDto) { onChange(variants.mapIndexed { i, current -> if (i == index) next else current }) }
        WorkspacePanel {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    WorkspaceLetter(index)
                    if (allowIds && mode != "visibility" && variants.size > 2) TextButton({ onChange(variants.filterIndexed { i, _ -> i != index }) }) { Text(stringResource(Res.string.experiment_manage_remove)) }
                }
                WorkspaceField(stringResource(Res.string.exp_version_label), v.label.orEmpty(), { update(v.copy(label = it)) }, error = (v.label?.length ?: 0) > 100)
                WorkspaceField(stringResource(Res.string.exp_version_description), v.description.orEmpty(), { update(v.copy(description = it)) }, multiline = true, error = (v.description?.length ?: 0) > 500)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { WorkspaceField(stringResource(Res.string.exp_variant_id), v.name, { update(v.copy(name = it)) }, enabled = allowIds, error = !isValidVariantName(v.name)) }
                    Box(Modifier.weight(1f)) { WorkspaceField(stringResource(Res.string.experiment_manage_share), v.weight.takeIf { it >= 0 }?.toString().orEmpty(), { update(v.copy(weight = it.toIntOrNull() ?: -1)) }, error = v.weight !in (if (mode == "legacy") 1..99 else 0..100)) }
                }
            }
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (allowIds && mode != "visibility" && variants.size < 5) TextButton({
            val next = ('a'..'z').map(Char::toString).first { id -> variants.none { it.name == id } }
            onChange(variants + VariantDto(next, 0))
        }) { Text(stringResource(Res.string.experiment_manage_add_option)) }
        TextButton({ onChange(variants.mapIndexed { index, v -> v.copy(weight = 100 / variants.size + if (index < 100 % variants.size) 1 else 0) }) }) { Text(stringResource(Res.string.experiment_manage_split_equally)) }
    }
    Text(stringResource(Res.string.experiment_manage_total, variants.sumOf { it.weight.coerceAtLeast(0) }), fontSize = 14.sp, color = if (validWorkspaceVariants(variants, mode)) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
}

@Composable
private fun WorkspaceDialog(title: String, state: DashboardState, saveLabel: String, enabled: Boolean = true, onDismiss: () -> Unit, onSave: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = { if (!state.experimentSaving) onDismiss() }) {
        Surface(Modifier.widthIn(max = 520.dp).fillMaxWidth(), shape = RoundedCornerShape(20.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(26.dp).heightIn(max = 700.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Text(title, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
                state.experimentSaveError?.let { InlineErrorNotice(it) }
                if (state.experimentSaving) LinearProgressIndicator(Modifier.fillMaxWidth(), color = LocalExtendedColors.current.lime)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.End)) {
                    WorkspaceButton(stringResource(Res.string.experiment_editor_cancel), onDismiss, enabled = !state.experimentSaving)
                    WorkspaceButton(saveLabel, onSave, primary = true, enabled = enabled && !state.experimentSaving)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkspaceActionDialog(action: WorkspaceAction, state: DashboardState, actions: ExperimentWorkspaceActions, onDismiss: () -> Unit, onSuccess: () -> Unit) {
    val e = action.experiment
    val editor = remember(action) { WorkspaceEditor(e) }
    var acknowledged by remember(action) { mutableStateOf(false) }
    var selected by remember(action) { mutableStateOf<String?>(null) }
    val configuration = action.kind in setOf("variants", "allocation")
    val title = stringResource(when (action.kind) {
        "variants" -> Res.string.exp_edit_variants; "allocation" -> Res.string.exp_adjust_distribution
        "start" -> Res.string.exp_start_question; "pause" -> Res.string.exp_pause_question; "ship" -> Res.string.exp_ship_question
        else -> workspaceActionLabel(action.kind)
    })
    val description = stringResource(when (action.kind) {
        "variants", "allocation" -> if (e.status == "draft") Res.string.exp_distribution_draft else Res.string.exp_distribution_live
        "start" -> Res.string.exp_start_body; "pause" -> Res.string.exp_pause_body; "ship" -> Res.string.exp_ship_body
        "end" -> Res.string.exp_end_body; "delete" -> Res.string.experiment_delete_confirm_body
        "rerun" -> Res.string.experiment_manage_rerun_confirm; "archive" -> Res.string.experiment_manage_archive_confirm
        "resume" -> Res.string.exp_resume_body; else -> Res.string.exp_restore_body
    })
    val valid = when { configuration -> validWorkspaceVariants(editor.variants, e.mode) && editor.traffic.toIntOrNull() in 1..100; action.kind == "start" -> acknowledged; action.kind == "ship" -> selected != null; else -> true }
    WorkspaceDialog(title, state, stringResource(if (configuration) Res.string.exp_save_distribution else workspaceActionLabel(action.kind)), valid, onDismiss, onSave = {
        val update = when (action.kind) {
            "variants", "allocation" -> UpdateExperimentRequest(variants = editor.variants, trafficPercent = editor.traffic.toInt(), bPercent = editor.variants.takeIf { it.size == 2 }?.get(1)?.weight, expectedRevision = e.revision)
            "start", "resume" -> UpdateExperimentRequest(status = "active", expectedRevision = e.revision)
            "pause" -> UpdateExperimentRequest(status = "paused", expectedRevision = e.revision)
            "ship" -> UpdateExperimentRequest(status = "shipped", selectedVariant = selected, expectedRevision = e.revision)
            "end" -> UpdateExperimentRequest(status = "ended", expectedRevision = e.revision)
            else -> UpdateExperimentRequest(action = action.kind, expectedRevision = e.revision)
        }
        if (action.kind == "delete") actions.delete(e.key, onSuccess) else actions.update(e.key, update, onSuccess)
    }) {
        Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        if (configuration) {
            if (action.kind == "variants" || editor.variants.size != 2) WorkspaceVariantEditor(editor.variants, { editor.variants = it }, allowIds = e.status == "draft", mode = e.mode)
            else {
                val min = if (e.mode == "legacy") 1f else 0f
                val max = if (e.mode == "legacy") 99f else 100f
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(stringResource(Res.string.exp_variant_share, "A", editor.variants[0].weight)); Text(stringResource(Res.string.exp_variant_share, "B", editor.variants[1].weight), color = workspaceLavenderInk()) }
                Slider(value = editor.variants[0].weight.toFloat(), onValueChange = { value -> val weight = value.toInt(); editor.variants = editor.variants.mapIndexed { i, v -> v.copy(weight = if (i == 0) weight else 100 - weight) } }, valueRange = min..max, steps = (max - min).toInt() - 1)
            }
            WorkspaceField(stringResource(Res.string.experiment_manage_traffic), editor.traffic, { editor.traffic = it }, error = editor.traffic.toIntOrNull() !in 1..100)
        }
        if (action.kind == "start") {
            Text(stringResource(Res.string.exp_traffic_participates, "${e.trafficPercent}%"), fontSize = 14.sp)
            Row(Modifier.fillMaxWidth().handCursor().clickable { acknowledged = !acknowledged }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(acknowledged, { acknowledged = it })
                Text(stringResource(Res.string.exp_connected_acknowledgment), fontSize = 14.sp)
            }
        }
        if (action.kind == "ship") e.variants.forEachIndexed { index, v ->
            FilterChip(selected == v.name, { selected = v.name }, label = { Text(stringResource(Res.string.exp_variant_name, ('A' + index).toString(), v.displayLabel())) })
        }
    }
}

private object WorkspaceGlyph { const val Separator = "·"; const val Chart = "▥"; const val Clock = "◷" }

@Composable
private fun workspaceLimeInk(): Color = if (MaterialTheme.colorScheme.background.luminance() > .5f) Color(0xFF47680E) else LocalExtendedColors.current.lime

@Composable
private fun workspaceLavenderInk(): Color = if (MaterialTheme.colorScheme.background.luminance() > .5f) Color(0xFF7351C2) else LocalExtendedColors.current.lavender
