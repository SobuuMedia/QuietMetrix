<?php

require_once __DIR__ . '/../experimentValidation.php';
require_once __DIR__ . '/../experimentCounterAnalyze.php';

/**
 * A/B testing experiment routes. Mirrors servers/ktor/.../routes/ExperimentRoutes.kt --
 * dashboard CRUD + results (session or an analytics:read-scoped PAT for reads, session
 * admin/developer for writes, or explicit MCP admin opt-in for create/edit; deletion stays session-only, matching routes/funnels.php) and the SDK-facing config
 * fetch (X-QM-Api-Key authenticated, like /api/v1/counters and /api/v1/funnels/register).
 *
 * Unlike Ktor (which enforces a free-plan cap only on the CLOUD profile), this backend is
 * exclusively the self-host deployment target, so no plan-based limit is enforced here at
 * all -- `limit` in the list response is always null, matching the project's "self-hosted and
 * unlimited" positioning.
 */

/** GET /api/v1/projects/{id}/experiments → all of the project's experiments, newest first. */
function handleExperimentsList(string $projectId): void {
    requireAnalyticsAccess($projectId);

    $stmt = getDb()->prepare(
        'SELECT run_number, archived, history, activity, goal_label, config_schema, experiment_key, name, screen, description, status, selected_variant, traffic_percent, variants, countries, mode, placement_key, revision, b_percent, languages, match_mode, goal_event, icon_key, created_by, creation_source, created_at, started_at, ended_at
           FROM experiments WHERE project_id = ? ORDER BY created_at DESC'
    );
    $stmt->execute([$projectId]);
    jsonResponse(200, [
        'experiments' => array_map('rowToExperimentResponse', $stmt->fetchAll()),
        'limit' => null,
    ]);
}

/**
 * POST /api/v1/projects/{id}/experiments { key, name, screen?, traffic_percent?, variants?,
 * countries? } → creates a `draft` experiment. Admin or developer only.
 */
function handleExperimentsCreate(string $projectId): void {
    $session = requireAnalyticsManagementAccess($projectId);

    $body = getJsonBody();
    $definition = [
        'key' => $body['key'] ?? '',
        'name' => $body['name'] ?? '',
        'description' => isset($body['description']) ? (trim((string)$body['description']) ?: null) : null,
        'screen' => isset($body['screen']) ? trim((string)$body['screen']) : null,
        'traffic_percent' => $body['traffic_percent'] ?? 100,
        'variants' => $body['variants'] ?? [['name' => 'a', 'weight' => 50], ['name' => 'b', 'weight' => 50]],
        'countries' => experimentNormalizeCountries($body['countries'] ?? null),
        'mode' => $body['mode'] ?? 'legacy',
        'placement_key' => isset($body['placement_key']) ? trim((string)$body['placement_key']) : null,
        'b_percent' => $body['b_percent'] ?? null,
        'languages' => normalizeExperimentLanguages($body['languages'] ?? null),
        'match_mode' => strtolower((string)($body['match_mode'] ?? 'all')),
        'goal_event' => isset($body['goal_event']) ? experimentNormalizeMetadata((string)$body['goal_event']) : null,
        'goal_label' => $body['goal_label'] ?? null,
        'icon_key' => isset($body['icon_key']) ? trim((string)$body['icon_key']) : null,
    ];
    if ($definition['screen'] === '') $definition['screen'] = null;

    $errors = experimentValidate($definition);
    if (!empty($errors)) {
        errorResponse(400, 'schema_violation', implode('; ', $errors));
        return;
    }

    $stmt = getDb()->prepare('SELECT 1 FROM experiments WHERE project_id = ? AND experiment_key = ? LIMIT 1');
    $stmt->execute([$projectId, $definition['key']]);
    if ($stmt->fetchColumn() !== false) {
        errorResponse(409, 'experiment_exists', 'An experiment with this key already exists');
        return;
    }

    $definition['variants'] = experimentMergeVariantMetadata($definition['variants']);
    $definition['goal_label'] = experimentNormalizeMetadata($definition['goal_label']);
    $db = getDb();
    $db->beginTransaction();
    try {
        $db->prepare('INSERT INTO experiment_keys (project_id, experiment_key) VALUES (?, ?)')->execute([$projectId, $definition['key']]);
    } catch (PDOException $e) {
        $db->rollBack();
        if ($e->getCode() === '23000' || $e->getCode() === '23505') {
            errorResponse(409, 'experiment_key_retired', 'This key was already used; choose a new key'); return;
        }
        throw $e;
    }
    try {
    $id = uuid4();
    $now = now();
    $revision = ($definition['mode'] === 'legacy' && count($definition['variants']) === 2 ? 0 : 1);
    $activity = [experimentActivityEntry('created', $session, $revision, 1, null, $now)];
    getDb()->prepare(
        'INSERT INTO experiments (id, project_id, experiment_key, name, screen, description, status, traffic_percent, variants, countries, mode, placement_key, revision, b_percent, languages, match_mode, goal_event, icon_key, created_by, creation_source, created_at, updated_at, config_schema, goal_label, activity)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)'
    )->execute([
        $id, $projectId, $definition['key'], $definition['name'], $definition['screen'], $definition['description'], 'draft', $definition['traffic_percent'],
        json_encode($definition['variants'], JSON_UNESCAPED_UNICODE),
        $definition['countries'] === null ? null : json_encode($definition['countries'], JSON_UNESCAPED_UNICODE),
        $definition['mode'], $definition['placement_key'], $revision, $definition['b_percent'],
        $definition['languages'] === null ? null : json_encode($definition['languages'], JSON_UNESCAPED_UNICODE), $definition['match_mode'],
        $definition['goal_event'], $definition['icon_key'],
        isset($session['sub']) ? (string)$session['sub'] : null, isset($session['scopes']) ? 'api_token' : 'dashboard',
        $now, $now, (count($definition['variants']) > 2 || ($definition['traffic_percent'] < 100 && $definition['mode'] !== 'legacy')) ? 3 : 2,
        $definition['goal_label'], json_encode($activity, JSON_UNESCAPED_UNICODE),
    ]);

    $db->commit();
    } catch (Throwable $e) { if ($db->inTransaction()) $db->rollBack(); throw $e; }
    jsonResponse(201, findExperimentResponse($projectId, $definition['key']));
}

