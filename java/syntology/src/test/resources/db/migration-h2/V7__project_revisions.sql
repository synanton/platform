CREATE TABLE IF NOT EXISTS syntology.projects (
    tenant_id         VARCHAR(64)  NOT NULL,
    project_id        TEXT         NOT NULL,
    owner_actor_id    TEXT         NOT NULL,
    current_revision  BIGINT       NOT NULL DEFAULT 0,
    created_at        TIMESTAMP WITH TIME ZONE    NOT NULL,
    CONSTRAINT pk_projects PRIMARY KEY (tenant_id, project_id),
    CONSTRAINT ck_projects_current_revision CHECK (current_revision >= 0)
);

CREATE TABLE IF NOT EXISTS syntology.project_artifacts (
    tenant_id         VARCHAR(64)  NOT NULL,
    project_id        TEXT         NOT NULL,
    artifact_id       TEXT         NOT NULL,
    artifact_kind     VARCHAR(64)  NOT NULL,
    artifact_revision BIGINT       NOT NULL,
    content_digest    VARCHAR(71)  NOT NULL,
    media_type        TEXT         NOT NULL,
    profile_id        TEXT,
    provenance_ref    TEXT         NOT NULL,
    content           BYTEA        NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE    NOT NULL,
    CONSTRAINT pk_project_artifacts PRIMARY KEY (tenant_id, project_id, artifact_id, artifact_revision),
    CONSTRAINT fk_project_artifacts_project FOREIGN KEY (tenant_id, project_id)
        REFERENCES syntology.projects (tenant_id, project_id),
    CONSTRAINT ck_project_artifacts_revision CHECK (artifact_revision > 0)
);

CREATE TABLE IF NOT EXISTS syntology.project_revisions (
    tenant_id         VARCHAR(64)  NOT NULL,
    project_id        TEXT         NOT NULL,
    project_revision  BIGINT       NOT NULL,
    manifest_digest   VARCHAR(71)  NOT NULL,
    manifest_json     TEXT         NOT NULL,
    created_by        TEXT         NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE    NOT NULL,
    CONSTRAINT pk_project_revisions PRIMARY KEY (tenant_id, project_id, project_revision),
    CONSTRAINT fk_project_revisions_project FOREIGN KEY (tenant_id, project_id)
        REFERENCES syntology.projects (tenant_id, project_id),
    CONSTRAINT ck_project_revisions_revision CHECK (project_revision > 0)
);

CREATE TABLE IF NOT EXISTS syntology.project_validation_runs (
    tenant_id          VARCHAR(64)  NOT NULL,
    project_id         TEXT         NOT NULL,
    project_revision   BIGINT       NOT NULL,
    manifest_digest    VARCHAR(71)  NOT NULL,
    validation_run_id  TEXT         NOT NULL,
    validator_version  TEXT         NOT NULL,
    profile_version    TEXT         NOT NULL,
    ruleset_version    TEXT         NOT NULL,
    input_fingerprint  VARCHAR(71)  NOT NULL,
    outcome            VARCHAR(16)  NOT NULL,
    result_digest      VARCHAR(71)  NOT NULL,
    diagnostics_json   TEXT         NOT NULL,
    created_by         TEXT         NOT NULL,
    created_at         TIMESTAMP WITH TIME ZONE    NOT NULL,
    CONSTRAINT pk_project_validation_runs PRIMARY KEY (tenant_id, validation_run_id),
    CONSTRAINT fk_project_validation_revision FOREIGN KEY (tenant_id, project_id, project_revision)
        REFERENCES syntology.project_revisions (tenant_id, project_id, project_revision),
    CONSTRAINT uq_project_validation_input UNIQUE (
        tenant_id, project_id, project_revision, validator_version, ruleset_version, input_fingerprint, result_digest
    ),
    CONSTRAINT ck_project_validation_revision CHECK (project_revision > 0),
    CONSTRAINT ck_project_validation_outcome CHECK (outcome IN ('SUCCESS', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS idx_project_validation_eligibility
    ON syntology.project_validation_runs (
        tenant_id, project_id, project_revision, manifest_digest, ruleset_version, input_fingerprint, outcome
    );
