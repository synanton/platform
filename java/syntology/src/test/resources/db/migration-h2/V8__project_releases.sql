CREATE TABLE IF NOT EXISTS syntology.project_releases (
    tenant_id          VARCHAR(64)  NOT NULL,
    release_id         VARCHAR(64)  NOT NULL,
    project_id         TEXT         NOT NULL,
    project_revision   BIGINT       NOT NULL,
    manifest_digest    VARCHAR(71)  NOT NULL,
    manifest_json      TEXT         NOT NULL,
    validation_run_id  TEXT         NOT NULL,
    created_by         TEXT         NOT NULL,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_project_releases PRIMARY KEY (tenant_id, release_id),
    CONSTRAINT uq_project_release_revision UNIQUE (tenant_id, project_id, project_revision),
    CONSTRAINT fk_project_release_revision FOREIGN KEY (tenant_id, project_id, project_revision)
        REFERENCES syntology.project_revisions (tenant_id, project_id, project_revision),
    CONSTRAINT fk_project_release_validation FOREIGN KEY (tenant_id, validation_run_id)
        REFERENCES syntology.project_validation_runs (tenant_id, validation_run_id),
    CONSTRAINT ck_project_release_revision CHECK (project_revision > 0)
);

CREATE INDEX IF NOT EXISTS idx_project_releases_project
    ON syntology.project_releases (tenant_id, project_id, project_revision DESC, release_id);
