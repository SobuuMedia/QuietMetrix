<?php
/** Real SQL regression coverage for the redesigned experiment editor's optional metadata and activity. */
require_once __DIR__ . '/../src/routes/experiments.php';

function editorCheck(bool $condition, string $label): void {
    if (!$condition) throw new RuntimeException($label);
}
function getDb(): PDO { return $GLOBALS['editorDb']; }
function requireAnalyticsManagementAccess(string $projectId): array { return ['sub' => 'editor-42']; }
function requireAnalyticsAccess(string $projectId): void {}
function getJsonBody(): array {
    // Simulate a metadata save completing while a second request's payload is being read.
    if (isset($GLOBALS['editorBeforeRead'])) {
        $callback = $GLOBALS['editorBeforeRead'];
        unset($GLOBALS['editorBeforeRead']);
        $callback();
    }
    return $GLOBALS['editorBody'];
}
function jsonResponse(int $status, $body): void { $GLOBALS['editorResponse'] = [$status, $body]; }
function errorResponse(int $status, string $code, string $message): void { $GLOBALS['editorResponse'] = [$status, $code, $message]; }
function now(): string { return '2026-11-24T12:00:00'; }
function uuid4(): string { return 'experiment-' . ++$GLOBALS['editorSequence']; }
function checkOrigin(): void {}
function requireApiKey(): string { return 'p'; }
function clientIp(): ?string { return null; }
function windowSeconds(int $default): int { return $default * 86400; }
function requestAnalyticsWindow(int $seconds): array {
    return ['from' => '2026-11-01T00:00:00Z', 'to' => '2026-11-25T00:00:00Z', 'from_day' => '2026-11-01', 'to_day' => '2026-11-25'];
}
function counterReadExperimentCellsV2(string $projectId, string $metric, string $from, string $to, string $key, int $revision): array { return []; }
function counterReadCells(string $projectId, string $metric, string $from, string $to): array { return []; }
function editorPatch(array $body, string $key = 'supporter_perk'): array {
    $GLOBALS['editorBody'] = $body;
    handleExperimentUpdate('p', $key);
    editorCheck(!getDb()->inTransaction(), 'every edit closes its transaction before responding');
    return $GLOBALS['editorResponse'];
}
function editorStored(): array { return findExperimentRow('p', 'supporter_perk'); }
function editorActivity(): array { return json_decode(editorStored()['activity'], true); }

$GLOBALS['editorSequence'] = 0;
$GLOBALS['editorDb'] = new PDO('sqlite::memory:');
getDb()->setAttribute(PDO::ATTR_DEFAULT_FETCH_MODE, PDO::FETCH_ASSOC);
getDb()->setAttribute(PDO::ATTR_ERRMODE, PDO::ERRMODE_EXCEPTION);
getDb()->exec("CREATE TABLE experiment_keys (project_id TEXT, experiment_key TEXT, PRIMARY KEY (project_id, experiment_key))");
getDb()->exec("CREATE TABLE experiments (
    id TEXT PRIMARY KEY, project_id TEXT, experiment_key TEXT, name TEXT, screen TEXT, description TEXT,
    status TEXT DEFAULT 'draft', selected_variant TEXT, traffic_percent INTEGER, variants TEXT, countries TEXT,
    mode TEXT DEFAULT 'legacy', placement_key TEXT, revision INTEGER DEFAULT 0, b_percent INTEGER, languages TEXT,
    match_mode TEXT DEFAULT 'all', goal_event TEXT, goal_label TEXT, icon_key TEXT, created_by TEXT, creation_source TEXT,
    created_at TEXT, updated_at TEXT, started_at TEXT, ended_at TEXT, run_number INTEGER DEFAULT 1,
    archived INTEGER DEFAULT 0, history TEXT DEFAULT '[]', activity TEXT, config_schema INTEGER DEFAULT 2,
    UNIQUE (project_id, experiment_key)
)");

