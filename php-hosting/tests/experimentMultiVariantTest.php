<?php
require_once __DIR__.'/../src/experimentValidation.php';
require_once __DIR__.'/../src/experimentCounterAnalyze.php';
function multiCheck(bool $ok, string $label): void { if (!$ok) { fwrite(STDERR,"FAIL: $label\n"); exit(1); } }
$variants = array_map(static fn($name) => ['name'=>$name,'weight'=>$name === 'control' ? 60 : 10], ['control','red','blue','green','purple']);
$definition = ['key'=>'color','name'=>'Color','traffic_percent'=>100,'mode'=>'variants','placement_key'=>'cta','variants'=>$variants];
multiCheck(experimentValidate($definition) === [], 'five uneven variants accepted');
$definition['variants'][] = ['name'=>'sixth','weight'=>0];
multiCheck(count(experimentValidate($definition)) > 0,'six variants rejected');
$exposures = []; $goals = [];
foreach ($variants as $v) {
    $dims = ['exp'=>'color','rev'=>'3','variant'=>$v['name']];
    $exposures[] = ['dims'=>$dims,'n'=>1000];
    $goals[] = ['dims'=>$dims,'n'=>$v['name'] === 'control' ? 100 : 200];
}
$analysis = experimentCounterAnalyzeV2(['experiment_key'=>'color','variants'=>$variants,'revision'=>3,'config_schema'=>3],$exposures,$goals);
multiCheck(count($analysis['variants']) === 5 && $analysis['variants'][4]['impressions'] === 1000,'named variants counted');
multiCheck($analysis['comparison'] === null && count($analysis['comparisons']) === 4,'four corrected baseline comparisons without global winner');
foreach ($analysis['comparisons'] as $c) multiCheck($c['baseline'] === 'control' && $c['p_value'] >= 0 && $c['p_value'] <= 1,'valid corrected comparison');
echo "Multi variant validation and analysis passed\n";