/**
 * PATCH /api/v1/projects/{id}/experiments/{key} { name?, screen?, traffic_percent?, status?,
 * variants?, countries? } → partial update, gated by experimentCanTransition() (status) and
 * experimentEditableFields() (everything else). Admin or developer only.
 */
function handleExperimentUpdate(string $projectId, string $experimentKey): void {
    $session = requireAnalyticsManagementAccess($projectId);
    $body = getJsonBody();
    $db = getDb();
    $db->beginTransaction();
    try {
        // Lock before reading/merging optional metadata. Allocation revisions do not change on label edits.
        $result = updateExperimentLocked($projectId, $experimentKey, $session, $body);
        if ($result[0] >= 400) $db->rollBack(); else $db->commit();
    } catch (Throwable $error) {
        if ($db->inTransaction()) $db->rollBack();
        throw $error;
    }
    // Finish the transaction before emitting either a successful response or an error.
    if ($result[0] >= 400) { errorResponse($result[0], $result[1], $result[2]); return; }
    jsonResponse($result[0], $result[1]);
}

/** Applies one edit under the caller's transaction; returns data instead of emitting a response. */
function updateExperimentLocked(string $projectId, string $experimentKey, array $session, array $body): array {

    $existing = findExperimentRow($projectId, $experimentKey, true);
    if ($existing === null) {
        return [404, 'not_found', 'Experiment not found'];
    }

    if (isset($body['expected_revision']) && (int)$body['expected_revision'] !== (int)$existing['revision']) {
        return [409, 'stale_revision', 'Experiment changed; refresh before retrying'];
    }
    if (isset($body['action'])) {
        if (!in_array($existing['status'], ['ended', 'shipped', 'closed'], true)) {
            return [409, 'not_editable', 'Finish the experiment first'];
        }
        $history = json_decode($existing['history'] ?? '[]', true) ?: [];
        switch ($body['action']) {
            case 'archive': $set = 'archived = 1'; $values = []; break;
            case 'restore': $set = 'archived = 0'; $values = []; break;
            case 'rerun':
                $history[] = experimentPeriodSnapshot($existing);
                $set = "status = 'draft', archived = 0, revision = revision + 1, run_number = run_number + 1, config_schema = 3, history = ?, started_at = NULL, ended_at = NULL, selected_variant = NULL";
                $values = [json_encode($history)]; break;
            default: return [400, 'invalid_action', 'Unknown experiment action'];
        }
        $entry = experimentActivityEntry((string)$body['action'], $session, (int)$existing['revision'] + ($body['action'] === 'rerun' ? 1 : 0), (int)($existing['run_number'] ?? 1) + ($body['action'] === 'rerun' ? 1 : 0));
        $set .= ', updated_at = ?, activity = ' . experimentActivityAppendSql();
        $values[] = $entry['at'];
        $values[] = json_encode($entry, JSON_UNESCAPED_UNICODE);
        $values = array_merge($values, [$projectId, $experimentKey, $existing['revision'], $existing['status']]);
        $actionUpdate = getDb()->prepare('UPDATE experiments SET '.$set.' WHERE project_id = ? AND experiment_key = ? AND revision = ? AND status = ?');
        $actionUpdate->execute($values);
        if ($actionUpdate->rowCount() === 0) {
            $current = findExperimentRow($projectId, $experimentKey);
            if ($current === null || (int)$current['revision'] !== (int)$existing['revision'] || $current['status'] !== $existing['status']) {
                return [409, 'stale_revision', 'Experiment changed; refresh before retrying'];
            }
        }
        return [200, findExperimentResponse($projectId, $experimentKey)];
    }
    if (!empty($existing['archived'])) { return [409, 'not_editable', 'Restore the experiment first']; }
    if (in_array($existing['status'], ['shipped', 'closed'], true)) {
        return [409, 'not_editable', 'Resolved experiments are immutable'];
    }

    if (array_key_exists('status', $body) && !experimentCanTransition($existing['status'], (string)$body['status'])) {
        return [409, 'invalid_transition', "Cannot move from {$existing['status']} to {$body['status']}"];
    }

    if (!experimentSelectionValid($existing, $body)) {
        return [400, 'schema_violation', 'Shipping requires a declared selected_variant; other transitions cannot select one'];
    }
    $editable = experimentEditableFields($existing['status']);
    $requestedEdits = array_values(array_intersect(
        ['name', 'screen', 'description', 'traffic_percent', 'variants', 'countries', 'mode', 'placement_key', 'b_percent', 'languages', 'match_mode', 'goal_event', 'goal_label', 'icon_key'],
        array_keys($body),
    ));
    $disallowed = array_diff($requestedEdits, $editable);
    if (!empty($disallowed)) {
        return [409, 'not_editable', 'Cannot edit ' . implode(', ', $disallowed) . " while {$existing['status']}"];
    }

    $mergedCountries = array_key_exists('countries', $body)
        ? experimentNormalizeCountries($body['countries'])
        : (json_decode($existing['countries'] ?? 'null', true) ?: null);
    $merged = [
        'key' => $experimentKey,
        'name' => array_key_exists('name', $body) ? $body['name'] : $existing['name'],
        'screen' => array_key_exists('screen', $body) ? (trim((string)$body['screen']) ?: null) : $existing['screen'],
        'traffic_percent' => array_key_exists('traffic_percent', $body) ? $body['traffic_percent'] : (int)$existing['traffic_percent'],
        'variants' => array_key_exists('variants', $body) ? $body['variants'] : json_decode($existing['variants'], true),
        'countries' => $mergedCountries,
        'mode' => $body['mode'] ?? $existing['mode'],
        'placement_key' => $body['placement_key'] ?? $existing['placement_key'],
        'b_percent' => $body['b_percent'] ?? (isset($body['variants']) && count($body['variants']) === 2 ? $body['variants'][1]['weight'] : $existing['b_percent']),
        'languages' => normalizeExperimentLanguages($body['languages'] ?? json_decode($existing['languages'] ?? 'null', true)),
        'match_mode' => $body['match_mode'] ?? $existing['match_mode'],
        'goal_event' => isset($body['goal_event']) ? experimentNormalizeMetadata((string)$body['goal_event']) : $existing['goal_event'],
        'goal_label' => $body['goal_label'] ?? $existing['goal_label'] ?? null,

    ];
    $errors = experimentValidate($merged);
    if (!empty($errors)) {
        return [400, 'schema_violation', implode('; ', $errors)];
    }

    $merged['variants'] = experimentMergeVariantMetadata($merged['variants'], json_decode($existing['variants'], true));
    $merged['goal_label'] = experimentNormalizeMetadata($merged['goal_label']);
    $distributionChanged = experimentVariantAllocation($merged['variants']) !== experimentVariantAllocation(json_decode($existing['variants'], true)) || $merged['traffic_percent'] !== (int)$existing['traffic_percent'];
    $newPeriod = in_array($existing['status'], ['active', 'paused'], true) && $distributionChanged;
    if ($newPeriod && array_column($merged['variants'], 'name') !== array_column(json_decode($existing['variants'], true), 'name')) {
        return [409, 'not_editable', 'Change variant names or count in a draft or rerun'];
    }
    $at = now();
    $sets = ['updated_at = ?'];
    $params = [$at];
    if ($newPeriod) {
        $history = json_decode($existing['history'] ?? '[]', true) ?: [];
        $history[] = experimentPeriodSnapshot($existing);
        $sets[] = 'history = ?'; $params[] = json_encode($history);
        $sets[] = 'revision = revision + 1'; $sets[] = 'config_schema = 3';
        $sets[] = 'started_at = ?'; $params[] = now();
    }
    if (!$newPeriod && (count($merged['variants']) > 2 || ($merged['traffic_percent'] < 100 && $merged['mode'] !== 'legacy'))) { $sets[] = 'config_schema = 3'; $sets[] = 'revision = ?'; $params[] = max(1, (int)$existing['revision']); }
    foreach (['mode', 'placement_key', 'b_percent', 'languages', 'match_mode', 'goal_event', 'goal_label', 'icon_key'] as $field) {
        if (array_key_exists($field, $body) || ($field === 'b_percent' && isset($body['variants']))) {
            $sets[] = "$field = ?";
            $value = array_key_exists($field, $merged) ? $merged[$field] : ($body[$field] ?? null);
            $params[] = $field === 'languages' ? ($value === null ? null : json_encode($value)) : $value;
        }
    }

    if (array_key_exists('name', $body)) { $sets[] = 'name = ?'; $params[] = $merged['name']; }
    if (array_key_exists('description', $body)) { $sets[] = 'description = ?'; $params[] = trim((string)($body['description'] ?? '')) ?: null; }
    if (array_key_exists('screen', $body)) { $sets[] = 'screen = ?'; $params[] = $merged['screen']; }
    if (array_key_exists('traffic_percent', $body)) { $sets[] = 'traffic_percent = ?'; $params[] = $merged['traffic_percent']; }
    if (array_key_exists('variants', $body)) { $sets[] = 'variants = ?'; $params[] = json_encode($merged['variants'], JSON_UNESCAPED_UNICODE); }
    if (array_key_exists('countries', $body)) {
        $sets[] = 'countries = ?';
        $params[] = $merged['countries'] === null ? null : json_encode($merged['countries'], JSON_UNESCAPED_UNICODE);
    }
    if (isset($body['selected_variant'])) { $sets[] = 'selected_variant = ?'; $params[] = $body['selected_variant']; }
    if (array_key_exists('status', $body)) {
        $sets[] = 'status = ?';
        $params[] = $body['status'];
        if ($body['status'] === 'active' && $existing['started_at'] === null) { $sets[] = 'started_at = ?'; $params[] = now(); }
        if (in_array($body['status'], ['ended', 'shipped', 'closed'], true) && $existing['ended_at'] === null) { $sets[] = 'ended_at = ?'; $params[] = now(); }
    }
    $activityRevision = $newPeriod ? (int)$existing['revision'] + 1 : ((count($merged['variants']) > 2 || ($merged['traffic_percent'] < 100 && $merged['mode'] !== 'legacy')) ? max(1, (int)$existing['revision']) : (int)$existing['revision']);
    $entry = experimentActivityEntry(experimentUpdateActivity($existing, $body, $distributionChanged), $session, $activityRevision, (int)($existing['run_number'] ?? 1), isset($body['selected_variant']) ? (string)$body['selected_variant'] : null, $at);
    $sets[] = 'activity = ' . experimentActivityAppendSql();
    $params[] = json_encode($entry, JSON_UNESCAPED_UNICODE);
    $params[] = $projectId;
    $params[] = $experimentKey;

    $params[] = $existing['status'];
    $params[] = $existing['revision'];
    $update = getDb()->prepare('UPDATE experiments SET ' . implode(', ', $sets) . ' WHERE project_id = ? AND experiment_key = ? AND status = ? AND revision = ?');
    $update->execute($params);
    if ($update->rowCount() === 0) {
        // MySQL can report zero changed rows for a legitimate same-value PATCH.
        $current = findExperimentRow($projectId, $experimentKey);
        if ($current === null || $current['status'] !== $existing['status'] || (int)$current['revision'] !== (int)$existing['revision']) {
            return [409, 'invalid_transition', 'Experiment changed; refresh before retrying'];
        }
    }

    return [200, findExperimentResponse($projectId, $experimentKey)];
}

