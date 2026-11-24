<?php

/** Account-owned delegation, never changeable by an access token itself. */
function handleMcpSettingsGet(): void {
    $session = requireSession();
    $q = getDb()->prepare('SELECT mcp_admin_enabled, role FROM users WHERE id = ?');
    $q->execute([$session['sub']]);
    $user = $q->fetch();
    jsonResponse(200, ['admin_enabled' => $user && $user['role'] === 'admin' && (bool)$user['mcp_admin_enabled']]);
}

function handleMcpSettingsUpdate(): void {
    $session = requireSession();
    $body = getJsonBody();
    if (!array_key_exists('admin_enabled', $body) || !is_bool($body['admin_enabled'])) {
        errorResponse(400, 'schema_violation', 'admin_enabled must be a boolean');
        return;
    }
    if ($body['admin_enabled']) requireAdmin($session);
    $q = getDb()->prepare('UPDATE users SET mcp_admin_enabled = ? WHERE id = ? AND status = ?' .
        ($body['admin_enabled'] ? " AND role = 'admin'" : ''));
    $q->execute([$body['admin_enabled'] ? 1 : 0, $session['sub'], 'active']);
    // MySQL reports zero affected rows for same-value updates, so verify instead of relying
    // on rowCount. The conditional update also prevents a concurrent demotion from delegating.
    $q = getDb()->prepare('SELECT mcp_admin_enabled, role, status FROM users WHERE id = ?');
    $q->execute([$session['sub']]);
    $user = $q->fetch();
    if (!$user || $user['status'] !== 'active' ||
        ($body['admin_enabled'] && ($user['role'] !== 'admin' || !(bool)$user['mcp_admin_enabled']))) {
        errorResponse(403, 'forbidden', 'Only an active admin can enable MCP management');
        return;
    }
    jsonResponse(200, ['admin_enabled' => (bool)$user['mcp_admin_enabled']]);
}
