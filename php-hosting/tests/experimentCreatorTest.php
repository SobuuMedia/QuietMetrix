<?php
require_once __DIR__ . '/../src/routes/experiments.php';
$row = ['experiment_key' => 'cta', 'name' => 'CTA', 'screen' => null, 'status' => 'draft',
    'traffic_percent' => 100, 'variants' => '[]', 'countries' => null,
    'created_at' => '2026-11-24 12:00:00', 'started_at' => null, 'ended_at' => null];
foreach ([null, 'dashboard', 'api_token'] as $source) {
    $row['created_by'] = $source === null ? null : 'user-42';
    $row['creation_source'] = $source;
    $response = rowToExperimentResponse($row);
    if ($response['created_by'] !== $row['created_by'] || $response['creation_source'] !== $source) {
        throw new RuntimeException('Creator attribution did not round-trip');
    }
}
echo "Experiment creator checks passed\n";
