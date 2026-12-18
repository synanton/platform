ALTER TABLE ingestion_cache.source_versions
    ADD project_release_id text;

ALTER TABLE ingestion_cache.source_versions
    ADD project_release_digest text;

ALTER TABLE ingestion_cache.quarantine_generations
    ADD project_release_id text;

ALTER TABLE ingestion_cache.quarantine_generations
    ADD project_release_digest text;