$GLOBALS['editorBody'] = [
    'key' => 'supporter_perk', 'name' => 'Contextual supporter perk', 'screen' => 'supporter',
    'mode' => 'variants', 'placement_key' => 'supporter', 'goal_event' => 'supporter_subscribed',
    'goal_label' => ' Supporter sign-ups ', 'b_percent' => 50,
    'variants' => [
        ['name' => 'a', 'weight' => 50, 'label' => ' Current page ', 'description' => ' The current supporter experience. '],
        ['name' => 'b', 'weight' => 50, 'label' => 'Contextual perk', 'description' => 'A perk related to the current book.'],
    ],
];
handleExperimentsCreate('p');
editorCheck($GLOBALS['editorResponse'][0] === 201, 'create accepts editor metadata');
$created = $GLOBALS['editorResponse'][1];
editorCheck($created['goal_label'] === 'Supporter sign-ups', 'goal label normalized and released');
editorCheck($created['variants'][0]['label'] === 'Current page', 'variant label normalized and released');
editorCheck($created['variants'][0]['description'] === 'The current supporter experience.', 'variant description released');
editorCheck($created['activity'][0] === ['action' => 'created', 'at' => now(), 'actor' => 'editor-42', 'revision' => 1, 'run_number' => 1, 'details' => null], 'create activity records actor and actual revision');
editorCheck($created['history'] === [], 'new draft has no invented historical periods');

editorCheck(editorPatch(['goal_label' => '0'])[0] === 200 && editorStored()['goal_label'] === '0', 'zero text remains valid metadata');
editorCheck(editorPatch(['goal_label' => 'Supporter sign-ups'])[0] === 200, 'goal label editable in draft');
editorCheck(editorPatch(['status' => 'active', 'expected_revision' => 1])[0] === 200, 'draft starts');
editorCheck(editorActivity()[3]['action'] === 'started', 'start activity persisted after earlier edits');
$beforeCount = count(editorActivity());
$invalid = editorPatch(['goal_label' => 'Changed after start']);
editorCheck($invalid[0] === 409 && count(editorActivity()) === $beforeCount, 'live goal label rejected without audit side effect');

editorCheck(editorPatch(['variants' => [
    ['name' => 'a', 'weight' => 50, 'label' => 'Original page', 'description' => 'Current behavior'],
    ['name' => 'b', 'weight' => 50, 'label' => 'New perk'],
]])[0] === 200, 'live presentation metadata editable');
$metadataOnly = findExperimentResponse('p', 'supporter_perk');
editorCheck($metadataOnly['revision'] === 1 && $metadataOnly['history'] === [], 'metadata edits do not reset collected results');
$activity = editorActivity();
editorCheck(end($activity)['action'] === 'variants_updated', 'metadata edit activity is distinguishable');

editorCheck(editorPatch(['variants' => [['name' => 'a', 'weight' => 60], ['name' => 'b', 'weight' => 40]]])[0] === 200, 'older client can adjust distribution');
$distributed = findExperimentResponse('p', 'supporter_perk');
editorCheck($distributed['revision'] === 2 && count($distributed['history']) === 1, 'distribution edit creates a historical allocation period');
editorCheck($distributed['variants'][0]['label'] === 'Original page' && $distributed['variants'][0]['description'] === 'Current behavior', 'omitted metadata survives old-client allocation PATCH');
editorCheck($distributed['history'][0]['variants'][0]['label'] === 'Original page' && $distributed['history'][0]['goal_label'] === 'Supporter sign-ups', 'allocation snapshot preserves editor metadata');
$activity = editorActivity();
editorCheck(end($activity)['action'] === 'distribution_updated' && end($activity)['revision'] === 2, 'distribution activity references the new revision');

$beforeCount = count(editorActivity());
editorCheck(editorPatch(['name' => 'Stale', 'expected_revision' => 1])[0] === 409, 'stale editor save rejected');
editorCheck(count(editorActivity()) === $beforeCount && editorStored()['name'] === 'Contextual supporter perk', 'stale save cannot mutate details or activity');
editorCheck(editorPatch(['variants' => [['name' => 'renamed', 'weight' => 60], ['name' => 'b', 'weight' => 40]]])[0] === 409, 'active stable variant IDs cannot be renamed');

