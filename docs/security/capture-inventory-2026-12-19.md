---
title: "Historical Diagnostic Capture Inventory (2026-12-19)"
status: "in-progress"
last_reviewed: "2026-12-19"
owner: "andreminin"
issue: "#830"
---

# Historical Diagnostic Capture Inventory

**Scope:** First evidence-producing inventory pass for #830, covering the SCEP diagnostic capture
directory (`LLM_EXTRACTION_CAPTURE_*`) and adjacent historical capture artifacts. No raw captured
content is reproduced here.

**Research context:** Synanton is a research project and the homelab Kubernetes cluster is a
research prototyping environment, not production infrastructure. This inventory governs diagnostic
capture and potentially sensitive artifacts across research environments; it does not imply that
Synanton has a production deployment, production operations, or a staging-to-production release
pipeline. Research environments can still process real tenant or sensitive data: the relevant
distinction is synthetic/research data versus real tenant/sensitive data, not production versus
non-production.

**Baseline inspected:** Platform `main` at `db783d9c` (post-#1109/#1110/#1111), Content Extractor
sibling checkout at `c58a097`.

**Inventory status:** Partial. Repository, current workstation, CI workflow definitions, local
Compose/demo configuration, local artifacts, and the research-prototyping homelab Kubernetes
cluster (2026-12-19 follow-up) were inspected. No diagnostic capture configuration or residual
capture files were found in those inspected scopes. Homelab inspection has explicit historical-log
and Longhorn-replica evidence limitations recorded below. Staging/pre-production is
**NOT-APPLICABLE** under the research deployment model, subject to confirmation that no such
environment exists. Shared DEV and remote capture directories require existence confirmation
rather than assumption; other developer machines remain **unknown**. The #1109 structural gate
remains unchanged and enforced.

**Canonical environment/ownership matrix:** [`capture-environment-matrix.md`](./capture-environment-matrix.md)
(owners, evidence status, access gaps and exit criteria for every known scope; unknown remains
unknown until evidence/remediation/risk acceptance).

## Method and evidence

- Searched current repository configuration, docs, Compose files, k8s manifests, workflows, and
  scripts for `LLM_EXTRACTION_CAPTURE_*`, `captureEnabled`, `captureDir`, and capture-store
  references.
- Searched git history with `git log --all -S'LLM_EXTRACTION_CAPTURE_ENABLED'` and checked changed
  paths; changes were limited to application code, the default configuration, and security docs.
- Checked the current shell environment for `LLM_EXTRACTION_CAPTURE_*` variables.
- Searched `/home/aminin/workspace` and `/tmp` for files matching `quarantine-*.jsonl` or
  `parse-failure-*.json`, excluding dependency/cache/build internals, and inspected local
  `build-local-old/run-*-captures` directory metadata without printing raw contents.
- Verified the two tracked capture files through `git ls-files` and their SHA-256 hashes.
- Homelab follow-up (read-only): inspected the live context's namespaces, nodes, all Deployment,
  ReplicaSet, StatefulSet, DaemonSet, Job, CronJob, and Pod templates, all ConfigMap keys/values,
  Secret key names only (no Secret values), deployment rollout history, lack of Helm/GitOps
  releases for synanton, image creation timestamps from node1 containerd, PVC/PV storage mapping,
  and capture-artifact filenames under mapped local/NFS/Longhorn storage. Longhorn replica
  filesystems were inspected with read-only `debugfs` via the existing node `instance-manager` pod;
  no cluster resources, configuration, or data were modified.

## Environment inventory

| Environment / scope | Operator / owner | Extraction has run? | Current capture configuration | Historical capture status | Capture locations / residual state | Data classification | Disposition / status |
|---|---|---|---|---|---|---|---|
| **Current developer workstation (M70Q)** | `andreminin` | Yes, local tests/evaluation | No `LLM_EXTRACTION_CAPTURE_*` variables in current shell; `application.yml` defaults `capture-enabled=false`, path/env/classification blank | Explicit local evaluation capture used for gateway evaluation and unit/integration tests; no production/tenant deployment indicated | Tracked evaluation captures: 2 files under `evaluation/it-books/p3b-p4/gateway-eval-v1/capture/it-books-eval/it-books-a2-v1/` (1,116 bytes each; hashes in §Residual artifacts). No runtime-layout capture files under workspace/home/tmp beyond these. Local `build-local-old/run-*-captures` bundles were removed during this follow-up (see §Adjacent local evaluation bundles) | Tracked captures: IT Books evaluation fixture text + generated output, not customer tenant data. Removed local bundles: synthetic `synthetic-ingestion` fixture data + expired local test JWTs | Tracked evaluation captures are immutable historical evidence; do not modify without evaluation governance. Local `build-local-old/` is now gitignored; no production capture claim |
| **Local Compose / local real demo** | Local developer | Yes by prior demo/acceptance runs | Compose overlays and `scripts/run-local-real-demo.sh` set no `LLM_EXTRACTION_CAPTURE_*` variables; defaults apply | No repository evidence of capture enablement; capture path is not mounted in Compose | No `quarantine-*.jsonl` / `parse-failure-*.json` found under known demo data roots | Local demo/synthetic fixture data; no confirmed capture artifacts | Clean for configuration; ephemeral container paths are not persistent. Recheck if future demo config enables capture |
| **GitHub Actions CI — repository-managed workflows** | Platform CI / `@andreminin` | Yes (test/build/demo jobs) | No workflow or CI script sets `LLM_EXTRACTION_CAPTURE_*`; defaults apply; all workflows use `ubuntu-latest` | No CI config path enables capture; tests use explicit `@TempDir` capture stores; repo runner API `total_count=0`; no self-hosted workflow history | Ephemeral GitHub-hosted runner paths not persisted; no capture artifacts uploaded; 50-run/145-job sample all `GitHub Actions`/`ubuntu-latest` | Synthetic/unit-test fixtures | Clean for repository-managed CI; **organization-level runners/runner groups remain E-04b UNKNOWN — ACCESS / EVIDENCE GAP** pending org-admin inventory confirmation |
| **Repository-tracked evaluation evidence** | Evaluation owner (`andreminin` / IT Books evidence) | Yes, `gateway-eval-v1` evaluation | Explicit evaluation capture output, not a deployed environment | Documented in `docs/implementation/it-books/prompt-response-error-analysis.md`; only parse-failure/quarantine interactions are captured | `evaluation/it-books/p3b-p4/gateway-eval-v1/capture/it-books-eval/it-books-a2-v1/parse-failure-ac572ef5-0332-42f7-9500-fe2408d8c362.json` and `parse-failure-dfa0246e-460b-4303-a898-5739c7301e01.json` (tracked; 2,232 bytes total) | Evaluation fixture text + generated model output; not tenant data | Retained as immutable evaluation evidence; repository access applies; covered by historical evidence policy rather than runtime capture retention |
| **Local evaluation run bundles (removed)** | Local developer | Yes, synthetic ingestion runs v4/v5/v6a/v6a2/v6a3 | Not a runtime capture environment; files were local API/run evidence bundles | Created by local evaluation/demo runs; removed 2026-12-19 after metadata/token evidence was recorded | Removed `build-local-old/run-v4-captures` (13 files), `run-v5-captures` (10), `run-v6a-captures` (14), `run-v6a2-captures` (18), `run-v6a3-captures` (16): 71 files, 481,426 bytes total. Both `token.txt` files were expired HS256 JWTs (claims recorded in §Local bundle cleanup, no raw tokens copied) | Synthetic fixture data + generated run output + expired local test credentials | Removed; `/build-local-old/` added to `.gitignore`; never production capture. Tracked evaluation captures untouched |
| **Homelab Kubernetes research prototype / local-real-demo PoC** | `andreminin` / homelab cluster admin | Yes historically (demo); all `synanton` and `gpu-plane` workloads currently scaled to 0 | All Deployment/ReplicaSet/StatefulSet/DaemonSet/Job/CronJob templates inspected: no `LLM_EXTRACTION_CAPTURE_*`, capture/query env, args, ConfigMap key, or Secret key; effective default disabled | Retained `synflux` revisions 80,82–88,90–92 (2026-11-16–24) and `extraction-gateway` revisions 1–6 have no capture config; current rev92 image built 2026-11-24, pre-#1109; older cached synflux builds pre-date capture code (2026-11-18). Earlier `synflux` revisions 1–79 and missing 81/89 not retained; no API audit logging configured | Mapped persistent storage searched (Longhorn `synflux-content-cache`, legacy `content-cache`, NFS `slice-fixtures`, local-ssd MinIO/Postgres/synquest/models, Cassandra quarantine tables): **no** `quarantine-*.jsonl`/`parse-failure-*.json` files. `synflux-content-cache` readable replica: 303 files/25,204,832 bytes, no capture names; node2 replica unreadable (bitmap error); longhorn volume detached/robustness unknown. Legacy `content-cache`: 439 files/747,304,231 bytes, no capture names. Cassandra `quarantine_*` tables are structured store, minimal/empty Data.db (not filesystem capture) | Demo/PoC `local-real-demo`; cache contents are demo/eval/synthetic artifacts. Structured Cassandra quarantine table logical classification/row counts not queried (workloads scaled 0); no diagnostic capture artifacts found | **Readable evidence: no diagnostic capture capability/artifacts found; matrix outcome UNKNOWN — ACCESS / EVIDENCE GAP** due to research-prototype limitations recorded here. Access gaps: Longhorn replica/node2 unreadable + pruned revisions/no API audit logs; existing structured quarantine tables remain under governed retention/compliance controls (#845/#830). Keep capture disabled |
| **Staging / pre-production (existence confirmation pending)** | `@andreminin` (project/inventory owner) | Not applicable by research deployment model | No staging/pre-production deployment model in repository (`deployments/` has Docker/homelab/CI/bench/observability only) | **NOT-APPLICABLE** subject to confirmation that no such environment exists | No artifacts in an absent environment; if discovered, becomes unknown/potentially tenant-bearing and requires inspection | Not applicable to absent deployment; any discovered environment is potentially tenant-bearing | **NOT-APPLICABLE (subject to confirmation);** confirm no environment exists or convert to **UNKNOWN — ACCESS / EVIDENCE GAP** and inspect |
| **Shared DEV (existence unverified)** | `@andreminin` (inventory owner; operator unconfirmed) | Unknown | No repository deployment definition identified; existence must not be assumed | **Unknown if it exists** | Unknown; no evidence collected | Unknown if it exists — treat as potentially tenant-bearing | **UNKNOWN — ACCESS / EVIDENCE GAP** (existence/owner unverified). Confirm whether it exists; if none record authoritative absent result; if present inspect config/history/storage/artifacts |
| **Remote capture directories / external storage (existence unverified)** | `@andreminin` (inventory owner; storage owner unconfirmed) | Unknown | No remote locations identified beyond homelab mapped storage; existence must not be assumed | **Unknown if any exist** | Unknown; no remote locations/owners/access identified | Unknown if any exist — treat as potentially tenant-bearing | **UNKNOWN — ACCESS / EVIDENCE GAP** (existence/owner unverified). Confirm whether any exist; if none record authoritative absent result; if present inventory/classify/disposition or risk-acceptance |
| **Other developer machines / analyst sandboxes** | Multiple / unknown; `@andreminin` collecting attestations | Unknown; class is research/development | Current M70Q checked only; no attestations | **Unknown** | **Unknown** | Potentially tenant-bearing until proven otherwise | **UNKNOWN — ACCESS / EVIDENCE GAP / active investigation:** collect per-machine confirmation with config/storage locations and residual disposition |

## Residual artifact detail

### Tracked evaluation captures (known, non-tenant evaluation fixture)

- Path: `evaluation/it-books/p3b-p4/gateway-eval-v1/capture/it-books-eval/it-books-a2-v1/`
- Files: 2 `parse-failure-*.json` files, 1,116 bytes each, tracked in git.
- SHA-256:
  - `0e82ea95eff6165acbb26db13f55953a92ade8e4fe1daebda846740b316810e8`
  - `4a7c3d83080fa3225a6226e083b7dcbe80817a3397ec964a446d38ebfc662aed`
- Provenance: documented as IT Books evaluation fixture captures; no tenant data. Disposition:
  retain as immutable evaluation artifact; access governed by repository permissions.

### Adjacent local evaluation bundles (removed 2026-12-19)

- Removed paths: `build-local-old/run-{v4,v5,v6a,v6a2,v6a3}-captures/`.
- Totals before removal: 71 files / 481,426 bytes; all metadata identified source
  `synthetic-distributed-systems-primer-v1` under tenant `synthetic-ingestion`:

| Bundle | Files | Bytes | `submit.json` run_id | `token.txt` |
|---|---:|---:|---|---|
| `run-v4-captures` | 13 | 50,128 | `c6ea62f8-468d-3cf6-b185-3fb7b322ffc9` | absent |
| `run-v5-captures` | 10 | 33,062 | `3d2cb525-0fcf-33ae-8515-4f034e4d26a4` | absent |
| `run-v6a-captures` | 14 | 71,120 | `f2a910fc-3b64-3dae-94f0-33e51e942d9a` | absent |
| `run-v6a2-captures` | 18 | 71,480 | `1fdb0b91-8a5f-3780-b63f-6eab60833211` | 184-byte HS256 JWT; `sub=run-v6a2`; `exp=2026-11-28T18:17:31Z` (expired); mtime `2026-11-28T17:17:31Z` |
| `run-v6a3-captures` | 16 | 255,636 | `3e70ac62-78c8-399e-af64-ade073a87a56` | 184-byte HS256 JWT; `sub=run-v6a3`; `exp=2026-11-28T19:19:36Z` (expired); mtime `2026-11-28T18:19:36Z` |

- Both token files were expired local HS256 JWTs with `exp`, `sub`, and `tenant_id` claims; raw token
  values were not copied or logged. They were synthetic run-scoped test tokens expired since
  2026-11-28, so rotation was not required; the files were removed with their bundles.
- Added `/build-local-old/` to `.gitignore` so new local evaluation runs/captures/credentials do not
  become untracked commit candidates. The two tracked IT Books captures were not touched and their
  hashes remain unchanged.

## Homelab Kubernetes discovery (2026-12-19)

Read-only inspection of the homelab cluster; no workloads were started, restarted, modified, or
deleted, and no Secret values were read or printed.

### Cluster identity

| Field | Evidence |
|---|---|
| Context | `kubernetes-admin@kubernetes` |
| Cluster | 4 nodes, Kubernetes `v1.37.0` (containerd runtime) |
| Nodes | `node0` `192.168.10.30` control-plane; `node1` `192.168.10.31`; `node2` `192.168.10.32`; `node3` `192.168.10.33`; all `Ready` |
| Inspection date | 2026-12-19 UTC |

### Workload scope

- `synanton` namespace (`synanton.io/profile=local-real-demo`), inspected Deployments:
  `extraction-gateway`, `minio`, `platform`, `prometheus`, `relix`, `security`, `synflux`,
  `synquest`, `syntology`, `ui`; StatefulSets: `cassandra`, `neo4j`, `postgres`; Job:
  `minio-init` (Complete). **All Deployments/StatefulSets are scaled to 0; no `synanton` Pods are
  running.** No extraction DaemonSet/CronJob exists.
- `gpu-plane` namespace: Deployments `envoy`, `gpu-gateway`, `postgres`, `tei-embedding`,
  `tei-embedding-small`, `vllm-extraction`, `vllm-reranker`, `vllm-synthesis`; all scaled to 0;
  no Pods. `vllm-extraction` mounts only the read-only model hostPath.
- `synanton-gate1` and `ontony-training` namespaces exist but contain no workloads/Pods/PVCs
  (only their namespace ConfigMap and registry pull Secret).
- `freelingo`/`speech` are unrelated applications; cluster-system namespaces (`kube-system`,
  `longhorn-system`, `calico-system`, `tigera-operator`) are platform infrastructure. All
  namespaces were still included in cluster-wide ConfigMap/Secret key scans.

### Current capture configuration

- Every current Deployment, ReplicaSet, StatefulSet, DaemonSet, Job, and CronJob template was
  inspected for environment names matching `LLM_EXTRACTION_CAPTURE_*`,
  `CAPTURE|QUARANTINE|DIAGNOSTIC`, command/args references, and ConfigMap/Secret references.
  **No workload sets any capture variable, argument, or reference.**
- `synflux` current template (revision 92) sets extraction/cache/model settings but no
  `LLM_EXTRACTION_CAPTURE_*`; it mounts `synflux-content-cache` at `/content-cache` and an
  `emptyDir` at `/fixtures`. `extraction-gateway` (revision 6) sets only DB/gRPC settings and has no
  capture config or persistent volume.
- `tenant-demo-config` (7 keys) and `synflux-config` (12 keys) contain no capture-related keys;
  all cluster ConfigMap keys and Secret key names were scanned with no capture/quarantine/
  diagnostic matches (Secret values were never read).
- The four canonical environment variables (`LLM_EXTRACTION_CAPTURE_ENABLED`, `_DIR`, `_ENV`,
  `_DATA_CLASSIFICATION`) are **not set**; effective application default from `application.yml`
  is `capture-enabled=false`, blank capture directory/environment/classification. This is
  classified as **not set, effective default disabled**, not as explicitly disabled by env.

### Historical configuration and application versions

| Deployment | Revisions/dates inspected | Images / notes | Capture configuration |
|---|---|---|---|
| `synanton/synflux` | Current revision 92 plus retained old ReplicaSets revisions 80, 82–88, 90–92; created 2026-11-16 to 2026-11-24; earlier revisions 1–79 and missing 81/89 not retained (`revisionHistoryLimit=10`) | Current rev92: `local-registry:5000/synanton/synflux@sha256:35ac...f2019` (built 2026-11-24T18:45:20Z; containerd cache creation 18:46:33Z). Older retained digests `5d290...` (rev80), `9eb52...` (rev82/83), `96bc...` (rev84/85), `bd4c...` (rev86/87), `06dd...` (rev88), `901a...` (rev90/91) | **No capture env/args/volume** in any retained template; mounts only `synflux-content-cache` PV (`/content-cache`) and `emptyDir` `/fixtures` |
| `synanton/extraction-gateway` | Revisions 1–6, created 2026-10-19T10:08Z to 2026-11-11T16:20Z; all retained | `slice-20261019` (rev1/2), `slice-20261020` (rev3), `slice-20261021c1` (rev4), `@sha256:1f79...` (rev5), `local-real-demo` (rev6) | No capture config or capture storage |
| `gpu-plane/vllm-extraction` | Retained revisions 2–3, 2026-11-08/11-17; workload scaled 0 | `local-registry:5000/vllm-openai:v0.29.0`; read-only model hostPath | No capture config; model serving only |
| Other `synanton`/`gpu-plane` workloads | All current and retained ReplicaSet templates scanned | Existing RBAC/app/DB images | No capture env/args/volumes in any template |

- Image cache on node1 (`ctr -n k8s.io images inspect ...`): all older cached synflux builds were
  created 2026-11-15 through 2026-11-17; current rev92 was created 2026-11-24. Repository capture
  code dates are `b49ae3d3` (2026-11-18T06:29Z), `e7fda1c4` (2026-11-22), `dd83949c`
  (2026-11-23), and #1109 gate `9f92bddf` (2026-12-19). Thus older retained/cached builds pre-date
  capture code; only rev92 post-dates initial capture code and pre-dates #1109, but has no capture
  configuration and defaults disabled.
- No Helm release exists for synanton workloads (`helm list -A` shows only unrelated `longhorn`
  and `nfs-cold`); no Argo CD/Flux CRDs; no synanton GitOps records. The `synflux` Deployment's
  `last-applied-configuration` annotation has no capture settings, but shows imperative drift
  (image/env differ from applied config), so retained ReplicaSet templates were inspected
  individually rather than relying on the annotation.
- **Historical evidence limitation:** kube-apiserver has no audit policy/file flags configured,
  no historical Events remain, and revisions 1–79/81/89 of `synflux` are not retained. The
  repository/image-build timeline shows no capture code before 2026-11-18 and no capture config in
  any retained revision, but absence of API audit logs means out-of-band historical configuration
  before the retained window cannot be independently proven. Owner: homelab cluster admin.

### Capture storage mapping and residual search

| Storage | PV / source | Workload mapping | Observed state and search result | Classification / disposition |
|---|---|---|---|---|
| `synanton/synflux-content-cache` | `pvc-9eb79811-dbf7-472c-a80a-eced8baaa90e`, Longhorn CSI RWX 5Gi | `synflux` `/content-cache`; init container only chowns it; no capture mount/env | Longhorn volume `detached`, robustness `unknown`. Node1 replica `...aa2eaf4e`: snapshot `49264934...` 177M + head 4K delta; read-only `debugfs` (snapshot and snapshot+head merge) lists **303 files / 25,204,832 bytes**, root `blobs/by-digest/artifacts/retention/refs`, **no `quarantine-*`, `parse-failure-*`, `capture-*`, or diagnostic names**. Node2 replica `...157cbecf`: head 168K ext4 bitmap checksum error; parent snapshot is non-ext4 data; not independently readable | Existing content-cache artifacts (demo/eval/synthetic); no diagnostic capture evidence. Storage access gap recorded for node2 replica; check/repair Longhorn volume only if full replica-level proof required; keep capture disabled |
| `synanton/content-cache` (legacy) | `pvc-5c2f7b33-3a8f-4d0a-930c-b856cd0189f5`, Longhorn CSI RWX 5Gi | **Not referenced by any retained workload template** | Longhorn `detached`; replicas node2 `...f705c99a` and node3 `...13ab014c` both ext4; `debugfs` lists **439 files / 747,304,231 bytes**, root `blobs/by-digest/artifacts/retention/refs`; **no capture/quarantine/parse-failure names** | Existing content-cache data (demo/eval/synthetic); no diagnostic capture evidence. Legacy/unmounted volume lifecycle owned by homelab storage owner |
| `synanton/slice-fixtures` | Static NFS PV `slice-fixtures` 10Gi Retain, server `192.168.10.31` path `/mnt/WD6000/nfs_share/synanton-slice` | Not referenced by retained pod templates currently | NFS directory contains only `race-1792411116` fixture docs/submits; no `quarantine-*.jsonl`/`parse-failure-*.json` | Synthetic fixture data; no capture artifacts |
| Cassandra local PVs (`cassandra-data-node1/2/3`) | Local-ssd `/mnt/local-fast/cassandra-{0,1,2}` on nodes 1/2/3 | `cassandra` StatefulSet | Contains structured `ingestion_cache/quarantine_*` table directories (not filesystem capture files): `quarantine_records` has 0 files; `quarantine_audit` 8 files/6,136 B (`Data.db` 543 B); `quarantine_current_generation` 8 files/5,423 B (`Data.db` 140 B; node1/3 also dropped snapshot 2 files/1,139 B); `quarantine_generations` 8 files/6,942 B (`Data.db` 590 B); latest mtimes 2026-11-24T21:59Z. No `quarantine-*.jsonl`/`parse-failure-*.json` files | Structured quarantine store, minimal/empty-looking `Data.db`; logical row/tenant classification not queried because StatefulSet is scaled to 0. Disposition: retain under governed quarantine retention/compliance controls (#845/#830); do not confuse with diagnostic capture files |
| Local-ssd MinIO / Postgres / synquest / models | `minio-data-node1`, `postgres-data-node1`, `synquest-index-node1`, models hostPaths | `minio` `/data`, `postgres` DB, `synquest` `/var/lib/synquest`, `vllm-extraction` read-only model | Mapped directories searched as root via node instance-manager for exact capture filenames: **none found**; no capture path/env mounted | Source/document/index/model storage; not diagnostic capture. No action beyond normal data governance |
| Other Longhorn PVs (neo4j, syntology, synquest index, postgres, prometheus, freelingo, speech) | Longhorn CSI volumes | Non-capture workloads | Not mounted by `synflux` at a capture path; no capture env exists. No capture location identified | Outside diagnostic-capture storage scope; regular tenant/app retention applies |

### Homelab access gaps / follow-up

- `synflux-content-cache` is detached with robustness `unknown`; its node1 readable replica/snapshot
  has no capture files, but node2 replica is not independently readable (bitmap checksum error) and
  nominal replica count is 3 while two replica directories were found. If the volume owner requires
  replica-level proof beyond the readable current snapshot, repair/recover the Longhorn volume.
- Earlier `synflux` revisions (1–79 and missing 81/89) are pruned, and the API server has no audit
  log; historical out-of-band configuration before the retained window cannot be audited. No
  capture evidence exists in retained templates, image-build timeline, mapped storage, structured
  tables, or configured paths.
- Homelab status for #830: **inspected; no diagnostic capture capability or residual capture
  artifacts found in the readable evidence**, with the two access gaps above explicitly recorded.
  This does not clear staging/pre-production, shared DEV, other developer machines, or remote
  capture directories, and it does not authorize enabling capture.

## Historical configuration finding

In current and historical repository-controlled configuration, no Compose file, k8s manifest,
workflow, or demo script sets `LLM_EXTRACTION_CAPTURE_ENABLED=true` or supplies a capture directory.
The capture path was used by explicit local evaluation tooling/tests (`GpuSemanticEvaluation` and
capture-store tests). Earlier code allowed capture when enabled + path were set outside production;
that was narrowed by PR #1109 (`35a813de`) to **isolated development + synthetic-only** policy,
with all other/unknown scopes failing closed. The homelab pass found no capture configuration or
residual capture files in accessible evidence, while explicitly recording pruned-revision/no-audit
and Longhorn replica-access limitations. This inventory does not establish that staging, shared
DEV, developer machines, undocumented environments, or remote capture directories never enabled
the older gate.

## Priority decision

**Decision: Branch 1 (conservative active governance investigation) until remaining unknown
environments and deployment history are verified.** No confirmed tenant-data capture was found in
inspected repository/current-workstation/CI/local-demo scopes. Homelab inspection found no
diagnostic capture capability/config in current or retained historical templates, no diagnostic
capture files in mapped persistent storage, and only minimal/empty-looking structured quarantine
tables; the Longhorn node2 replica readability and pre-retained-window audit-log gaps are recorded
above. However, staging/pre-production, shared DEV, other developer machines, and remote capture
directories remain unknown, and unknown environments/data classifications must remain treated as
potentially tenant-bearing. Keep the #1109 structural gate enforced and do not enable capture in
any new scope while inventory continues.

## Unknowns requiring investigation / next actions

- [x] Inspect homelab Kubernetes workload scope, current/retained capture configuration, deployment
      history, storage mappings, and mapped residual-artifact locations (2026-12-19; limitations
      recorded above).
- [ ] Enumerate and inspect staging/pre-production, shared DEV, other developer machines/analyst
      sandboxes, and remote capture directories; record operator/access path and status.
- [ ] Verify live/historical capture variables, references, and residual artifact locations in
      every remaining environment; record enabled/disabled/not-set-default/unknown per scope.
- [ ] Confirm ownership/access for remaining remote capture storage; assign ops-access contributors
      where access is missing.
- [x] Confirm tracked evaluation captures remain under immutable evaluation-evidence custody and
      are excluded from runtime capture cleanup; verified unchanged.
- [x] Inspect local test token files (expired HS256 JWTs, no live credential), remove the 71 local
      synthetic bundle files, and add `/build-local-old/` to `.gitignore`.
- [ ] If the homelab storage owner requires replica-level proof, repair/recover the degraded
      Longhorn `synflux-content-cache` replica (no capture evidence found on readable data).
- [ ] Re-run this inventory quarterly and after any new environment or extraction deployment; update
      #830 with the decision and residual-data disposition.

## Acceptance status for #830

This document records the completed first homelab discovery plus remaining unknowns. It does
**not** mark #830’s inventory acceptance complete: staging/shared-DEV/other-machine/remote
environments remain to be verified, and the homelab historical-log/Longhorn-replica access gaps are
recorded. KMS, durable audit, and retention-exception implementation remain blocked on completing
that scope.
