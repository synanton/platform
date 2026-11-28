# Synthetic Ingestion v1 — run-v4 preflight

**Run:** `synthetic-ingestion-v1-run4`
**Status:** PASS for prerequisites; run executed and recorded PARTIAL
**Platform:** `e0c55a1c12ad337a85d81af2afc9235fc76b12ba`
**Content Extractor:** `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`
**Image tag:** `run4-e0c55a1c12ad`

## Authorization

Option A conditional table policy approved; execution authorized on `e0c55a1c` / `c58a097` with unchanged fixture, gold, and ontology. See `authorization.md`.

## Identities

| Item | Identity |
|---|---|
| Source SHA-256 | `db4f2e992df82deb62578b0245eed4e99c04cb6bc16c88674820fbcb73add063` |
| Gold SHA-256 | `f12619bd00056e7e996c776f288c2c814840dae31549936e9cbb61b41f04411b` |
| Ontology | `it-books` / `47fe38f8-9f72-481b-826a-6c5b12a6027a` / `3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c` |
| Compose project | `synanton-local-real-demo` |
| Tenant | `synthetic-ingestion` |
| Chunk strategy | `semantic-benchmark` |
| Extraction provider | `regex` |
| Extraction consumer | disabled |
| Graph projection | disabled |

## Images

```
local-registry:5000/synanton/extraction-gateway@sha256:709445539a12078bc82f7ff362357a2fe98f94a61b906b1fe993aa51890e83e7
local-registry:5000/synanton/relix@sha256:8041fe74d8b113e24853fd2a8f91177a3baaa001a5e4aae5217924f32409ab30
local-registry:5000/synanton/security@sha256:fa9c057d97e81f71ab66f5d65b6ac733e7b4448bf48d696c94c5981a9a257519
local-registry:5000/synanton/synflux@sha256:d02d14d6636605fe54e677c1b1a958699d16c31ed38d80f3c489da3179dfd53c
local-registry:5000/synanton/synquest@sha256:a1e7838724a8a569b0b25ae963ece18e35550dece162546a01b220a5c716e1da
local-registry:5000/synanton/syntology@sha256:3a5f4b0a8bf94628ce5d4ca1b28ada4e16591500dc80683df7814de6ceb34ed9
```
