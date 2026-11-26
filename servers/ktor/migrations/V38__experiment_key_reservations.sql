-- Keys are never reused: delayed old events must not contaminate a new experiment.
CREATE TABLE experiment_keys (
    project_id BIGINT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    experiment_key VARCHAR(32) NOT NULL,
    PRIMARY KEY (project_id, experiment_key)
);
INSERT INTO experiment_keys (project_id, experiment_key) SELECT project_id, experiment_key FROM experiments;
