-- #896: persist the exact immutable binding identity/revision alongside ontology provenance.
ALTER TABLE ingestion_cache.source_versions
    ADD ontology_binding_id text;
ALTER TABLE ingestion_cache.source_versions
    ADD ontology_binding_revision bigint;
ALTER TABLE ingestion_cache.source_versions
    ADD ontology_binding_scope_type text;
ALTER TABLE ingestion_cache.source_versions
    ADD ontology_binding_scope_key text;
ALTER TABLE ingestion_cache.source_versions
    ADD ontology_binding_contract_version text;

ALTER TABLE ingestion_cache.quarantine_generations
    ADD ontology_binding_id text;
ALTER TABLE ingestion_cache.quarantine_generations
    ADD ontology_binding_revision bigint;
ALTER TABLE ingestion_cache.quarantine_generations
    ADD ontology_binding_scope_type text;
ALTER TABLE ingestion_cache.quarantine_generations
    ADD ontology_binding_scope_key text;
ALTER TABLE ingestion_cache.quarantine_generations
    ADD ontology_binding_contract_version text;
