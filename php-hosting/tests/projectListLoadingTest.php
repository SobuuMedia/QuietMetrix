<?php
/** Real handler proves lightweight reads never touch analytics storage. */
class ProjectListDb extends PDO {
    public int $analyticsQueries = 0;
    public function prepare(string $query, array $options = []): PDOStatement|false {
        if (str_contains($query, 'counter')) $this->analyticsQueries++;
        return parent::prepare($query, $options);
    }
}
$db = new ProjectListDb('sqlite::memory:');
$db->setAttribute(PDO::ATTR_ERRMODE, PDO::ERRMODE_EXCEPTION);
$db->setAttribute(PDO::ATTR_DEFAULT_FETCH_MODE, PDO::FETCH_ASSOC);
function getDb(): PDO { return $GLOBALS['db']; }
function requireSessionOrToken(): array { return ['sub'=>'owner']; }
function sessionCanReadProjects(array $session): bool { return $GLOBALS['allowed'] ?? true; }
function sessionIsAdmin(array $session): bool { return false; }
function cloudMode(): bool { return false; }
function jsonResponse(int $status, $body): void { $GLOBALS['response'] = $body; }
function errorResponse(int $status, string $code, string $message): void { throw new RuntimeException((string)$status); }
require_once __DIR__ . '/../src/routes/projects.php';
$db->exec('CREATE TABLE projects (id TEXT, name TEXT, description TEXT, icon_key TEXT, declared_platforms TEXT, plan_id TEXT, api_key_last4 TEXT, created_at TEXT, owner_user_id TEXT)');
$db->exec('CREATE TABLE project_members (project_id TEXT, user_id TEXT)');
$db->exec("INSERT INTO projects VALUES ('mine','Mine',NULL,'book','[]',NULL,NULL,'2026-01-01','owner'),('other','Other',NULL,'book','[]',NULL,NULL,'2026-01-01','stranger')");
function check(bool $value, string $message): void { if (!$value) throw new LogicException($message); }
$_GET = ['include_activity'=>'false'];
handleProjectsList();
check($db->analyticsQueries === 0, 'Lightweight list queried analytics');
check(count($GLOBALS['response']['projects']) === 1, 'Project visibility changed');
foreach (['last_received_at','platforms','sdk_versions','activity_status'] as $key) {
    check(!array_key_exists($key, $GLOBALS['response']['projects'][0]), "Unexpected $key");
}
foreach ([[], ['include_activity'=>'true']] as $query) {
    $_GET = $query;
    handleProjectsList();
    check(array_key_exists('activity_status', $GLOBALS['response']['projects'][0]), 'Full list missing metadata');
}
check($db->analyticsQueries > 0, 'Full list did not query analytics');
$GLOBALS['allowed'] = false;
try { handleProjectsList(); throw new LogicException('Read permission bypassed'); }
catch (RuntimeException $e) { check($e->getMessage() === '403', 'Wrong permission error'); }
echo "Project list lightweight bypass, full defaults, visibility and permissions passed\n";
