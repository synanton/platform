CREATE TABLE IF NOT EXISTS syntology.ontology_bindings (
    tenant_id         VARCHAR(128) NOT NULL,
    binding_id        VARCHAR(64)  NOT NULL,
    scope_type        VARCHAR(32)  NOT NULL,
    scope_key         VARCHAR(128) NOT NULL,
    owner_actor_id    TEXT         NOT NULL,
    current_revision  BIGINT       NOT NULL,
    state             VARCHAR(16)  NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_ontology_bindings PRIMARY KEY (tenant_id, binding_id),
    CONSTRAINT uq_ontology_bindings_scope UNIQUE (tenant_id, scope_type, scope_key),
    CONSTRAINT ck_ontology_bindings_scope CHECK (scope_type IN ('WORKSPACE_DEFAULT')),
    CONSTRAINT ck_ontology_bindings_state CHECK (state IN ('ACTIVE', 'REVOKED')),
    CONSTRAINT ck_ontology_bindings_revision CHECK (current_revision > 0)
);

CREATE INDEX IF NOT EXISTS idx_ontology_bindings_owner
    ON syntology.ontology_bindings (tenant_id, owner_actor_id, scope_type, scope_key);

CREATE TABLE IF NOT EXISTS syntology.ontology_binding_revisions (
    tenant_id              VARCHAR(128) NOT NULL,
    binding_id             VARCHAR(64)  NOT NULL,
    revision               BIGINT       NOT NULL,
    scope_type             VARCHAR(32)  NOT NULL,
    scope_key              VARCHAR(128) NOT NULL,
    state                  VARCHAR(16)  NOT NULL,
    project_release_id     VARCHAR(64)  NOT NULL,
    project_release_digest VARCHAR(71)  NOT NULL,
    ontology_id            VARCHAR(64)  NOT NULL,
    ontology_release_id    VARCHAR(255) NOT NULL,
    ontology_release_digest VARCHAR(71) NOT NULL,
    profile_id             VARCHAR(128),
    owner_actor_id         TEXT         NOT NULL,
    changed_by             TEXT         NOT NULL,
    change_reason          VARCHAR(512),
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_ontology_binding_revisions PRIMARY KEY (tenant_id, binding_id, revision),
    CONSTRAINT fk_ontology_binding_revisions_head FOREIGN KEY (tenant_id, binding_id)
        REFERENCES syntology.ontology_bindings (tenant_id, binding_id),
    CONSTRAINT ck_ontology_binding_revisions_revision CHECK (revision > 0),
    CONSTRAINT ck_ontology_binding_revisions_scope CHECK (scope_type IN ('WORKSPACE_DEFAULT')),
    CONSTRAINT ck_ontology_binding_revisions_state CHECK (state IN ('ACTIVE', 'REVOKED'))
);

CREATE TABLE IF NOT EXISTS syntology.ontology_binding_audit (
    tenant_id                VARCHAR(128) NOT NULL,
    event_id                 VARCHAR(64)  NOT NULL,
    binding_id               VARCHAR(64)  NOT NULL,
    revision                 BIGINT       NOT NULL,
    operation                VARCHAR(16)  NOT NULL,
    actor_id                 TEXT         NOT NULL,
    previous_revision        BIGINT,
    previous_state           VARCHAR(16),
    new_state                VARCHAR(16)  NOT NULL,
    outcome                  VARCHAR(16)  NOT NULL,
    project_release_id       VARCHAR(64)  NOT NULL,
    project_release_digest   VARCHAR(71)  NOT NULL,
    ontology_id              VARCHAR(64)  NOT NULL,
    ontology_release_id      VARCHAR(255) NOT NULL,
    ontology_release_digest  VARCHAR(71)  NOT NULL,
    change_reason            VARCHAR(512),
    occurred_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_ontology_binding_audit PRIMARY KEY (tenant_id, event_id),
    CONSTRAINT uq_ontology_binding_audit_revision UNIQUE (tenant_id, binding_id, revision),
    CONSTRAINT fk_ontology_binding_audit_revision FOREIGN KEY (tenant_id, binding_id, revision)
        REFERENCES syntology.ontology_binding_revisions (tenant_id, binding_id, revision),
    CONSTRAINT ck_ontology_binding_audit_revision CHECK (revision > 0),
    CONSTRAINT ck_ontology_binding_audit_operation CHECK (operation IN ('CREATE', 'UPDATE', 'REVOKE', 'REACTIVATE')),
    CONSTRAINT ck_ontology_binding_audit_new_state CHECK (new_state IN ('ACTIVE', 'REVOKED')),
    CONSTRAINT ck_ontology_binding_audit_previous_state CHECK (previous_state IS NULL OR previous_state IN ('ACTIVE', 'REVOKED')),
    CONSTRAINT ck_ontology_binding_audit_outcome CHECK (outcome = 'COMMITTED')
);

CREATE INDEX IF NOT EXISTS idx_ontology_binding_audit_binding
    ON syntology.ontology_binding_audit (tenant_id, binding_id, revision);
