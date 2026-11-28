# Synthetic Ingestion v1 — run-v6a preflight record

**Run:** `synthetic-ingestion-v1-run6a`
**Status:** FAILED — missing active ontology release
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
- `EXTRACTION_PROVIDER=regex`, `CHUNK_STRATEGY=semantic-benchmark`
- Active ontology release for tenant `synthetic-ingestion`: **absent**
- Extraction consumer error: `No active ontology release for tenant synthetic-ingestion`
- `extraction_status=EXTRACTION_FAILED`; `extraction_results` rows `0`

## Result

Canonical/chunk baseline passed, but mention extraction never reached the provider. See follow-up #987.
