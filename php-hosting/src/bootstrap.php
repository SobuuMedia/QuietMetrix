<?php

/**
 * First-run bootstrap. Idempotent and cheap: most requests do a single indexed
 * SELECT to confirm the schema is in place and the admin exists.
 *
 *   1. If `users` table is missing, execute schema.sql against the database.
 *   2. If no user with ADMIN_EMAIL exists, create one with ADMIN_PASSWORD.
 *
 * Designed for shared hosting where the operator just uploads files — there is
 * no separate /setup wizard, no CLI step required.
 */
function ensureInstalled(): void {
    $db = getDb();
    // A content-derived version also covers newly added guarded migrations.
    $version = hash('sha256', hash_file('sha256', __FILE__) . hash_file('sha256', __DIR__ . '/../schema.sql') . hash_file('sha256', __DIR__ . '/../ai-schema.sql') . "\0" . ADMIN_EMAIL);
    $isCurrent = static function () use ($db, $version): bool {
        try {
            $stmt = $db->prepare('SELECT 1 FROM qm_install_state WHERE state_key=? AND state_value=?');
            $stmt->execute(['bootstrap', $version]);
            return $stmt->fetchColumn() !== false;
        } catch (PDOException $e) {
            if ($e->getCode() === '42S02') return false;
            throw $e;
        }
    };
    if ($isCurrent()) return;
    $lock = 'qm_install_' . substr(hash('sha256', DB_NAME), 0, 40);
    $stmt = $db->prepare('SELECT GET_LOCK(?, 30)');
    $stmt->execute([$lock]);
    if ((int)$stmt->fetchColumn() !== 1) throw new RuntimeException('Could not acquire installation lock');
    try {
        if ($isCurrent()) return;
        $db->exec('CREATE TABLE IF NOT EXISTS qm_install_state (state_key VARCHAR(64) PRIMARY KEY, state_value VARCHAR(64) NOT NULL) ENGINE=InnoDB');
        runInstallation($db);
        $stmt = $db->prepare('INSERT INTO qm_install_state (state_key,state_value) VALUES (?,?) ON DUPLICATE KEY UPDATE state_value=VALUES(state_value)');
        $stmt->execute(['bootstrap', $version]);
    } finally {
        $stmt = $db->prepare('SELECT RELEASE_LOCK(?)');
        $stmt->execute([$lock]);
    }
}