/** DELETE /api/v1/projects/{id}/experiments/{key} → only a `draft` experiment may be deleted. */
function handleExperimentDelete(string $projectId, string $experimentKey): void {
    $session = requireSession();
    requireProjectAccess($session, $projectId);
    requireRole($session, ['admin', 'developer']);

    $existing = findExperimentRow($projectId, $experimentKey);
    if ($existing === null) {
        errorResponse(404, 'not_found', 'Experiment not found');
        return;
    }
    if (!in_array($existing['status'], ['draft', 'ended', 'shipped', 'closed'], true)) {
        errorResponse(409, 'not_editable', 'Finish the experiment before deleting it');
        return;
    }

    $db = getDb();
    $db->beginTransaction();
    try {
        $db->prepare('INSERT INTO experiment_keys (project_id, experiment_key) SELECT ?, ? WHERE NOT EXISTS (SELECT 1 FROM experiment_keys WHERE project_id = ? AND experiment_key = ?)')->execute([$projectId, $experimentKey, $projectId, $experimentKey]);
        $delete = $db->prepare("DELETE FROM experiments WHERE project_id = ? AND experiment_key = ? AND status IN ('draft','ended','shipped','closed') AND revision = ?");
        $delete->execute([$projectId, $experimentKey, (int)$existing['revision']]);
        if ($delete->rowCount() !== 1) {
            $db->rollBack(); errorResponse(409, 'stale_revision', 'Experiment changed; refresh before retrying'); return;
        }
        foreach (['counters', 'counter_cells_v2'] as $table) {
            $query = $db->prepare("SELECT DISTINCT dims_hash, dims FROM $table WHERE project_id = ? AND metric IN ('experiment','experiment_exposure_v2','experiment_goal_v2')");
            $query->execute([$projectId]);
            foreach ($query->fetchAll() as $cell) {
                if ((json_decode($cell['dims'], true)['exp'] ?? null) === $experimentKey) {
                    $db->prepare("DELETE FROM $table WHERE project_id = ? AND dims_hash = ?")->execute([$projectId, $cell['dims_hash']]);
                }
            }
        }
        $db->commit();
    } catch (Throwable $e) { if ($db->inTransaction()) $db->rollBack(); throw $e; }
    jsonResponse(200, ['deleted' => true]);
}

