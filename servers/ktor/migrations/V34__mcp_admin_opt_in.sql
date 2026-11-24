-- Additive and default-off. Rollback application code can safely ignore the column.
ALTER TABLE users ADD COLUMN mcp_admin_enabled BOOLEAN NOT NULL DEFAULT FALSE;
