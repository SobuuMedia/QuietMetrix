<?php
require_once __DIR__ . '/../src/routes/experiments.php';
function getDb(): PDO { return $GLOBALS['db']; }
function requireAnalyticsManagementAccess(string $projectId): array { return []; }
function getJsonBody(): array { return ['key'=>'deleted_test', 'name'=>'Another test']; }
function errorResponse(int $status, string $code, string $message): void { $GLOBALS['response'] = [$status, $code]; }
$GLOBALS['db'] = new PDO('sqlite::memory:');
getDb()->setAttribute(PDO::ATTR_ERRMODE, PDO::ERRMODE_EXCEPTION);
getDb()->exec('CREATE TABLE experiments (project_id TEXT, experiment_key TEXT)');
getDb()->exec('CREATE TABLE experiment_keys (project_id TEXT, experiment_key TEXT, PRIMARY KEY(project_id,experiment_key))');
getDb()->exec("INSERT INTO experiment_keys VALUES ('p','deleted_test')");
handleExperimentsCreate('p');
if (($GLOBALS['response'] ?? null) !== [409, 'experiment_key_retired']) { throw new RuntimeException('Deleted key was not rejected'); }
if (getDb()->inTransaction()) { throw new RuntimeException('Rejected create leaked transaction'); }
echo "experiment key reservation checks passed\n";
