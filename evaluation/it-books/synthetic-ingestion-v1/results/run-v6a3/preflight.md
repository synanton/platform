# Synthetic Ingestion v1 — run-v6a3 preflight record

**Run:** `synthetic-ingestion-v1-run6a3`
**Status:** PASS
**Platform:** `6308462b5b3ebf8805f31a80ccb755011d77163e`
**Content Extractor:** `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`
**Image tag:** `run6a3-6308462b`

## Preflight checks

- [x] Images built from exact authorized commits.
- [x] Runtime `EXTRACTION_ONTOLOGY_ID=it-books`.
- [x] Active IT Books release digest matches pinned `3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c`.
- [x] Active release UUID `7f627815-b9f8-43a0-8785-751188e7d944` recorded; differs from pinned release ID `47fe38f8-9f72-481b-826a-6c5b12a6027a` as a documented activation deviation.
- [x] Fixture/gold checksums and gold validator pass.
- [x] Run-v5 tracked artifacts unchanged.
- [x] `RESOLUTION_CONSUMER_ENABLED=false`, `EXTRACTION_GRAPH_ENABLED=false`, relation candidates NOT_EVALUATED.
