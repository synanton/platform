CREATE TABLE IF NOT EXISTS syntology.ontology_draft_validation_runs (
    tenant_id             VARCHAR(128) NOT NULL,
    validation_run_id     TEXT         NOT NULL,
    ontology_id           VARCHAR(64)  NOT NULL,
    draft_revision        BIGINT       NOT NULL,
    draft_owner_actor_id  TEXT         NOT NULL,
    content_digest        VARCHAR(71)  NOT NULL,
    snapshot_json         TEXT         NOT NULL,
    validator_version     TEXT         NOT NULL,
    ruleset_version       TEXT         NOT NULL,
    outcome               VARCHAR(16)  NOT NULL,
    result_digest         VARCHAR(71),
    diagnostics_json      TEXT         NOT NULL,
    created_by            TEXT         NOT NULL,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    started_at            TIMESTAMP WITH TIME ZONE,
    completed_at          TIMESTAMP WITH TIME ZONE,
    attempt_count         INT          NOT NULL DEFAULT 0,
    CONSTRAINT pk_ontology_draft_validation_runs
        PRIMARY KEY (tenant_id, validation_run_id),
    CONSTRAINT uq_ontology_draft_validation_snapshot
        UNIQUE (tenant_id, ontology_id, draft_revision, content_digest, validator_version, ruleset_version),
    CONSTRAINT ck_ontology_draft_validation_outcome
        CHECK (outcome IN ('QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED')),
    CONSTRAINT ck_ontology_draft_validation_revision CHECK (draft_revision > 0),
    CONSTRAINT ck_ontology_draft_validation_attempts CHECK (attempt_count >= 0)
);

CREATE INDEX IF NOT EXISTS idx_ontology_draft_validation_ontology
    ON syntology.ontology_draft_validation_runs (
        tenant_id, ontology_id, draft_revision, created_at
    );
