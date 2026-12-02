<?php

/**
 * The counter-based replacement for funnelAnalyze(). Mirrors
 * servers/ktor/.../funnels/FunnelCounterAnalyzer.kt -- keep the two in sync.
 *
 * Instead of matching a raw event trail per actor, this aggregates the funnel_step{f, rev,
 * step} cells the device itself already reduced its progress to (see the SDK's
 * FunnelEvaluator) -- each device reports one counter increment per new depth it reaches, so
 * summing n at each depth directly gives every step's count. There is no per-actor
 * reconstruction here because there is nothing to reconstruct: the trail never left the
 * device.
 *
 * $cells: [['step' => int, 'n' => int], ...] -- already filtered to one funnel key and k-anon
 * gated by counterReadCells(). $steps: [['key' => string, 'name'? => string, ...], ...].
 *
 * What this cannot compute, because the underlying data no longer exists server-side:
 * per-step timing (median_ms_from_previous / p90_ms_from_previous / median_total_ms), a
 * dimensional breakdown, and a trend -- all null. A day-bucketed trend is a plausible future
 * addition (the counters table's day column is already there; counterReadCells just collapses
 * it today), the others are gone for good under aggregate-only ingest.
 *
 * The caller filters cells by funnel key and revision. An absent cell is unavailable: it may
 * have no contributions or be hidden by the privacy threshold.
 */
function funnelCounterAnalyze(array $steps, array $cells, string $countMode = 'actor'): array {
    if (empty($steps)) {
        return [
            'entered' => null,
            'converted' => null,
            'overall_conversion' => null,
            'median_total_ms' => null,
            'steps' => [],
            'breakdown' => null,
            'trend' => null,
            'counted_by' => funnelCounterCountedBy($countMode),
        ];
    }

    $counts = array_fill(0, count($steps), null);
    foreach ($cells as $cellRow) {
        $index = ($cellRow['step'] ?? 0) - 1;
        if ($index >= 0 && $index < count($steps)) {
            $counts[$index] = ($counts[$index] ?? 0) + (int)($cellRow['n'] ?? 0);
        }
    }

    $entered = $counts[0];
    $converted = $counts[count($counts) - 1];

    $stepResults = [];
    foreach ($steps as $i => $step) {
        $count = $counts[$i];
        $previousCount = $i === 0 ? $entered : $counts[$i - 1];
        $dropped = $previousCount !== null && $count !== null ? $previousCount - $count : null;
        $stepResults[] = [
            'key' => $step['key'],
            'name' => $step['name'] ?? null,
            'count' => $count,
            'count_state' => $count === null ? 'unavailable' : 'reported',
            'conversion_from_entry' => funnelCounterSafeDiv($count, $entered),
            // The entry step has no previous step; 0 is deliberate so clients do not display
            // a misleading "100% from previous" on an empty funnel.
            'conversion_from_previous' => $i === 0 && $count !== null ? 0.0 : funnelCounterSafeDiv($count, $previousCount),
            'dropped' => $dropped,
            'drop_rate' => $i === 0 && $count !== null ? 0.0 : funnelCounterSafeDiv($dropped, $previousCount),
            'median_ms_from_previous' => null,
            'p90_ms_from_previous' => null,
        ];
    }

    return [
        'entered' => $entered,
        'converted' => $converted,
        'overall_conversion' => funnelCounterSafeDiv($converted, $entered),
        'median_total_ms' => null,
        'steps' => $stepResults,
        'breakdown' => null,
        'trend' => null,
        'counted_by' => funnelCounterCountedBy($countMode),
    ];
}

function funnelCounterCountedBy(string $countMode): string {
    return $countMode === 'attempt' ? 'install attempt' : 'install';
}

function funnelCounterSafeDiv(?int $numerator, ?int $denominator): ?float {
    return $numerator === null || $denominator === null || $denominator <= 0 ? null : $numerator / $denominator;
}
