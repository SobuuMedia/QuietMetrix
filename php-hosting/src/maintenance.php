<?php

/** One resumable batch. Cron and web fallback share the same nonblocking lock/state.
 * The time budget is soft: it cannot interrupt a database statement in progress.
 */
function dataMaintenance(PDO $db, bool $force = false): int {
    $lock = 'qm_maint_' . substr(hash('sha256', DB_NAME), 0, 40);
    $q = $db->prepare('SELECT GET_LOCK(?,0)'); $q->execute([$lock]);
    if ((int)$q->fetchColumn() !== 1) return 0;
    try {
        $q = $db->prepare('SELECT state_value FROM qm_maintenance_state WHERE state_key=?');
        $q->execute(['cursor']);
        $state = json_decode($q->fetchColumn() ?: '{}', true) ?: [];
        if (!$force && ($state['next'] ?? 0) > time()) return 0;
        unset($state['next']);
        $state += ['phase'=>0, 'project'=>'', 'project_phase'=>0, 'after'=>null, 'active'=>false];
        $deadline = microtime(true) + ($force ? 1.0 : 0.1);
        $remaining = 200; $deleted = 0;
        $db->beginTransaction();
        while ($remaining > 0 && microtime(true) < $deadline) {
            $phase = (int)$state['phase'];
            $jobs = [
                ['auth_sessions', 'expires_at<=?', [time()]],
                ['request_rate_buckets', 'expires_at<=?', [time()]],
                ['counter_batch_receipts_v2', 'expires_at<=?', [now()]],
                ['counter_batch_receipts', 'created_at<?', [gmdate('Y-m-d\TH:i:s\Z',time()-14*86400)]],
                ['counters_quarantine', 'quarantined_at<?', [gmdate('Y-m-d\TH:i:s\Z',time()-7*86400)]],
            ];
            if ($phase < count($jobs)) {
                [$table,$where,$args] = $jobs[$phase];
                $q = $db->prepare("DELETE FROM $table WHERE $where LIMIT $remaining"); $q->execute($args);
                $count = $q->rowCount(); $deleted += $count; $remaining -= $count;
                if ($count < $remaining + $count) $state['phase']++;
            } elseif ($phase === 5) {
                $q = $db->prepare("UPDATE counters_quarantine SET payload='{}',quarantine_detail=NULL WHERE payload<>'{}' OR quarantine_detail IS NOT NULL LIMIT $remaining");
                $q->execute(); $count = $q->rowCount(); $remaining -= $count;
                if ($count < $remaining + $count) $state['phase']++;
            } elseif ($phase === 6) {
                // Clear expired text without reading result payloads into PHP.
                $q = $db->prepare("UPDATE ai_operations SET result=NULL WHERE result IS NOT NULL AND result_expires<=? LIMIT $remaining");
                $q->execute([time()]); $count=$q->rowCount(); $remaining-=$count;
                if ($count < $remaining+$count) $state['phase']++;
            } elseif ($phase === 7) {
                $q=$db->prepare("UPDATE ai_summary_cache SET result=NULL WHERE result IS NOT NULL AND expires_at<=? LIMIT $remaining");
                $q->execute([time()]); $count=$q->rowCount(); $remaining-=$count;
                if ($count < $remaining+$count) $state['phase']++;
            } elseif ($phase === 8) {
                $q=$db->prepare("SELECT operation_id,account_id,month FROM ai_operations WHERE state='pending' AND created_at<? ORDER BY operation_id LIMIT 1");
                $q->execute([time()-120]); $operation=$q->fetch();
                if (!$operation) { $state['phase']++; continue; }
                $remaining--;
                // Match the AI generation path's ledger-before-operation lock order.
                $q=$db->prepare('SELECT account_id FROM ai_monthly_usage WHERE account_id=? AND month=? FOR UPDATE');
                $q->execute([$operation['account_id'],$operation['month']]); $q->fetch();
                $q=$db->prepare("UPDATE ai_operations SET state='abandoned',result=NULL WHERE operation_id=? AND state='pending' AND created_at<?");
                $q->execute([$operation['operation_id'],time()-120]); $count=$q->rowCount();
                $q=$db->prepare('UPDATE ai_monthly_usage SET generations=generations-? WHERE account_id=? AND month=?');
                $q->execute([$count,$operation['account_id'],$operation['month']]);
            } else {
                $q=$db->prepare('SELECT id,plan_id FROM projects WHERE id'.($state['active'] ? '=' : '>').'? ORDER BY id LIMIT 1');
                $q->execute([$state['project']]); $project=$q->fetch();
                if (!$project) {
                    if ($state['active']) {
                        $state['active']=false; $state['project_phase']=0; $state['after']=null; continue;
                    }
                    $state=['phase'=>0,'project'=>'','project_phase'=>0,'after'=>null,'active'=>false,'next'=>time()+60];
                    break;
                }
                $remaining--; // Project inspection also consumes the web batch budget.
                $state['project']=(string)$project['id']; $state['active']=true;
                $configured=getenv('QM_RETENTION_DAYS');
                $days=$configured!==false && $configured!=='' ? (int)$configured
                    : (cloudMode() ? (['hobby'=>90,'startup'=>365,'business'=>730][(string)($project['plan_id'] ?? '')] ?? 30) : 0);
                if ($days<=0) { $state['active']=false; continue; }
                $cutoff=gmdate('Y-m-d',time()-($days-1)*86400);
                $projectPhase=(int)$state['project_phase'];
                if ($projectPhase < 3) {
                    $table=['counters','counter_cells_v2','event_counts_daily'][$projectPhase];
                    $q=$db->prepare("DELETE FROM $table WHERE project_id=? AND day<? LIMIT $remaining");
                    $q->execute([$project['id'],$cutoff]); $count=$q->rowCount(); $deleted+=$count; $remaining-=$count;
                    if ($count < $remaining+$count) $state['project_phase']++;
                } else {
                    $v2=$projectPhase===3;
                    $table=$v2 ? 'counter_cells_v2' : 'counters';
                    $columns=$v2 ? ['day','hour','metric','platform','app_version','country','dims_hash','segment_kind','segment_value'] : ['day','metric','platform','app_version','country','dims_hash'];
                    $names=implode(',', $columns);
                    $where=$v2 ? "metric IN ('unique_window_v2','witness_window_v2','funnel_step_v2','retention_entry_v2','retention_return_v2')" : "metric='unique_window_v2'";
                    $args=[$project['id']];
                    if ($state['after']!==null) {
                        $where.=' AND ('.$names.')>('.implode(',',array_fill(0,count($columns),'?')).')';
                        array_push($args,...$state['after']);
                    }
                    $q=$db->prepare("SELECT $names,dims FROM $table WHERE project_id=? AND $where ORDER BY $names LIMIT $remaining");
                    $q->execute($args); $rows=$q->fetchAll();
                    foreach ($rows as $row) {
                        if (microtime(true) >= $deadline) break;
                        $remaining--; $state['after']=array_map(static fn($column)=>$row[$column],$columns);
                        if (maintenanceWindowExpired(json_decode($row['dims'],true),$cutoff)) {
                            $delete=$db->prepare("DELETE FROM $table WHERE project_id=? AND ".implode(' AND ',array_map(static fn($column)=>"$column=?",$columns)));
                            $delete->execute([$project['id'],...$state['after']]); $deleted+=$delete->rowCount();
                        }
                    }
                    if (!$rows) {
                        $state['after']=null;
                        if ($v2) $state['project_phase']++; else {
                            $state['active']=false; $state['project_phase']=0;
                        }
                    }
                }
            }
        }
        $q=$db->prepare('INSERT INTO qm_maintenance_state(state_key,state_value) VALUES (?,?) ON DUPLICATE KEY UPDATE state_value=VALUES(state_value)');
        $q->execute(['cursor',json_encode($state,JSON_THROW_ON_ERROR)]);
        $db->commit(); return $deleted;
    } catch (Throwable $e) {
        if ($db->inTransaction()) $db->rollBack();
        throw $e;
    } finally {
        $q=$db->prepare('SELECT RELEASE_LOCK(?)'); $q->execute([$lock]);
    }
}

/** Keep the complete-window boundary rule shared by all resumed batches. */
function maintenanceWindowExpired(?array $dims, string $cutoff): bool {
    if ($dims===null) return false;
    if (isset($dims['entry_day']) && $dims['entry_day'] < $cutoff) return true;
    return isset($dims['end_day'],$dims['days']) &&
        gmdate('Y-m-d',strtotime($dims['end_day'].' UTC')-((int)$dims['days']-1)*86400) < $cutoff;
}