/**
 * GET /api/v1/projects/{id}/experiments/{key}/results ?range=7d → per-variant impressions/
 * interactions/rate plus a two-proportion significance comparison. Mirrors
 * servers/ktor/.../routes/ExperimentRoutes.kt's results handler.
 */
function handleExperimentResults(string $projectId, string $experimentKey): void {
    requireAnalyticsAccess($projectId);

    $existing = findExperimentRow($projectId, $experimentKey);
    if ($existing === null) {
        errorResponse(404, 'not_found', 'Experiment not found');
        return;
    }

    if (isset($_GET['revision']) && (int)$_GET['revision'] !== (int)$existing['revision']) {
        $periods = json_decode($existing['history'] ?? '[]', true) ?: [];
        $period = null;
        foreach ($periods as $candidate) if ((int)$candidate['revision'] === (int)$_GET['revision']) $period = $candidate;
        if ($period === null) { errorResponse(404, 'not_found', 'Experiment period not found'); return; }
        foreach (['variants','countries','languages'] as $field) $period[$field] = isset($period[$field]) ? json_encode($period[$field]) : null;
        // Old snapshots predate display metadata; never borrow a new run's goal label.
        $period['goal_label'] = $period['goal_label'] ?? null;
        $existing = array_merge($existing, $period);
    }
    $seconds = windowSeconds(365);
    $window = requestAnalyticsWindow($seconds);
    $fromIso = $window['from'];
    $toIso = $window['to'];
    $fromDay = $window['from_day'];
    $toDay = $window['to_day'];

    $experimentForAnalysis = [
        'experiment_key' => $existing['experiment_key'],
        'variants' => json_decode($existing['variants'], true),
        'revision' => (int)($existing['revision'] ?? 0),
        'config_schema' => (int)($existing['config_schema'] ?? 2),
    ];
    $v2 = (int)($existing['config_schema'] ?? 2) >= 3 || in_array($existing['mode'] ?? 'legacy', ['visibility', 'variants'], true);
    if ($v2) {
        $resultFrom = substr((string)($existing['started_at'] ?? $existing['created_at']), 0, 10);
        $resultTo = gmdate('Y-m-d');
        $analyzed = experimentCounterAnalyzeV2(
            $experimentForAnalysis,
            counterReadExperimentCellsV2($projectId, 'experiment_exposure_v2', $resultFrom, $resultTo, $experimentKey, (int)($existing['revision'] ?? 0)),
            counterReadExperimentCellsV2($projectId, 'experiment_goal_v2', $resultFrom, $resultTo, $experimentKey, (int)($existing['revision'] ?? 0)),
        );
        $fromIso = (string)($existing['started_at'] ?? $existing['created_at']);
        $toIso = $resultTo . 'T00:00:00Z';
    } else {
        $analyzed = experimentCounterAnalyze($experimentForAnalysis, counterReadCells($projectId, 'experiment', $fromDay, $toDay));
    }

    jsonResponse(200, [
        'experiment' => rowToExperimentResponse($existing),
        'range' => ['from' => $fromIso, 'to' => $toIso],
        'unit' => $v2 ? 'installations' : 'sessions',
        'basis' => $v2 ? 'since_revision_started' : 'selected_range',
        'variants' => $analyzed['variants'],
        'comparison' => $analyzed['comparison'],
        'comparisons' => $analyzed['comparisons'] ?? [],
    ]);
}

