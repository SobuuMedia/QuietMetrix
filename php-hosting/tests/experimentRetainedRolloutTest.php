<?php
require __DIR__ . '/experimentRolloutTest.php';

// Preserve serving configuration even when a rerun draft changes its variant names/targeting.
getDb()->exec("UPDATE experiments SET status='shipped', selected_variant='b', mode='variants', placement_key='old_placement', countries='[\"ES\"]', languages='[\"es\"]', b_percent=60 WHERE experiment_key='cta'");
$original = findExperimentRow('p', 'cta');
$history = [experimentPeriodSnapshot($original)];
getDb()->prepare("UPDATE experiments SET status='draft', selected_variant=NULL, history=?, variants=?, countries=NULL, placement_key='new_placement', revision=revision+1, run_number=run_number+1 WHERE experiment_key='cta'")
    ->execute([json_encode($history), '[{"name":"new_a","weight":20},{"name":"new_b","weight":80}]']);
$effective = experimentConfigRows('p')[0];
rolloutCheck($effective['status'] === 'shipped' && $effective['selected_variant'] === 'b', 'draft retains rollout');
rolloutCheck($effective['placement_key'] === 'old_placement' && $effective['countries'] === '["ES"]', 'draft edits do not mutate retained configuration');
rolloutCheck(json_decode($effective['variants'], true)[0]['name'] === 'a', 'old variants retained');
getDb()->exec("UPDATE experiments SET status='active' WHERE experiment_key='cta'");
$effective = experimentConfigRows('p')[0];
rolloutCheck($effective['status'] === 'active' && $effective['placement_key'] === 'new_placement', 'start replaces rollout');
echo "Retained rollout checks passed\n";
