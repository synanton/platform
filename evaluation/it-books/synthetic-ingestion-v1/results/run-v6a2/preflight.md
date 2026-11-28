# Synthetic Ingestion v1 — run-v6a2 preflight record

**Run:** `synthetic-ingestion-v1-run6a2`
**Status:** FAILED — extraction resolver selects the wrong ontology
**Platform:** `265748dbfb99d390555caa62373cbc9bb7952662`
**Content Extractor:** `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`
**Image tag:** `run6a-265748db`

## Authorized activation

- Provider: deterministic `regex`
- Enabled: canonical extraction/chunking, mention extraction/typing
- `NOT_RUN`: canonical resolution, ontology validation, evidence binding, graph
- `NOT_EVALUATED`: relation candidates; no promotion or graph writes

## Actual runtime

- `EXTRACTION_CONSUMER_ENABLED=true`, tenant `synthetic-ingestion`
- `RESOLUTION_CONSUMER_ENABLED=false`, `EXTRACTION_GRAPH_ENABLED=false`
- `EXTACTION_PROVIDER=regex`, `CHUNK_STRATEGY=semantic-benchmark`
- IT Books schema activated for `synthetic-ingestion`; digest matches pinned `3a4a5edf...`.
- Active IT Books release ID: `bf3deca4-5d87-45ba-b1a3-3c575d09fc4f` (new activation UUID; pinned `47fe...`).
- Default ontology lookup (`supply-chain`) returns 404; extraction resolver omits `ontologyId`.
- Extraction consumer error: `No active ontology release for tenant synthetic-ingestion`
- `extraction_status=EXTRACTION_FAILED`; `extraction_results` rows `0`

## Result

Canonical/chunk baseline passed, but mention extraction never reached the provider because the resolver selects the default `supply-chain` ontology. See #987 and #989.
