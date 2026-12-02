<?php
/** SQLite exercises report construction; only MySQL's ordered GROUP_CONCAT needs translation. */
require_once __DIR__ . '/../src/counterRegistry.php';
require_once __DIR__ . '/../src/routes/dashboard.php';
final class ReportCountingDb extends PDO {
    public int $reads = 0;
    public function prepare(string $query, array $options = []): PDOStatement|false {
        $this->reads++;
        return parent::prepare(str_replace('GROUP_CONCAT(DISTINCT sdk_version ORDER BY sdk_version)', 'GROUP_CONCAT(DISTINCT sdk_version)', $query), $options);
    }
}
$db = new ReportCountingDb('sqlite::memory:');
function getDb(): PDO { return $GLOBALS['db']; }
$db->exec('CREATE TABLE counter_cells_v2 (project_id TEXT, metric TEXT, day TEXT, hour INTEGER, dims_hash TEXT, platform TEXT, app_version TEXT, country TEXT, segment_kind TEXT, segment_value TEXT, dims TEXT, n INTEGER, contributors INTEGER, updated_at TEXT, sdk_version TEXT)');
$db->exec('CREATE TABLE counters (project_id TEXT)');
function batchCheck(bool $ok, string $label): void {
    if (!$ok) throw new RuntimeException($label);
}
$anchor = '2026-10-07';
$insert = $db->prepare('INSERT INTO counter_cells_v2 VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)');
foreach ([1,7,30,90] as $days) {
    $dims = json_encode(['scope_kind'=>'project','scope_key'=>'all','days'=>(string)$days,'end_day'=>$anchor]);
    $insert->execute(['1','unique_window_v2',$anchor,-1,hash('sha256',$dims),'android','','','global','all',$dims,5,5,$anchor,'1.0']);
}
for ($i=0; $i<50; $i++) {
    $dims = json_encode(['name'=>'action_'.$i]);
    $hash = counterV2Validate('event_v2', ['name'=>'action_'.$i])['hash'];
    $insert->execute(['1','event_v2',$anchor,-1,$hash,'android','','','global','all',$dims,10,5,$anchor,'1.0']);
}
$target = counterV2Validate('event_v2', ['name'=>'action_0'])['hash'];
$witness = json_encode(['target_metric'=>'event_v2','target_hash'=>$target,'days'=>'7','end_day'=>$anchor]);
$insert->execute(['1','witness_window_v2',$anchor,-1,hash('sha256',$witness),'android','','','global','all',$witness,4,0,$anchor,'1.0']);
foreach (['today','7d','30d','90d'] as $range) foreach (['false','true'] as $compare) {
    $db->reads=0;
    $report=readProjectReportV2('1',['range'=>$range,'anchor'=>$anchor,'compare'=>$compare]);
    batchCheck($db->reads === 3, "$range compare=$compare must use three reads; got {$db->reads}");
    batchCheck($report['overview']['people']['value'] === 5, 'exact People window retained');
    if ($range === '7d') batchCheck($report['overview']['events']['value'] === null && $report['overview']['events']['state'] === 'suppressed', 'a total with a hidden group is suppressed instead of presented as complete');
    $db->reads=0;
    $other=readProjectReportV2('2',['range'=>$range,'anchor'=>$anchor,'compare'=>$compare]);
    batchCheck($other['overview']['people']['state']==='insufficient_data', 'no cross-project cached results');
    batchCheck($db->reads===3, 'empty report has same bounded query count');
}
foreach ([['filter_kind'=>'country','filter_value'=>'DE'], ['filter_kind'=>'screen','filter_value'=>'home'], ['traffic_scope'=>'detected_bot']] as $selection) {
    $db->reads=0;
    $report=readProjectReportV2('1', $selection + ['range'=>'7d','anchor'=>$anchor]);
    batchCheck($db->reads===3, 'filtered report uses the same read budget');
    batchCheck($report['overview']['people']['value']===null, 'an absent projection cannot reveal the global population');
}
echo "reportBatchReadTest passed (three reads for all ranges/comparisons and populated/empty projects)\n";
