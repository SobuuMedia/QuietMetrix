<?php
require_once __DIR__ . '/../src/maintenance.php';
$cutoff='2026-10-01';
$cases=[
    [null,false],
    [[],false],
    [['entry_day'=>'2026-09-30'],true],
    [['entry_day'=>'2026-10-01'],false],
    [['end_day'=>'2026-10-07','days'=>7],false],
    [['end_day'=>'2026-10-07','days'=>8],true],
    [['end_day'=>'2026-10-07','days'=>'90'],true],
];
foreach ($cases as [$dims,$expected]) {
    if (maintenanceWindowExpired($dims,$cutoff)!==$expected) throw new RuntimeException('retained boundary mismatch');
}
echo "maintenanceWindowTest passed\n";
