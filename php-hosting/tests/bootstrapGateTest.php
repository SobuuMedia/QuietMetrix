<?php
/** Current-version requests and racing upgrade waiters must avoid migration work. */
define('ADMIN_EMAIL', 'gate@example.test');
define('DB_NAME', 'bootstrap_gate_test');
final class GateStatement extends PDOStatement {
    public function __construct(private GateDatabase $db, private string $sql) {}
    public function execute(?array $params = null): bool { $this->db->calls[] = [$this->sql, $params]; return true; }
    public function fetchColumn(int $column = 0): mixed { return array_shift($this->db->answers); }
}
final class GateDatabase extends PDO {
    public array $calls = [];
    public array $answers = [];
    public function __construct() {}
    public function prepare(string $query, array $options = []): PDOStatement|false { return new GateStatement($this, $query); }
    public function exec(string $statement): int|false { throw new RuntimeException('Unexpected migration: ' . $statement); }
}
$db = new GateDatabase();
function getDb(): PDO { return $GLOBALS['db']; }
require_once __DIR__ . '/../src/bootstrap.php';
$db->answers = [1];
ensureInstalled();
if (count($db->calls) !== 1 || !str_contains($db->calls[0][0], 'qm_install_state')) throw new RuntimeException('Current install did not use one marker lookup');
$db->calls = [];
$db->answers = [false, 1, 1, 1];
ensureInstalled();
if (count($db->calls) !== 4 || !str_contains($db->calls[3][0], 'RELEASE_LOCK')) throw new RuntimeException('Upgrade waiter did not recheck and release its lock');
$db->calls = [];
$db->answers = [false, 0];
try { ensureInstalled(); throw new LogicException('Unavailable lock was ignored'); }
catch (RuntimeException $e) { if (!str_contains($e->getMessage(), 'installation lock')) throw $e; }
echo "bootstrap gate tests passed\n";
