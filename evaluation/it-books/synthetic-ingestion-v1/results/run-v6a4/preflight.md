# Synthetic Ingestion v1 — run-v6a4 preflight record

**Run:** `synthetic-ingestion-v1-run6a4`
**Status:** PASS
**Platform:** `30a365608f07418e4df25ca13c712b99a41a0c70`
**Content Extractor:** `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`
**Image tag:** `run6a4-30a36560`
**Isolation:** fresh local-real-demo project/data root; all previous run directories/releases untouched

## Preflight checks

- [x] Images built from current platform commit `30a365608f07418e4df25ca13c712b99a41a0c70` and content extractor `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`; pinned image digests recorded in `raw/image-digests.txt`.
- [x] Runtime `EXTRACTION_ONTOLOGY_ID=it-books`, `EXTRACTION_PROVIDER=regex`, `CHUNK_STRATEGY=semantic-benchmark`, consumer enabled; resolution/graph disabled.
- [x] Active IT Books release digest matches pinned `3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c`.
- [x] Active release UUID `5bc62f8b-5cd9-44f7-a6be-9b31fec712fa` recorded; differs from pinned release ID `47fe38f8-9f72-481b-826a-6c5b12a6027a` as a documented activation deviation.
- [x] Fixture/gold checksums match frozen values (`db4f2e992df82deb62578b0245eed4e99c04cb6bc16c88674820fbcb73add063`, `f12619bd00056e7e996c776f288c2c814840dae31549936e9cbb61b41f04411b`); gold validator passes.
- [x] Historical run-v6a3 artifacts unchanged and not overwritten.
- [x] `RESOLUTION_CONSUMER_ENABLED=false`, `EXTRACTION_GRAPH_ENABLED=false`, relation candidates NOT_EVALUATED.
