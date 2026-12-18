CREATE TABLE IF NOT EXISTS syntology.ontology_drafts (
    tenant_id        VARCHAR(128) NOT NULL,
    ontology_id      VARCHAR(64)  NOT NULL,
    owner_actor_id   TEXT         NOT NULL,
    revision         BIGINT       NOT NULL,
    name             VARCHAR(255) NOT NULL,
    description      TEXT         NOT NULL,
    document_json    TEXT         NOT NULL,
    created_by       TEXT         NOT NULL,
    updated_by       TEXT         NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_ontology_drafts PRIMARY KEY (tenant_id, ontology_id),
    CONSTRAINT ck_ontology_drafts_revision CHECK (revision > 0)
);

CREATE INDEX IF NOT EXISTS idx_ontology_drafts_owner
    ON syntology.ontology_drafts (tenant_id, owner_actor_id, ontology_id);