/**
 * GET /api/v1/experiments/config → SDK-facing, X-QM-Api-Key authenticated (project derived
 * from the key, like /api/v1/counters). Returns `active` tests and `shipped` rollouts, minimal fields --
 * no name, screen or timestamp ever leaves the server.
 */
function handleExperimentsConfig(): void {
    checkOrigin();
    $projectId = requireApiKey();

    $ip = clientIp() ?? 'unknown';
    if (defined('INGEST_IP_ENABLED') && INGEST_IP_ENABLED && $ip !== 'unknown') {
        $ipRps = defined('INGEST_IP_RPS') ? (int)INGEST_IP_RPS : 5;
        $ipBurst = defined('INGEST_IP_BURST') ? (int)INGEST_IP_BURST : 60;
        enforceLimit("experiments:config:ip:{$ip}", $ipRps, $ipBurst);
    }

    $rows = array_filter(experimentConfigRows($projectId), fn($row) => $row['mode'] === 'legacy' && (int)($row['config_schema'] ?? 2) < 3);
    header('Cache-Control: public, max-age=300');
    jsonResponse(200, ['experiments' => array_values(array_map('experimentConfigResponse', $rows))]);
}

/** V2 SDK config contains app-authored placement rules, never an installation identifier. */
function handleExperimentsConfigV2(): void {
    checkOrigin();
    $projectId = requireApiKey();
    $ip = clientIp() ?? 'unknown';
    if (defined('INGEST_IP_ENABLED') && INGEST_IP_ENABLED && $ip !== 'unknown') {
        $ipRps = defined('INGEST_IP_RPS') ? (int)INGEST_IP_RPS : 5;
        $ipBurst = defined('INGEST_IP_BURST') ? (int)INGEST_IP_BURST : 60;
        enforceLimit("experiments:config:ip:$ip", $ipRps, $ipBurst);
    }
    $items = [];
    foreach (experimentConfigRows($projectId) as $row) {
        if (!in_array($row['mode'], ['visibility','variants'], true) || (int)($row['config_schema'] ?? 2) >= 3) continue;
        $variants = json_decode($row['variants'], true) ?: [];
        if (count($variants) !== 2) continue;
        $selectedIndex = null;
        foreach ($variants as $i => $variant) if (($variant['name'] ?? null) === ($row['selected_variant'] ?? null)) $selectedIndex = $i;
        $shippedId = $selectedIndex === null ? null : ($selectedIndex === 0 ? 'a' : 'b');
        $variantDtos = [];
        foreach ($variants as $i => $variant) {
            $id = $i === 0 ? 'a' : 'b';
            $variantDtos[] = [
                'id' => $id,
                'label' => (string)($variant['label'] ?? $variant['name'] ?? $id),
                'weight' => $row['status'] === 'shipped' ? ($id === $shippedId ? 100 : 0) : (int)($variant['weight'] ?? 0),
            ];
        }
        $items[] = [
            'key' => $row['experiment_key'], 'revision' => (int)$row['revision'], 'mode' => $row['mode'],
            'status' => $row['status'], 'placement_key' => $row['placement_key'],
            'b_percent' => $row['status'] === 'shipped' ? ($shippedId === 'b' ? 100 : 0) : (int)$row['b_percent'],
            'variants' => $variantDtos,
            'audience' => ['countries' => $row['countries'] === null ? null : json_decode($row['countries'], true),
                'languages' => $row['languages'] === null ? null : json_decode($row['languages'], true), 'match_mode' => $row['match_mode']],
            'goal_event' => $row['goal_event'], 'selected_variant' => $shippedId,
        ];
    }
    header('Cache-Control: public, max-age=300');
    jsonResponse(200, ['schema' => 2, 'experiments' => $items]);
}

