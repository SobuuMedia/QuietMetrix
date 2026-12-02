<?php
/** Real SQLite-backed auth/settings handlers; no production data or credentials. */
define('JWT_SECRET', 'test-mcp-secret-never-use-in-production');
define('JWT_EXPIRY_HOURS', 1);
putenv('QM_PROFILE=selfhost');
$db = new PDO('sqlite::memory:');
$db->setAttribute(PDO::ATTR_ERRMODE, PDO::ERRMODE_EXCEPTION);
$db->setAttribute(PDO::ATTR_DEFAULT_FETCH_MODE, PDO::FETCH_ASSOC);
function getDb(): PDO { global $db; return $db; }
function now(): string { return gmdate('Y-m-d\TH:i:s\Z'); }
function errorResponse(int $status, string $code, string $message = ''): void { throw new RuntimeException("$status $code"); }
function jsonResponse(int $status, $body): void { $GLOBALS['reply'] = [$status, $body]; }
function getJsonBody(): array { return $GLOBALS['body'] ?? []; }
require_once __DIR__ . '/../src/accessTokens.php';
require_once __DIR__ . '/../src/jwt.php';
require_once __DIR__ . '/../src/auth.php';
require_once __DIR__ . '/../src/routes/mcpSettings.php';
$db->exec("CREATE TABLE users (id TEXT PRIMARY KEY, role TEXT, status TEXT, tenant_id TEXT, platform_operator INTEGER DEFAULT 0, plan_id TEXT, mcp_admin_enabled INTEGER NOT NULL DEFAULT 0)");
$db->exec('CREATE TABLE projects (id TEXT PRIMARY KEY, owner_user_id TEXT)');
$db->exec('CREATE TABLE project_members (project_id TEXT, user_id TEXT)');
$db->exec('CREATE TABLE access_tokens (id TEXT PRIMARY KEY, user_id TEXT, scopes TEXT, token_hash TEXT, expires_at TEXT, revoked_at TEXT, last_used_at TEXT)');
$db->exec('CREATE TABLE auth_sessions (id TEXT PRIMARY KEY, user_id TEXT, expires_at INTEGER)');
$db->exec("INSERT INTO users (id,role,status,tenant_id) VALUES ('owner','admin','active','tenant'),('other','admin','active','tenant')");
$db->exec("INSERT INTO projects VALUES ('project','owner')");
$db->exec("INSERT INTO auth_sessions VALUES ('session','owner'," . (time() + 3600) . ")");
function pat(string $id, string $owner = 'owner', string $scopes = 'analytics:read'): string {
    $value = 'qm_pat_' . bin2hex(random_bytes(32));
    getDb()->prepare('INSERT INTO access_tokens (id,user_id,scopes,token_hash) VALUES (?,?,?,?)')->execute([$id,$owner,$scopes,hash('sha256',$value)]);
    return $value;
}
function auth(string $token): void { $_SERVER['HTTP_AUTHORIZATION'] = 'Bearer ' . $token; }
function expectStatus(int $status, callable $action): void {
    try { $action(); throw new LogicException("Expected $status"); }
    catch (RuntimeException $e) { if (!str_starts_with($e->getMessage(), "$status ")) throw $e; }
}
function check(bool $condition, string $message): void { if (!$condition) throw new LogicException($message); }
$token = pat('mcp'); auth($token);
expectStatus(403, fn() => requireAnalyticsManagementAccess('project'));
$GLOBALS['body'] = ['admin_enabled'=>true];
expectStatus(401, fn() => handleMcpSettingsUpdate());
$session = jwt_encode('owner','test@example.com','admin',JWT_SECRET,'session');
auth($session); handleMcpSettingsGet(); check($GLOBALS['reply'][1]['admin_enabled'] === false, 'Default must be off');
$GLOBALS['body'] = ['admin_enabled'=>'true']; expectStatus(400, fn() => handleMcpSettingsUpdate());
$GLOBALS['body'] = ['admin_enabled'=>true]; handleMcpSettingsUpdate();
auth($token); $principal = requireAnalyticsManagementAccess('project');
check(!isset($principal['role']), 'Delegation must never manufacture a global admin session');
expectStatus(401, fn() => requireSession());
auth(pat('unscoped','owner','projects:read')); expectStatus(403, fn() => requireAnalyticsManagementAccess('project'));
$db->exec("UPDATE users SET mcp_admin_enabled=1 WHERE id='other'");
auth(pat('stranger','other')); expectStatus(403, fn() => requireAnalyticsManagementAccess('project'));
// Funnel deletion uses the same real delegation and project gate as edits.
require_once __DIR__ . '/../src/routes/funnels.php';
$db->exec('CREATE TABLE funnels (project_id TEXT, funnel_key TEXT, archived_at TEXT, revision INTEGER DEFAULT 1)');
$db->exec("INSERT INTO funnels (project_id,funnel_key,archived_at) VALUES ('project','signup',NULL),('project','other',NULL)");
auth($token); handleFunnelDelete('project', 'signup');
check($GLOBALS['reply'] === [200, ['deleted'=>true, 'archived'=>true, 'already_archived'=>false]], 'Delegated deletion must succeed');
check($db->query("SELECT archived_at FROM funnels WHERE funnel_key='signup'")->fetchColumn() !== null, 'Deletion must archive');
handleFunnelDelete('project', 'signup'); check($GLOBALS['reply'][1]['already_archived'] === true, 'Repeated archive must be idempotent');
expectStatus(404, fn() => handleFunnelDelete('project', 'missing'));
expectStatus(403, fn() => handleFunnelManifestStatus('other-project'));
auth(pat('delete-unscoped','owner','projects:read')); expectStatus(403, fn() => handleFunnelDelete('project', 'other'));
auth(pat('delete-stranger','other')); expectStatus(403, fn() => handleFunnelDelete('project', 'other'));
auth($session); $GLOBALS['body']=['admin_enabled'=>false]; handleMcpSettingsUpdate();
auth($token); expectStatus(403, fn() => requireAnalyticsManagementAccess('project'));
expectStatus(403, fn() => handleFunnelDelete('project', 'other'));
auth($session); handleFunnelDelete('project', 'other');
check($GLOBALS['reply'][0] === 200, 'Dashboard session deletion must still work');
auth($token);
$db->exec("UPDATE users SET mcp_admin_enabled=1,role='developer' WHERE id='owner'");
expectStatus(403, fn() => requireAnalyticsManagementAccess('project'));
$db->exec("UPDATE users SET role='admin',status='invited' WHERE id='owner'");
expectStatus(401, fn() => requireAnalyticsManagementAccess('project'));
$db->exec("UPDATE users SET status='active' WHERE id='owner'");
$db->exec("UPDATE access_tokens SET revoked_at='revoked' WHERE id='mcp'");
expectStatus(401, fn() => requireAnalyticsManagementAccess('project'));
$expired=pat('expired'); $db->exec("UPDATE access_tokens SET expires_at='2000-01-01T00:00:00Z' WHERE id='expired'");
auth($expired); expectStatus(401, fn() => requireAnalyticsManagementAccess('project'));
echo "MCP admin default, session-only opt-in, immediate disable, scope, project, demotion, inactive, revoked and expired checks passed\n";
