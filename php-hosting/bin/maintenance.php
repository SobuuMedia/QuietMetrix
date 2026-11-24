<?php
/** Trusted CLI only: cron every minute. No public HTTP maintenance endpoint. */
if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require_once __DIR__ . '/../src/helpers.php';
require_once __DIR__ . '/../' . configFilePath();
require_once __DIR__ . '/../src/db.php';
require_once __DIR__ . '/../src/bootstrap.php';
require_once __DIR__ . '/../src/auth.php';
require_once __DIR__ . '/../src/maintenance.php';
require_once __DIR__ . '/../src/ai.php';
try {
    ensureInstalled();
    $db=getDb(); $deleted=0; $deadline=microtime(true)+30;
    do {
        $before=$db->query("SELECT state_value FROM qm_maintenance_state WHERE state_key='cursor'")->fetchColumn();
        $deleted+=dataMaintenance($db,true);
        $q=$db->query("SELECT state_value FROM qm_maintenance_state WHERE state_key='cursor'");
        $after=$q->fetchColumn();
        if ($before === $after) break; // Another worker owns the lock; do not busy-loop.
        $state=json_decode($after ?: '{}',true) ?: [];
        if (($state['next'] ?? 0)>time()) break;
    } while (microtime(true)<$deadline);
    echo "Maintenance batches finished; expired rows removed: $deleted\n";
} catch (Throwable $e) {
    fwrite(STDERR, 'Maintenance failed: ' . get_class($e) . "\n");
    exit(1);
}