function normalizeExperimentLanguages($raw): ?array {
    if (!is_array($raw)) return null;
    $values = [];
    foreach ($raw as $language) {
        $code = strtolower(explode('-', trim((string)$language))[0]);
        if ($code !== '' && !in_array($code, $values, true)) $values[] = $code;
    }
    sort($values);
    return $values ?: null;
}

/** Whether $from -> $to is an allowed status transition. Mirrors ExperimentStatus.kt exactly. */
function experimentCanTransition(string $from, string $to): bool {
    switch ($from) {
        case 'draft': return $to === 'active' || $to === 'ended';
        case 'active': return in_array($to, ['paused', 'ended', 'shipped', 'closed'], true);
        case 'paused': return in_array($to, ['active', 'ended', 'shipped', 'closed'], true);
        case 'ended': return in_array($to, ['shipped', 'closed'], true);
        default: return false;
    }
}

/** Which non-status fields may be edited while an experiment is in $status. Mirrors ExperimentStatus.kt. */
function experimentEditableFields(string $status): array {
    switch ($status) {
        case 'draft': return ['name', 'screen', 'description', 'traffic_percent', 'variants', 'countries', 'mode', 'placement_key', 'b_percent', 'languages', 'match_mode', 'goal_event', 'goal_label', 'icon_key'];
        case 'active':
        case 'paused': return ['name', 'screen', 'description', 'traffic_percent', 'variants', 'b_percent'];
        default: return [];
    }
}