editorCheck(editorPatch(['variants' => [
    ['name' => 'a', 'weight' => 60, 'label' => null, 'description' => null],
    ['name' => 'b', 'weight' => 40, 'label' => '', 'description' => ''],
]])[0] === 200, 'optional metadata can be preserved or cleared explicitly');
$cleared = findExperimentResponse('p', 'supporter_perk');
editorCheck($cleared['variants'][0]['label'] === 'Original page' && $cleared['variants'][1]['label'] === null && $cleared['variants'][1]['description'] === null, 'null preserves and blank clears presentation metadata');
editorCheck($cleared['revision'] === 2, 'clearing metadata leaves assignment unchanged');

editorCheck(editorPatch(['status' => 'paused'])[0] === 200, 'pause accepted');
editorCheck(editorPatch(['status' => 'active'])[0] === 200, 'resume accepted');
$actions = array_column(editorActivity(), 'action');
editorCheck(array_slice($actions, -2) === ['paused', 'resumed'], 'pause and resume have distinct activity events');

handleExperimentsConfigV3();
$config = $GLOBALS['editorResponse'][1]['experiments'][0];
editorCheck($config['variants'][0]['id'] === 'a' && $config['variants'][0]['label'] === 'Original page', 'SDK receives stable IDs with display labels');
editorCheck($config['variants'][1]['label'] === 'b', 'SDK uses ID fallback for cleared label');
editorCheck(!array_key_exists('description', $config['variants'][0]) && !array_key_exists('activity', $config), 'dashboard-only descriptions and activity stay outside SDK config');

$_GET = [];
handleExperimentResults('p', 'supporter_perk');
$results = $GLOBALS['editorResponse'][1];
editorCheck($results['unit'] === 'installations' && $results['basis'] === 'since_revision_started', 'results retain installation units and cumulative-period basis');
editorCheck($results['variants'][0]['impressions'] === null && $results['variants'][0]['interactions'] === null && $results['variants'][0]['rate'] === null, 'unavailable result values remain null');
editorCheck($results['comparison'] === null && $results['comparisons'] === [], 'missing data does not fabricate statistical evidence');

// Snapshots from an older server have no goal_label. They must not inherit current metadata.
$legacyHistory = json_decode(editorStored()['history'], true);
unset($legacyHistory[0]['goal_label']);
getDb()->prepare('UPDATE experiments SET history = ? WHERE project_id = ? AND experiment_key = ?')->execute([json_encode($legacyHistory), 'p', 'supporter_perk']);
$_GET = ['revision' => '1'];
handleExperimentResults('p', 'supporter_perk');
editorCheck($GLOBALS['editorResponse'][1]['experiment']['goal_label'] === null, 'old historical snapshot never borrows current goal label');
$_GET = [];

editorCheck(editorPatch(['status' => 'shipped', 'selected_variant' => 'b'])[0] === 200, 'ship accepted');
$activity = editorActivity();
editorCheck(end($activity)['action'] === 'shipped' && end($activity)['details'] === 'b', 'shipment activity captures selected stable ID');
$beforeCount = count($activity);
editorCheck(editorPatch(['variants' => [['name' => 'a', 'weight' => 60, 'label' => 'Blocked'], ['name' => 'b', 'weight' => 40]]])[0] === 409, 'finished experiments remain immutable');
editorCheck(count(editorActivity()) === $beforeCount, 'rejected finished edit cannot append activity');
editorCheck(editorPatch(['action' => 'rerun'])[0] === 200, 'finished experiment can create a fresh run');
$rerun = findExperimentResponse('p', 'supporter_perk');
editorCheck($rerun['run_number'] === 2 && $rerun['revision'] === 3 && $rerun['status'] === 'draft', 'rerun retains expected lifecycle');
editorCheck($rerun['goal_label'] === 'Supporter sign-ups' && $rerun['variants'][0]['label'] === 'Original page', 'rerun preserves display metadata');
$activity = editorActivity();
editorCheck(end($activity)['action'] === 'rerun' && end($activity)['run_number'] === 2, 'rerun activity belongs to the new run');