/** Idempotent installation work, executed under the installation lock. */
function runInstallation(PDO $db): void {
    $db->exec("CREATE TABLE IF NOT EXISTS qm_maintenance_state (state_key VARCHAR(64) PRIMARY KEY, state_value TEXT NOT NULL) ENGINE=InnoDB");

    // 1. Schema bootstrap
    if (!tableExists($db, 'users')) {
        $sql = file_get_contents(__DIR__ . '/../schema.sql');
        if ($sql === false) {
            throw new RuntimeException('schema.sql is missing from the deployment');
        }

        // Strip line comments (`-- ...` to end-of-line) BEFORE splitting on `;`.
        // Without this, a stray `;` inside a comment would truncate a statement
        // mid-definition. The schema has no string literals containing `;`, so
        // a naive split-on-semicolon is otherwise safe.
        $cleaned = preg_replace('/--[^\r\n]*/', '', $sql);

        foreach (explode(';', $cleaned) as $stmt) {
            $stmt = trim($stmt);
            if ($stmt === '') continue;
            $db->exec($stmt);
        }
    }

    if (!tableExists($db, 'ai_summary_cache')) {
        foreach (explode(';', file_get_contents(__DIR__ . '/../ai-schema.sql')) as $statement) {
            if (trim($statement) !== '') $db->exec($statement);
        }
    }

    createTableIfMissing($db, 'auth_sessions', "CREATE TABLE auth_sessions (
        id VARCHAR(64) PRIMARY KEY, user_id VARCHAR(36) NOT NULL,
        refresh_hash CHAR(64) NOT NULL, expires_at BIGINT NOT NULL,
        INDEX auth_sessions_expiry (expires_at),
        FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");

    createTableIfMissing($db, 'request_rate_buckets', "CREATE TABLE request_rate_buckets (
        bucket_key CHAR(64) PRIMARY KEY, attempts INT NOT NULL DEFAULT 0, expires_at BIGINT NOT NULL,
        INDEX request_rate_buckets_expiry (expires_at)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");

    // 1b. Additive column migrations for installs created before these columns
    // existed. MySQL has no portable `ADD COLUMN IF NOT EXISTS`, so guard each
    // ALTER with an information_schema check. Cheap: a handful of indexed reads.
    addColumnIfMissing($db, 'users', 'mcp_admin_enabled', 'TINYINT(1) NOT NULL DEFAULT 0');
    addColumnIfMissing($db, 'users', 'status', "VARCHAR(20) NOT NULL DEFAULT 'active'");
    addColumnIfMissing($db, 'users', 'invite_token', 'CHAR(64) NULL');
    addColumnIfMissing($db, 'users', 'invite_expires', 'VARCHAR(32) NULL');
    addColumnIfMissing($db, 'projects', 'description', 'VARCHAR(1000) NULL');
    addColumnIfMissing($db, 'projects', 'icon_key', "VARCHAR(32) NOT NULL DEFAULT 'book'");
    addColumnIfMissing($db, 'projects', 'declared_platforms', 'JSON NULL');
    addColumnIfMissing($db, 'projects', 'api_key_last4', 'CHAR(4) NULL');
    createTableIfMissing($db, 'funnels', "
        CREATE TABLE funnels (
            id              VARCHAR(36)   NOT NULL,
            project_id      VARCHAR(36)   NOT NULL,
            funnel_key      VARCHAR(64)   NOT NULL,
            name            VARCHAR(255)  NOT NULL,
            description     VARCHAR(1000) NULL,
            steps           JSON          NOT NULL,
            window_seconds  BIGINT        NOT NULL DEFAULT 604800,
            source          VARCHAR(16)   NOT NULL DEFAULT 'dashboard',
            locked          TINYINT(1)    NOT NULL DEFAULT 0,
            count_mode      VARCHAR(16)   NOT NULL DEFAULT 'actor',
            identity_scope  VARCHAR(32)   NOT NULL DEFAULT 'install_or_session',
            correlation_property VARCHAR(128) NULL,
            revision       INT           NOT NULL DEFAULT 0,
            archived_at     VARCHAR(32)   NULL,
            created_at      VARCHAR(32)   NOT NULL,
            updated_at      VARCHAR(32)   NOT NULL,
            PRIMARY KEY (id),
            UNIQUE KEY idx_funnels_project_key (project_id, funnel_key),
            CONSTRAINT fk_funnels_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
    ");
    addColumnIfMissing($db, 'funnels', 'count_mode', "VARCHAR(16) NOT NULL DEFAULT 'actor'");
    addColumnIfMissing($db, 'funnels', 'identity_scope', "VARCHAR(32) NOT NULL DEFAULT 'install_or_session'");
    addColumnIfMissing($db, 'funnels', 'correlation_property', 'VARCHAR(128) NULL');
    addColumnIfMissing($db, 'funnels', 'revision', 'INT NOT NULL DEFAULT 0');
    createTableIfMissing($db, 'funnel_manifests', "
        CREATE TABLE funnel_manifests (
            project_id VARCHAR(36) NOT NULL,
            namespace VARCHAR(128) NOT NULL,
            revision BIGINT NOT NULL,
            updated_at VARCHAR(32) NOT NULL,
            PRIMARY KEY (project_id, namespace),
            CONSTRAINT fk_funnel_manifests_project FOREIGN KEY (project_id) REFERENCES projects(id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
    ");
    createTableIfMissing($db, 'funnel_definition_revisions', "
        CREATE TABLE funnel_definition_revisions (
            project_id VARCHAR(36) NOT NULL,
            funnel_key VARCHAR(64) NOT NULL,
            revision INT NOT NULL,
            steps JSON NOT NULL,
            window_seconds BIGINT NOT NULL,
            count_mode VARCHAR(16) NOT NULL,
            identity_scope VARCHAR(32) NOT NULL,
            correlation_property VARCHAR(128) NULL,
            created_at VARCHAR(32) NOT NULL,
            PRIMARY KEY (project_id, funnel_key, revision),
            CONSTRAINT fk_funnel_revisions_project FOREIGN KEY (project_id) REFERENCES projects(id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
    ");
    $db->exec("UPDATE funnels SET revision=1 WHERE source='dashboard' AND revision=0");
    $db->exec('INSERT IGNORE INTO funnel_definition_revisions (project_id,funnel_key,revision,steps,window_seconds,count_mode,identity_scope,correlation_property,created_at) SELECT project_id,funnel_key,revision,steps,window_seconds,count_mode,identity_scope,correlation_property,created_at FROM funnels');
    // A/B testing experiment definitions -- see docs/sdk/experiments.md.
    createTableIfMissing($db, 'experiments', "
        CREATE TABLE experiments (
            id               VARCHAR(36)  NOT NULL,
            project_id       VARCHAR(36)  NOT NULL,
            experiment_key   VARCHAR(32)  NOT NULL,
            name             VARCHAR(255) NOT NULL,
            screen           VARCHAR(128) NULL,
            status           VARCHAR(16)  NOT NULL DEFAULT 'draft',
            traffic_percent  INT          NOT NULL DEFAULT 100,
            variants         JSON         NOT NULL,
            countries        JSON         NULL,
            created_at       VARCHAR(32)  NOT NULL,
            updated_at       VARCHAR(32)  NOT NULL,
            started_at       VARCHAR(32)  NULL,
            ended_at         VARCHAR(32)  NULL,
            PRIMARY KEY (id),
            UNIQUE KEY idx_experiments_project_key (project_id, experiment_key),
            CONSTRAINT fk_experiments_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
    ");
    $db->exec("CREATE TABLE IF NOT EXISTS experiment_keys (
        project_id VARCHAR(36) NOT NULL, experiment_key VARCHAR(32) NOT NULL,
        PRIMARY KEY (project_id, experiment_key),
        FOREIGN KEY (project_id) REFERENCES projects(id) ON DELETE CASCADE
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
    $db->exec('INSERT IGNORE INTO experiment_keys (project_id, experiment_key) SELECT project_id, experiment_key FROM experiments');
    addColumnIfMissing($db, 'experiments', 'run_number', 'INT NOT NULL DEFAULT 1');
    addColumnIfMissing($db, 'experiments', 'archived', 'BOOLEAN NOT NULL DEFAULT FALSE');
    addColumnIfMissing($db, 'experiments', 'history', 'TEXT NULL');
    addColumnIfMissing($db, 'experiments', 'config_schema', 'INT NOT NULL DEFAULT 2');
    addColumnIfMissing($db, 'experiments', 'description', 'TEXT NULL');
    addColumnIfMissing($db, 'experiments', 'goal_label', 'VARCHAR(100) NULL');
    addColumnIfMissing($db, 'experiments', 'activity', 'TEXT NULL');
    addColumnIfMissing($db, 'experiments', 'created_by', 'VARCHAR(64) NULL');
    addColumnIfMissing($db, 'experiments', 'creation_source', 'VARCHAR(32) NULL');
    addColumnIfMissing($db, 'experiments', 'selected_variant', 'VARCHAR(32) NULL');
    addColumnIfMissing($db, 'experiments', 'mode', "VARCHAR(16) NOT NULL DEFAULT 'legacy'");
    addColumnIfMissing($db, 'experiments', 'placement_key', 'VARCHAR(64) NULL');
    addColumnIfMissing($db, 'experiments', 'revision', 'INT NOT NULL DEFAULT 0');
    addColumnIfMissing($db, 'experiments', 'b_percent', 'INT NULL');
    addColumnIfMissing($db, 'experiments', 'languages', 'JSON NULL');
    addColumnIfMissing($db, 'experiments', 'match_mode', "VARCHAR(8) NOT NULL DEFAULT 'all'");
    addColumnIfMissing($db, 'experiments', 'goal_event', 'VARCHAR(64) NULL');
    addColumnIfMissing($db, 'experiments', 'icon_key', 'VARCHAR(32) NULL');
    // Personal access tokens (agents/CLIs) — see docs/agents/setup.md.
    createTableIfMissing($db, 'access_tokens', "
        CREATE TABLE access_tokens (
            id            VARCHAR(36)  NOT NULL,
            user_id       VARCHAR(36)  NOT NULL,
            name          VARCHAR(255) NOT NULL,
            token_hash    CHAR(64)     NOT NULL,
            token_last4   CHAR(4)      NOT NULL,
            scopes        VARCHAR(500) NOT NULL,
            created_at    VARCHAR(32)  NOT NULL,
            expires_at    VARCHAR(32)  NULL,
            last_used_at  VARCHAR(32)  NULL,
            revoked_at    VARCHAR(32)  NULL,
            PRIMARY KEY (id),
            UNIQUE KEY idx_access_tokens_hash (token_hash),
            KEY idx_access_tokens_user (user_id, revoked_at),
            CONSTRAINT fk_at_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
    ");
    // Idempotent POST /projects (agents/CLIs retrying a lost response). The INSERT in
    // handleProjectsCreate() always references this column, so an install missing it would
    // fail to create ANY project, not just skip idempotency — this guard is load-bearing.
    addColumnIfMissing($db, 'projects', 'idempotency_key', 'VARCHAR(128) NULL');
    addIndexIfMissing($db, 'projects', 'idx_projects_owner_idempotency',
        'UNIQUE KEY idx_projects_owner_idempotency (owner_user_id, idempotency_key)');
    // Aggregate-only counter ingest (see counters.php / counterRegistry.php). Every
    // /aggregates, /transitions, /search, /friction, /sessions and /retention route reads
    // through these; without this guard an existing install's counters table never gets
    // created (schema.sql alone never runs against it) and every one of those routes 500s.
    createTableIfMissing($db, 'counters', "
        CREATE TABLE counters (
            project_id   VARCHAR(36)  NOT NULL,
            day          VARCHAR(10)  NOT NULL,
            metric       VARCHAR(64)  NOT NULL,
            platform     VARCHAR(20)  NOT NULL DEFAULT '',
            app_version  VARCHAR(32)  NOT NULL DEFAULT '',
            country      CHAR(2)      NOT NULL DEFAULT '',
            dims_hash    CHAR(64)     NOT NULL,
            dims         TEXT         NOT NULL,
            n            BIGINT       NOT NULL DEFAULT 0,
            devices      BIGINT       NOT NULL DEFAULT 0,
            updated_at   VARCHAR(32)  NOT NULL,
            PRIMARY KEY (project_id, day, metric, platform, app_version, country, dims_hash),
            KEY idx_counters_project_metric_day (project_id, metric, day),
            CONSTRAINT fk_counters_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
    ");
    createTableIfMissing($db, 'counters_quarantine', "
        CREATE TABLE counters_quarantine (
            id                 BIGINT       NOT NULL AUTO_INCREMENT,
            project_id         VARCHAR(36)  NOT NULL,
            payload            TEXT         NOT NULL,
            quarantine_reason  VARCHAR(50)  NOT NULL,
            quarantine_detail  TEXT,
            quarantined_at     VARCHAR(32)  NOT NULL,
            PRIMARY KEY (id),
            KEY idx_counters_quarantine_project (project_id, quarantined_at),
            CONSTRAINT fk_counters_q_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
    ");
    createTableIfMissing($db, 'counter_batch_receipts', "
        CREATE TABLE counter_batch_receipts (
            project_id   VARCHAR(36) NOT NULL,
            batch_id     VARCHAR(64) NOT NULL,
            payload_hash CHAR(64) NOT NULL,
            claim_token  CHAR(32) NOT NULL,
            accepted     INT NOT NULL DEFAULT 0,
            quarantined  INT NOT NULL DEFAULT 0,
            created_at   VARCHAR(32) NOT NULL,
            PRIMARY KEY (project_id, batch_id),
            KEY idx_counter_batch_receipts_created (created_at),
            CONSTRAINT fk_counter_batch_receipt_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
    ");
    createTableIfMissing($db, 'counter_cells_v2', "
        CREATE TABLE counter_cells_v2 (
            project_id VARCHAR(36) NOT NULL, day VARCHAR(10) NOT NULL, hour SMALLINT NOT NULL DEFAULT -1,
            metric VARCHAR(64) NOT NULL, platform VARCHAR(20) NOT NULL DEFAULT 'unknown',
            sdk_version VARCHAR(32) NOT NULL DEFAULT 'unknown',
            app_version VARCHAR(32) NOT NULL DEFAULT '', country CHAR(2) NOT NULL DEFAULT '  ',
            segment_kind VARCHAR(20) NOT NULL DEFAULT 'global', segment_value VARCHAR(128) NOT NULL DEFAULT 'all',
            dims_hash CHAR(64) NOT NULL, cardinality_hash CHAR(64) NULL, dims TEXT NOT NULL, n BIGINT NOT NULL DEFAULT 0,
            contributors BIGINT NOT NULL DEFAULT 0, updated_at VARCHAR(32) NOT NULL,
            PRIMARY KEY (project_id, day, hour, metric, platform, app_version, country, dims_hash, segment_kind, segment_value),
            KEY idx_counter_cells_v2_project_metric_time (project_id, metric, day, hour),
            KEY idx_counter_cells_v2_segment_time (project_id, metric, segment_kind, segment_value, day, hour),
            CONSTRAINT fk_counter_cells_v2_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
    ");
    addColumnIfMissing($db, 'counter_cells_v2', 'sdk_version', "VARCHAR(32) NOT NULL DEFAULT 'unknown'");
    addColumnIfMissing($db, 'counter_cells_v2', 'segment_kind', "VARCHAR(20) NOT NULL DEFAULT 'global'");
    addColumnIfMissing($db, 'counter_cells_v2', 'segment_value', "VARCHAR(128) NOT NULL DEFAULT 'all'");
    addColumnIfMissing($db, 'counter_cells_v2', 'cardinality_hash', 'CHAR(64) NULL');
    if ($db->getAttribute(PDO::ATTR_DRIVER_NAME) === 'mysql') {
        $primary = $db->query("SELECT COLUMN_NAME FROM information_schema.statistics WHERE table_schema=DATABASE() AND table_name='counter_cells_v2' AND index_name='PRIMARY' ORDER BY seq_in_index")->fetchAll(PDO::FETCH_COLUMN);
        $expectedPrimary = ['project_id','day','hour','metric','platform','app_version','country','dims_hash','segment_kind','segment_value'];
        if ($primary !== $expectedPrimary) {
            $db->exec('ALTER TABLE counter_cells_v2 DROP PRIMARY KEY, ADD PRIMARY KEY (project_id,day,hour,metric,platform,app_version,country,dims_hash,segment_kind,segment_value)');
        }
        addIndexIfMissing($db, 'counter_cells_v2', 'idx_counter_cells_v2_segment_time', 'KEY idx_counter_cells_v2_segment_time (project_id,metric,segment_kind,segment_value,day,hour)');
        addIndexIfMissing($db, 'counter_cells_v2', 'idx_counter_cells_v2_cardinality', 'KEY idx_counter_cells_v2_cardinality (project_id,metric,cardinality_hash)');
    }
    createTableIfMissing($db, 'counter_batch_receipts_v2', "
        CREATE TABLE counter_batch_receipts_v2 (
            project_id VARCHAR(36) NOT NULL, batch_id VARCHAR(64) NOT NULL,
            payload_hash CHAR(64) NOT NULL, claim_token CHAR(32) NOT NULL,
            accepted INT NOT NULL DEFAULT 0, created_at VARCHAR(32) NOT NULL, expires_at VARCHAR(32) NOT NULL,
            PRIMARY KEY (project_id, batch_id), KEY idx_counter_batch_receipts_v2_created (created_at),
            KEY idx_counter_batch_receipts_v2_expires (expires_at),
            CONSTRAINT fk_counter_batch_receipt_v2_project FOREIGN KEY (project_id) REFERENCES projects (id) ON DELETE CASCADE
        ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
    ");
    addColumnIfMissing($db, 'counter_batch_receipts_v2', 'expires_at', "VARCHAR(32) NOT NULL DEFAULT '9999-12-31T23:59:59Z'");
    addIndexIfMissing($db, 'counter_batch_receipts_v2', 'idx_counter_batch_receipts_v2_expires', 'KEY idx_counter_batch_receipts_v2_expires (expires_at)');

    // 1d. Drop the raw event-stream ingest path (see the Ktor V19__drop_events.sql
    // migration): /track is gone, so nothing writes to these tables or reads these columns
    // any more. One-way and destructive on an existing install's historical event/session
    // data, same as the Ktor migration — this is the PHP side of that same breaking change.
    dropTableIfExists($db, 'events_quarantine');
    dropTableIfExists($db, 'ingest_audit');
    dropTableIfExists($db, 'install_meta');
    dropTableIfExists($db, 'events_inbox');
    dropTableIfExists($db, 'sessions');
    dropTableIfExists($db, 'events');
    dropColumnIfExists($db, 'projects', 'install_salt');
    dropColumnIfExists($db, 'projects', 'analytics_salt');
    dropColumnIfExists($db, 'projects', 'strict_schema');
    dropColumnIfExists($db, 'projects', 'allowed_events');

    addColumnIfMissing($db, 'users', 'plan_id', 'VARCHAR(50) NULL');
    addColumnIfMissing($db, 'users', 'tenant_id', "VARCHAR(64) NOT NULL DEFAULT 'legacy'");
    addColumnIfMissing($db, 'users', 'platform_operator', 'TINYINT(1) NOT NULL DEFAULT 0');

    // 2. First admin user
    $stmt = $db->prepare('SELECT id FROM users WHERE email = ? LIMIT 1');
    $stmt->execute([ADMIN_EMAIL]);
    if ($stmt->fetch() === false) {
        $db->prepare(
            'INSERT INTO users (id, email, password_hash, role, created_at) VALUES (?, ?, ?, ?, ?)'
        )->execute([
            uuid4(),
            ADMIN_EMAIL,
            password_hash(ADMIN_PASSWORD, PASSWORD_BCRYPT, ['cost' => 10]),
            'admin',
            now(),
        ]);
    }
    $db->prepare('UPDATE users SET platform_operator=1 WHERE email=?')->execute([ADMIN_EMAIL]);
}

/**
 * Adds `$column $definition` to `$table` if the column is not already present.
 * Idempotent ALTER for shared-hosting MySQL (no `ADD COLUMN IF NOT EXISTS`).
 */
function addColumnIfMissing(PDO $db, string $table, string $column, string $definition): void {
    $stmt = $db->prepare(
        'SELECT 1 FROM information_schema.columns
         WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ? LIMIT 1'
    );
    $stmt->execute([$table, $column]);
    if ($stmt->fetchColumn() === false) {
        // Identifiers are hard-coded constants from this file, not user input.
        $db->exec("ALTER TABLE `$table` ADD COLUMN `$column` $definition");
    }
}

/**
 * Creates `$table` from `$createSql` if it does not already exist. Sibling to
 * addColumnIfMissing() for whole tables introduced after a project shipped: schema.sql
 * alone never runs against an existing install (it only executes when `users` is missing),
 * so a new table needs its own guarded CREATE here.
 */
function createTableIfMissing(PDO $db, string $table, string $createSql): void {
    if (!tableExists($db, $table)) {
        $db->exec($createSql);
    }
}

/** Drops `$table` if it exists. Sibling to createTableIfMissing() for a table removed after
 *  a project shipped — see ensureInstalled()'s step 1d. MySQL supports DROP TABLE IF EXISTS
 *  natively, so this needs no information_schema guard of its own. */
function dropTableIfExists(PDO $db, string $table): void {
    // Identifiers are hard-coded constants from this file, not user input.
    $db->exec("DROP TABLE IF EXISTS `$table`");
}

/**
 * Drops `$column` from `$table` if it is present. Sibling to addColumnIfMissing() — MySQL has
 * no portable `DROP COLUMN IF EXISTS`, so this guards with the same information_schema check.
 */
function dropColumnIfExists(PDO $db, string $table, string $column): void {
    $stmt = $db->prepare(
        'SELECT 1 FROM information_schema.columns
         WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ? LIMIT 1'
    );
    $stmt->execute([$table, $column]);
    if ($stmt->fetchColumn() !== false) {
        // Identifiers are hard-coded constants from this file, not user input.
        $db->exec("ALTER TABLE `$table` DROP COLUMN `$column`");
    }
}

/**
 * Adds `$indexDefinition` (e.g. "UNIQUE KEY name (col1, col2)") to `$table` if an index of
 * that name does not already exist. Sibling to addColumnIfMissing() — MySQL has no portable
 * `CREATE INDEX IF NOT EXISTS` either, so this guards with the same information_schema check.
 */
function addIndexIfMissing(PDO $db, string $table, string $indexName, string $indexDefinition): void {
    $stmt = $db->prepare(
        'SELECT 1 FROM information_schema.statistics
         WHERE table_schema = DATABASE() AND table_name = ? AND index_name = ? LIMIT 1'
    );
    $stmt->execute([$table, $indexName]);
    if ($stmt->fetchColumn() === false) {
        // Identifiers are hard-coded constants from this file, not user input.
        $db->exec("ALTER TABLE `$table` ADD $indexDefinition");
    }
}

/**
 * Resolve the analytics window in seconds from the `?range` token (1h, 1d, 7d,
 * 30d, 90d), falling back to the legacy `?days` query param. Clamped to
 * [1 day .. $maxDays].
 */
function windowSeconds(int $maxDays = 365): int {
    static $map = ['1h' => 3600, '1d' => 86400, '7d' => 604800, '30d' => 2592000, '90d' => 7776000];
    $range = $_GET['range'] ?? null;
    if (is_string($range) && isset($map[$range])) {
        return min($map[$range], $maxDays * 86400);
    }
    $days = max(1, min($maxDays, (int)($_GET['days'] ?? 30)));
    return $days * 86400;
}