function findExperimentRow(string $projectId, string $experimentKey, bool $forUpdate = false): ?array {
    $lock = $forUpdate && getDb()->getAttribute(PDO::ATTR_DRIVER_NAME) !== 'sqlite' ? ' FOR UPDATE' : '';
    $stmt = getDb()->prepare(
        'SELECT run_number, archived, history, activity, goal_label, config_schema, experiment_key, name, screen, description, status, selected_variant, traffic_percent, variants, countries, mode, placement_key, revision, b_percent, languages, match_mode, goal_event, icon_key, created_by, creation_source, created_at, started_at, ended_at
           FROM experiments WHERE project_id = ? AND experiment_key = ? LIMIT 1' . $lock
    );
    $stmt->execute([$projectId, $experimentKey]);
    $row = $stmt->fetch();
    return $row === false ? null : $row;
}

function findExperimentResponse(string $projectId, string $experimentKey): ?array {
    $row = findExperimentRow($projectId, $experimentKey);
    return $row === null ? null : rowToExperimentResponse($row);
}

function rowToExperimentResponse(array $row): array {
    return [
        'run_number' => (int)($row['run_number'] ?? 1), 'archived' => (bool)($row['archived'] ?? false),
        'activity' => json_decode($row['activity'] ?? '[]', true) ?: [],
        'history' => json_decode($row['history'] ?? '[]', true) ?: [], 'config_schema' => (int)($row['config_schema'] ?? 2),
        'key' => $row['experiment_key'],
        'name' => $row['name'],
        'screen' => $row['screen'],
        'description' => $row['description'] ?? null,
        'status' => $row['status'],
        'selected_variant' => $row['selected_variant'] ?? null,
        'traffic_percent' => (int)$row['traffic_percent'],
        'variants' => json_decode($row['variants'], true),
        'countries' => $row['countries'] !== null ? json_decode($row['countries'], true) : null,
        'mode' => $row['mode'] ?? 'legacy',
        'placement_key' => $row['placement_key'] ?? null,
        'revision' => (int)($row['revision'] ?? 0),
        'b_percent' => isset($row['b_percent']) ? (int)$row['b_percent'] : null,
        'languages' => isset($row['languages']) ? json_decode($row['languages'], true) : null,
        'match_mode' => $row['match_mode'] ?? 'all',
        'goal_event' => $row['goal_event'] ?? null,
        'goal_label' => $row['goal_label'] ?? null,
        'icon_key' => $row['icon_key'] ?? null,
        'created_by' => $row['created_by'] ?? null,
        'creation_source' => $row['creation_source'] ?? null,
        'created_at' => $row['created_at'],
        'started_at' => $row['started_at'],
        'ended_at' => $row['ended_at'],
    ];
}

/** Validates a rollout choice against the stored declared variants. */
function experimentSelectionValid(array $existing, array $body): bool {
    if (($body['status'] ?? null) !== 'shipped') return !isset($body['selected_variant']);
    return in_array($body['selected_variant'] ?? null, array_column(json_decode($existing['variants'], true), 'name'), true);
}

/** Projects rollout config without rewriting historical targeting or variant weights. */
function experimentConfigResponse(array $row): array {
    $shipped = $row['status'] === 'shipped';
    $variants = json_decode($row['variants'], true);
    if ($shipped) {
        foreach ($variants as &$variant) $variant['weight'] = $variant['name'] === $row['selected_variant'] ? 100 : 0;
        unset($variant);
    }
    return [
        'key' => $row['experiment_key'],
        'traffic_percent' => $shipped ? 100 : (int)$row['traffic_percent'],
        'variants' => $variants,
        'countries' => $shipped || $row['countries'] === null ? null : json_decode($row['countries'], true),
    ];
}

