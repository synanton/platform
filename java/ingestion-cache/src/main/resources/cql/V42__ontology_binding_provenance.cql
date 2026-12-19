ALTER TABLE ingestion_cache.source_versions
    ADD ontology_id text;

ALTER TABLE ingestion_cache.source_versions
    ADD ontology_binding_source text;

ALTER TABLE ingestion_cache.quarantine_generations
    ADD ontology_id text;

ALTER TABLE ingestion_cache.quarantine_generations
    ADD ontology_binding_source text;