$valid = ['key' => 'validation', 'name' => 'Validation', 'traffic_percent' => 100,
    'variants' => [['name' => 'a', 'weight' => 50], ['name' => 'b', 'weight' => 50]]];
foreach ([['label', str_repeat('x', 101)], ['description', str_repeat('x', 501)], ['label', ['invalid']]] as [$field, $value]) {
    $invalid = $valid;
    $invalid['variants'][0][$field] = $value;
    editorCheck(experimentValidate($invalid) !== [], "invalid $field rejected");
}
$valid['variants'][0]['label'] = str_repeat('界', 100);
editorCheck(experimentValidate($valid) === [], 'Unicode labels use character limits rather than byte limits');
editorCheck(experimentMetadataLength('😀') === 2, 'metadata length agrees with Kotlin UTF-16 strings');
$invalid = $valid;
$invalid['goal_label'] = str_repeat('x', 101);
editorCheck(experimentValidate($invalid) !== [], 'oversized goal label rejected');

// The merge must use a record read after the preceding save, not stale metadata fetched before input parsing.
$GLOBALS['editorBeforeRead'] = static function (): void {
    $variants = json_decode(editorStored()['variants'], true);
    $variants[0]['label'] = 'Saved by another editor';
    getDb()->prepare('UPDATE experiments SET variants = ? WHERE project_id = ? AND experiment_key = ?')
        ->execute([json_encode($variants), 'p', 'supporter_perk']);
};
editorCheck(editorPatch(['variants' => [['name' => 'a', 'weight' => 65], ['name' => 'b', 'weight' => 35]]])[0] === 200, 'allocation request can follow concurrent metadata completion');
editorCheck(json_decode(editorStored()['variants'], true)[0]['label'] === 'Saved by another editor', 'locked read and merge preserve the latest omitted metadata');

$activityBeforeFailure = editorActivity();
getDb()->exec("CREATE TEMP TRIGGER reject_editor_update BEFORE UPDATE ON experiments WHEN NEW.name = 'Explode' BEGIN SELECT RAISE(ABORT, 'simulated write failure'); END");
try {
    editorPatch(['name' => 'Explode']);
    throw new RuntimeException('write failure should propagate');
} catch (PDOException $error) {
    editorCheck(!getDb()->inTransaction(), 'write exception rolls back the transaction');
    editorCheck(editorStored()['name'] !== 'Explode' && editorActivity() === $activityBeforeFailure, 'write exception leaves metadata and activity unchanged');
}
getDb()->exec('DROP TRIGGER reject_editor_update');

$GLOBALS['editorBody'] = ['key' => 'exposure_only', 'name' => 'Exposure only', 'mode' => 'variants', 'placement_key' => 'reader', 'b_percent' => 50, 'goal_event' => '  '];
handleExperimentsCreate('p');
editorCheck($GLOBALS['editorResponse'][0] === 201 && $GLOBALS['editorResponse'][1]['goal_event'] === null, 'create normalizes a blank optional goal event');
editorCheck(editorPatch(['name' => 'Exposure-only details', 'goal_event' => ''], 'exposure_only')[0] === 200, 'exposure-only draft Settings saves with blank goal event');
editorCheck(findExperimentResponse('p', 'exposure_only')['goal_event'] === null, 'exposure-only save persists null rather than an invalid empty event');
editorCheck(editorPatch(['goal_event' => 'reading_completed'], 'exposure_only')[0] === 200, 'a draft can configure a goal event');
editorCheck(findExperimentResponse('p', 'exposure_only')['goal_event'] === 'reading_completed', 'configured event persisted');
editorCheck(editorPatch(['goal_event' => '   '], 'exposure_only')[0] === 200, 'a draft can clear a configured event');
editorCheck(findExperimentResponse('p', 'exposure_only')['goal_event'] === null, 'clearing a configured event persists null');

echo "Experiment editor metadata, activity, compatibility, and result release checks passed\n";
