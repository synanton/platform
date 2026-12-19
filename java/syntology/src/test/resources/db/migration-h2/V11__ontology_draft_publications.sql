CREATE TABLE IF NOT EXISTS syntology.ontology_draft_publications (
    tenant_id                 VARCHAR(128) NOT NULL,
    release_id                VARCHAR(64)  NOT NULL,
    ontology_id               VARCHAR(64)  NOT NULL,
    version                   VARCHAR(32)  NOT NULL,
    draft_revision            BIGINT       NOT NULL,
    draft_owner_actor_id      TEXT         NOT NULL,
    content_digest            VARCHAR(71)  NOT NULL,
    release_digest            VARCHAR(64)  NOT NULL,
    snapshot_json             TEXT         NOT NULL,
    validation_run_id         TEXT         NOT NULL,
    validator_version         TEXT         NOT NULL,
    ruleset_version           TEXT         NOT NULL,
    validation_result_digest  VARCHAR(71)  NOT NULL,
    published_by              TEXT         NOT NULL,
    published_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_ontology_draft_publications PRIMARY KEY (tenant_id, release_id),
    CONSTRAINT uq_ontology_draft_publications_version UNIQUE (tenant_id, version),
    CONSTRAINT ck_ontology_draft_publications_revision CHECK (draft_revision > 0)
);

CREATE INDEX IF NOT EXISTS idx_ontology_draft_publications_ontology
    ON syntology.ontology_draft_publications (tenant_id, ontology_id, published_at);