function experimentPeriodSnapshot(array $row): array {
    $snapshot = array_intersect_key($row, array_flip(['revision','run_number','status','selected_variant',
        'traffic_percent','mode','placement_key','match_mode','goal_event','goal_label','config_schema','started_at']));
    foreach (['variants','countries','languages'] as $field) $snapshot[$field] = json_decode($row[$field] ?? 'null', true);
    $snapshot['ended_at'] = $row['ended_at'] ?? now();
    return $snapshot;
}
/** A rerun draft retains the previous rollout until Start, even if draft settings change. */
function experimentEffectiveConfigRow(array $row): ?array {
    if ($row['status'] !== 'draft') return $row;
    $history = json_decode($row['history'] ?? '[]', true) ?: [];
    $previous = end($history);
    if (!$previous || $previous['status'] !== 'shipped') return null;
    foreach (['variants','countries','languages'] as $field) $previous[$field] = json_encode($previous[$field] ?? null);
    return array_merge($row, $previous);
}
function experimentConfigRows(string $projectId): array {
    $stmt = getDb()->prepare("SELECT * FROM experiments WHERE project_id = ? AND status IN ('active','shipped','draft')");
    $stmt->execute([$projectId]);
    return array_values(array_filter(array_map('experimentEffectiveConfigRow', $stmt->fetchAll())));
}
function handleExperimentsConfigV3(): void {
    checkOrigin(); $projectId = requireApiKey();
    $ip = clientIp() ?? 'unknown';
    if (defined('INGEST_IP_ENABLED') && INGEST_IP_ENABLED && $ip !== 'unknown') {
        enforceLimit("experiments:config:ip:$ip", defined('INGEST_IP_RPS') ? (int)INGEST_IP_RPS : 5,
            defined('INGEST_IP_BURST') ? (int)INGEST_IP_BURST : 60);
    }
    header('Cache-Control: public, max-age=300');
    $items = [];
    foreach (experimentConfigRows($projectId) as $row) {
        $schema = (int)($row['config_schema'] ?? 2); $variants = []; $selected = null;
        foreach (json_decode($row['variants'], true) as $i => $v) {
            $id = $schema >= 3 ? $v['name'] : ($i === 0 ? 'a' : 'b');
            if ($v['name'] === $row['selected_variant']) $selected = $id;
            $variants[] = ['id' => $id, 'label' => $v['label'] ?? $v['name'], 'weight' => $row['status'] === 'shipped' ? ($v['name'] === $row['selected_variant'] ? 100 : 0) : (int)$v['weight']];
        }
        $items[] = ['key' => $row['experiment_key'], 'revision' => (int)$row['revision'],
            'mode' => $row['mode'] === 'legacy' ? 'variants' : $row['mode'], 'status' => $row['status'],
            'placement_key' => $row['placement_key'], 'traffic_percent' => $row['status'] === 'shipped' ? 100 : (int)$row['traffic_percent'],
            'variants' => $variants, 'audience' => ['countries' => json_decode($row['countries'] ?? 'null', true),
                'languages' => json_decode($row['languages'] ?? 'null', true), 'match_mode' => $row['match_mode']],
            'goal_event' => $row['goal_event'], 'selected_variant' => $selected, 'config_schema' => $schema];
    }
    jsonResponse(200, ['schema' => 3, 'experiments' => $items]);
}


/** Append in the guarded UPDATE itself so concurrent metadata edits cannot lose history. */
function experimentActivityAppendSql(): string {
    return getDb()->getAttribute(PDO::ATTR_DRIVER_NAME) === 'sqlite'
        ? "json_insert(COALESCE(activity, '[]'), '$[#]', json(?))"
        : "JSON_ARRAY_APPEND(COALESCE(activity, '[]'), '$', JSON_EXTRACT(?, '$'))";
}

function experimentActivityEntry(string $action, array $session, int $revision, int $runNumber, ?string $details = null, ?string $at = null): array {
    return ['action' => $action, 'at' => $at ?? now(), 'actor' => isset($session['sub']) ? (string)$session['sub'] : null,
        'revision' => $revision, 'run_number' => $runNumber, 'details' => $details];
}

function experimentUpdateActivity(array $existing, array $body, bool $distributionChanged): string {
    if (isset($body['status'])) {
        if ($body['status'] === 'active') return $existing['status'] === 'paused' ? 'resumed' : 'started';
        return ['paused' => 'paused', 'ended' => 'ended', 'shipped' => 'shipped', 'closed' => 'closed'][$body['status']] ?? 'details_updated';
    }
    if ($distributionChanged) return 'distribution_updated';
    return isset($body['variants']) ? 'variants_updated' : 'details_updated';
}
