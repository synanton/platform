---
title: "Research Environment Capture Governance Inventory Matrix"
status: "in-progress"
owner: "andreminin"
issue: "#830"
last_reviewed: "2026-12-20"
---

# Research Environment Capture Governance Inventory Matrix

**Canonical inventory matrix for #830.** This matrix is the single environment/ownership view for
diagnostic capture (`LLM_EXTRACTION_CAPTURE_*`, `quarantine-*.jsonl`, `parse-failure-*.json`, and
equivalent historical artifacts). It does not replace the detailed evidence in
[capture-inventory-2026-12-19.md](./capture-inventory-2026-12-19.md); it records the ownership,
evidence status, access gaps, and exit criteria for every known scope.

## Research context and data-governance scope

- Synanton is a **research project**. The homelab Kubernetes cluster is a **research prototyping
  environment**, not production infrastructure. This matrix is a research-environment diagnostic
  capture inventory; it does not imply that Synanton has a production deployment, production
  operations, or a staging-to-production release pipeline.
- Research infrastructure can still process real tenant data or otherwise sensitive artifacts. The
  governing distinction is **synthetic/research data versus real tenant or sensitive data**, not
  production versus non-production.
- Staging/pre-production is `NOT-APPLICABLE` unless such an environment is confirmed to exist.
  Shared DEV and remote capture locations require existence confirmation rather than assumption.
- Governance requirements remain in force for research environments handling real tenant/sensitive
  data; controls should be proportionate to the actual data and research scope. The #1109
  fail-closed gate remains unchanged.

**Owner convention:** the `Owner` column is the accountable operator/evidence owner. Where the
environment operator is not yet identified, `@andreminin` is explicitly accountable for identifying
the operator and obtaining evidence; that is not a clean result. `Reviewer` records the current
reviewer; `TBD` means no reviewer has accepted the row.

**Unknown is not clean.** A scope with no evidence, inaccessible storage, or unknown historical
configuration is `UNKNOWN — ACCESS / EVIDENCE GAP` and treated as potentially tenant-bearing until the defined
scope is verified (`VERIFIED-NO-CAPTURE`), capture artifacts are located and disposition is
documented, or the environment is confirmed absent/outside scope (`NOT-APPLICABLE` with reason).
An unresolved scope remains unknown with an owner, remediation action, and risk-acceptance decision
where applicable.

## Status legend

| Status | Meaning |
|---|---|
| **VERIFIED-NO-CAPTURE** | Evidence supports absence of capture capability or residual capture artifacts within the defined runtime scope. |
| **UNKNOWN — ACCESS / EVIDENCE GAP** | Scope cannot yet be verified: existence unverified, storage/host inaccessible, or historical evidence missing. Treated as potentially tenant-bearing; no cleanup/clean determination may be recorded. |
| **NOT-APPLICABLE** | The environment does not exist or is outside the project's architecture/deployment model, with the reason documented. Subject to confirmation where noted; if discovered, convert to `UNKNOWN — ACCESS / EVIDENCE GAP` and inspect. |

## Matrix

| ID | Environment / scope | Environment class | Owner | Reviewer | Evidence source and inspection date | Access limitations | Capture status (current / historical) | Data classification | Artifact disposition | Status and exit criterion |
|---|---|---|---|---|---|---|---|---|---|---|
| **E-01** | Current developer workstation (`M70Q`) | Research / development | `@andreminin` | `@andreminin` (self-check) | `capture-inventory-2026-12-19.md` local env/config/filesystem/hash checks, 2026-12-19 | Only this user's workstation/workspace/home/tmp checked; no other OS users or remote machines | No `LLM_EXTRACTION_CAPTURE_*` in shell; application default disabled. Historical local evaluation/unit-test capture only; 2 tracked IT Books parse-failure captures | Evaluation fixture/generated text (non-tenant); local synthetic fixture data | Tracked evaluation captures immutable and unchanged; 71 local synthetic bundle files removed; 2 expired HS256 test JWTs assessed and removed; no pending capture cleanup | **VERIFIED-NO-CAPTURE** (no runtime/tenant capture); tracked evaluation captures remain immutable non-tenant evaluation evidence, not runtime capture. Exit met for this scope; re-inventory quarterly and on new extraction deployment |
| **E-02** | Local Compose / local real demo / local integration tests | Isolated research / development | `@andreminin` | `@andreminin` (self-check) | Repository Compose/script grep and known local data-root search in inventory, 2026-12-19 | Only current local configuration/data roots checked; historical container writable layers not forensically searched | No Compose/demo script sets `LLM_EXTRACTION_CAPTURE_*`; no capture path mounted; no residual capture files found | Local demo/synthetic fixture data | No capture artifacts found; no capture cleanup required | **VERIFIED-NO-CAPTURE** (current local configuration). Exit met; recheck if Compose/demo config changes |
| **E-03** | GitHub Actions CI — repository-managed workflows, build/test lanes, ephemeral integration tests | Research CI | Platform CI / `@andreminin` | `@andreminin` (self-check) | `.github/workflows` scan for capture variables, `runs-on` and `self-hosted`; all workflows use `ubuntu-latest`; no self-hosted references; inventory 2026-12-19 | Repository-managed workflows only; external/org-managed runners are tracked in E-04b, and historical runner state is not retained | No workflow/script sets capture variables; tests use temporary capture stores; no persisted CI capture artifacts | Synthetic/unit-test fixtures | No persisted artifacts; no cleanup required | **VERIFIED-NO-CAPTURE** (repository-managed CI). Exit met for E-03; separate E-04a/E-04b scope applies to runner infrastructure |
| **E-04a** | Repository-scoped self-hosted runners / repository-managed GitHub Actions workflows | Research CI (repository-scoped runners/workflows) | Platform CI / `@andreminin` | `@andreminin` (self-check) | `gh api repos/synanton/platform/actions/runners` → `{"total_count":0,"runners":[]}`; `.github/workflows` and full workflow Git history use only `ubuntu-latest`, zero `self-hosted` references; 50 recent workflow runs / 145 jobs all `runner_group_name=GitHub Actions`, `labels=ubuntu-latest`; no Jenkins/GitLab/CircleCI/Buildkite/Azure CI definitions; no homelab runner namespaces/workloads; 2026-12-19 | Repository API scope only; org-managed runner registry/runner groups tracked in E-04b; historical job metadata sampled (50 runs), not exhaustive | No repository-scoped self-hosted runner or workflow capture configuration; CI capture only temporary test stores; no persisted artifacts | Synthetic/unit-test fixtures; non-tenant | No persisted artifacts; no cleanup required | **VERIFIED-NO-CAPTURE** (repository-scoped self-hosted runners and workflows). Exit met for E-04a; recheck on new workflow/runner label or `self-hosted` introduction |
| **E-04b** | Organization-managed GitHub Actions runners/runner groups and any external org-managed CI environments | Unknown until verified | `@andreminin` (GitHub org admin; co-admin `@lucentrix`) | `TBD` (org-admin confirmation/read access required; none recorded) | 2026-12-20: current CLI token scopes `gist`, `read:org`, `repo`, `workflow`; `gh api user/memberships/orgs/synanton` → `active/admin`; org admins `andreminin`, `lucentrix`; `gh api orgs/synanton/actions/runners`, `/actions/runner-groups`, `/actions/permissions`, `/actions/permissions/repositories`, `/actions/permissions/workflow` → **HTTP 403** (`X-Accepted-Oauth-Scopes: admin:org`; runners/actions-policies permission required); `synanton/.github` tree has no `.github/workflows`; accessible org repo workflow scan: 21 repos listed, 15 with workflows, 45 `runs-on` values all `ubuntu-latest`, zero `LLM_EXTRACTION_CAPTURE_*` references; no admin attestation recorded | Cannot retrieve org runner/runner-group registry, assignments, org Actions policy, org-level/required workflows, or historical runner/audit evidence; current repo workflow scan covers only reachable `.github/workflows` files and does not prove org-managed runners/CI absent; no narrow runners read token or `admin:org` authorization supplied; no risk acceptance recorded | **Current:** accessible repo workflows use `ubuntu-latest` with no capture references; org-managed runner/workflow current state **UNKNOWN**. **Historical:** org runner/assignment/audit history **UNKNOWN** (not accessible) | **UNKNOWN — treat as potentially tenant-bearing** | **UNKNOWN** — no clean determination or cleanup decision | **UNKNOWN — ACCESS / EVIDENCE GAP.** Exit: org admin `@andreminin`/`@lucentrix` confirms GitHub Organization Settings → Actions → Runners/Runner groups and org CI/required workflows, or authorizes `admin:org`/fine-grained runners+actions-policy read and records authoritative `gh api orgs/synanton/actions/runners`, `/runner-groups`, `/permissions`, `/permissions/workflow` output; if runners/groups/policies exist, identify owner/host/workspace/storage, inspect current/historical capture config and artifacts, classify/disposition; if none, record authoritative empty result with reviewer/date; otherwise explicit risk-acceptance decision |
| **E-05** | Homelab Kubernetes cluster (`synanton`, `gpu-plane`; empty `synanton-gate1`/`ontony-training`; local-real-demo PoC) | Research prototyping | `@andreminin` / homelab cluster admin | `@andreminin` (self-check) | Cluster/workload/template/configmap/secret-key scans, rollout history, node1 image-cache inspection, PV/storage mapping, root mapped-path search and read-only Longhorn `debugfs` scan, 2026-12-19 | Longhorn `synflux-content-cache` detached/robustness unknown; node2 replica bitmap error/unreadable; earlier `synflux` revisions 1–79/81/89 pruned; no API audit logging; Cassandra quarantine tables not logically queried (StatefulSet scaled 0). These are research-prototype evidence limitations for assessing whether historical tenant-bearing artifacts could remain, not automatically production-security findings | Current env unset/default disabled; retained `synflux` revisions 80,82–88,90–92 and `extraction-gateway` 1–6 have no capture config; mapped storage has no `quarantine-*.jsonl`/`parse-failure-*.json`; no diagnostic capture names in readable Longhorn caches; historical pre-retained revisions not auditable | Readable caches demo/eval/synthetic; structured Cassandra quarantine data separately governed (minimal/empty-looking `Data.db`); historical unverified window conservatively treated potentially tenant-bearing | No diagnostic capture artifacts found; no diagnostic capture cleanup required. Existing structured `quarantine_*` tables remain under #845/#830 controls; legacy `content-cache` lifecycle owned by storage owner; tracked eval evidence untouched | **UNKNOWN — ACCESS / EVIDENCE GAP** (no diagnostic capture evidence in readable evidence; research-prototyping limitations recorded). Exit: cluster/storage owner records either (a) repair/read-only verification of the degraded Longhorn replica if the historical tenant-bearing artifact question requires full replica-level proof, or (b) explicit risk acceptance for the unreadable replica and historical audit gap proportionate to research scope; structured quarantine evidence remains under #845/#830. No production remediation is implied |
| **E-06** | Repository-tracked evaluation evidence store (`evaluation/it-books/.../gateway-eval-v1/capture/...`) | Research evaluation evidence (non-runtime store) | Evaluation owner `@andreminin` | `@andreminin` (self-check) | `git ls-files` and `sha256sum` verification in inventory, 2026-12-19 | Repository access restricted; immutable evaluation evidence not runtime storage | Explicit historical evaluation captures: 2 parse-failure files, 1,116 bytes each | Evaluation fixture text + generated output; non-tenant | Retain immutably; do not edit/delete; hashes `0e82ea95...` and `4a7c3d83...` unchanged | **NOT-APPLICABLE** (non-runtime evaluation evidence store; retained immutable non-tenant evaluation artifact is documented in artifact disposition, not a runtime capture environment). Exit met for artifact custody; preserve immutably and exclude from runtime capture cleanup |
| **E-07** | Staging / pre-production environment (not part of research deployment model unless confirmed to exist) | NOT-APPLICABLE (subject to confirmation) | `@andreminin` (project/inventory owner) | `@andreminin` (project-scope declaration) | Project research-scope declaration and `deployments/` inventory (Docker, homelab, CI, bench/observability; no staging-to-production deployment model) and GitHub deployment records (`gh api repos/synanton/platform/environments` → `total_count: 0`; `deployments` → `[]`), 2026-12-19 | No production/staging environment or release pipeline is part of this research project; confirmation that no external staging/pre-production environment exists is pending. If discovered, convert this row to UNKNOWN and inspect | **NOT-APPLICABLE** by project model (no production/staging deployment); no capture state to assess unless an environment is discovered | Not applicable to an absent deployment; any discovered staging environment is UNKNOWN/potentially tenant-bearing until classified | No artifacts; no cleanup | **NOT-APPLICABLE (SUBJECT TO CONFIRMATION).** Exit: confirm no staging/pre-production environment exists (project owner/repo/deployment records); if one is discovered, convert to **UNKNOWN — ACCESS / EVIDENCE GAP** and complete current/historical config, storage, artifact search and disposition or risk acceptance |
| **E-08** | Shared DEV environment (existence unverified) | Unknown until verified | `@andreminin` (inventory owner; accountable for confirming existence/operator) | `TBD` | No evidence collected; existence must not be assumed, 2026-12-19 | Unknown existence, operator/access, workloads/overrides, persistent storage and residual locations | **UNKNOWN — ACCESS / EVIDENCE GAP** if it exists | **UNKNOWN — treat as potentially tenant-bearing if it exists** | **UNKNOWN** — no clean determination or cleanup decision | **UNKNOWN — ACCESS / EVIDENCE GAP** (existence/owner unverified). Exit: confirm whether shared DEV exists; if none, record authoritative absent result (NOT-APPLICABLE) with evidence; if exists, identify operator/access, inspect current/historical config/storage/artifacts, classify/disposition or record explicit risk acceptance |
| **E-09** | Other developer machines / analyst sandboxes (each machine/scope) | Research / development (individual scope inventory pending) | Each machine operator (no attestations yet); `@andreminin` accountable for collecting | `TBD` | Only M70Q (E-01) inspected; no attestations collected, 2026-12-19 | Unknown number of machines/sandboxes; local config/storage locations and user access unknown | **UNKNOWN** | **UNKNOWN — treat as potentially tenant-bearing** | **UNKNOWN** — no clean determination or cleanup decision | **UNKNOWN — ACCESS / EVIDENCE GAP.** Exit: collect per-machine owner attestation with capture status, config/storage locations and residual disposition; or explicitly record unresolved/risk acceptance |
| **E-10** | Remote capture directories / external storage (NFS, object stores, ad-hoc mount paths; existence unverified) | Unknown until verified | `@andreminin` (inventory owner; storage owner unconfirmed) | `TBD` | No remote locations identified beyond homelab mapped storage (E-05); existence must not be assumed, 2026-12-19 | Unknown whether any remote capture directories/external storage exist; unknown locations, owners, access scope and historical contents | **UNKNOWN — ACCESS / EVIDENCE GAP** if any exist | **UNKNOWN — treat as potentially tenant-bearing if any exist** | **UNKNOWN** — no clean determination or cleanup decision | **UNKNOWN — ACCESS / EVIDENCE GAP** (existence/owner unverified). Exit: confirm whether any remote capture directories/external storage exist; if none, record authoritative absent result with evidence; if any, inventory locations/owners/access, inspect/classify/disposition; inaccessible locations require explicit remediation owner/date or risk-acceptance decision |

## E-04 resolution log — 2026-12-19

The original E-04 unknown was narrowed into **E-04a** (repository-scoped runners/workflows) and
**E-04b** (organization-managed runners/groups and external org CI). Evidence collected:

- `gh api repos/synanton/platform/actions/runners` → `{"total_count": 0, "runners": []}`.
- All active workflows under `.github/workflows` use `runs-on: ubuntu-latest`; `self-hosted`
  occurrences = 0; full workflow Git history shows only `runs-on: ubuntu-latest`.
- Sample of 50 recent workflow runs / 145 jobs: every job had
  `runner_group_name=GitHub Actions`, `labels=ubuntu-latest`; no self-hosted runner groups observed.
- No Jenkinsfile, GitLab CI, CircleCI, Buildkite, Azure Pipelines or other external CI definitions
  found in the repository; no references in workflows/scripts/deployments/security docs.
- Homelab cluster has no runner-like namespaces/workloads (`actions-runner`, ARC, Jenkins, etc.).
- `gh api user/memberships/orgs/synanton` → `active/admin` for `andreminin`;
  `gh api orgs/synanton/members?role=admin` → `andreminin`, `lucentrix`.
- `gh api orgs/synanton/actions/runners` and `/actions/runner-groups` → **HTTP 403**: current CLI
  token scopes (`gist`, `read:org`, `repo`, `workflow`) lack `admin:org` or the runners
  fine-grained permission. Therefore org-level runner registration/assignment cannot be listed
  from this session and remains **E-04b UNKNOWN — ACCESS / EVIDENCE GAP**.

Next bounded action: an org admin (`@andreminin`/`@lucentrix`) confirms the Organization Settings →
Actions → Runners/runner groups inventory, or authorizes a narrow `admin:org`/runners read token and
records the authoritative API output. If empty, update E-04b to **VERIFIED-NO-CAPTURE** with
reviewer/date; if non-empty, inspect each runner/group owner, host, workspace/storage and capture
artifacts before classification/disposition.

## E-04b follow-up — 2026-12-20

A bounded follow-up attempted to resolve the organization-managed runner/CI gap; **it remains
UNKNOWN — ACCESS / EVIDENCE GAP** because no authoritative organization settings/API inventory or
administrator attestation could be obtained.

### Evidence collected (2026-12-20)

- `gh auth status` / `gh api user`: token scopes remain `gist`, `read:org`, `repo`, `workflow`;
  `X-Accepted-Oauth-Scopes` on the org Actions endpoints is `admin:org`.
- Organization role evidence: `gh api user/memberships/orgs/synanton` →
  `{"state":"active","role":"admin"}`; `gh api orgs/synanton/members?role=admin` →
  `andreminin`, `lucentrix` (accountable owners unchanged).
- Organization Actions APIs attempted:
  - `gh api orgs/synanton/actions/runners` → **HTTP 403** (`You must be an org admin or have the runners and runner groups fine-grained permission.`).
  - `gh api orgs/synanton/actions/runner-groups` → **HTTP 403** (same permission message).
  - `gh api orgs/synanton/actions/permissions`, `/actions/permissions/repositories`, and
    `/actions/permissions/workflow` → **HTTP 403** (`You must be an org admin or have the actions
    policies fine-grained permission.`).
  - `gh api orgs/synanton/actions/permissions/selected-repositories` → HTTP 404.
- Organization `.github` repository (`synanton/.github`) tree inspected via API: no
  `.github/workflows` directory or workflow files; contents are profile/resources only.
- Accessible org repository workflow scan: all 21 organization repositories enumerated; 15 had
  `.github/workflows/*.yml` files (35 workflow files / 45 `runs-on` entries); **all 45 use
  `ubuntu-latest`**; no `self-hosted` and no `LLM_EXTRACTION_CAPTURE_*` references were found in
  those workflow files. This is current workflow-definition evidence only; it does not verify
  org-managed runner groups, organization-level policies/required workflows, or historical jobs.
- No human administrator attestation of the Organization Settings → Actions runner/runner-group
  inventory was recorded in this session. No `admin:org` or fine-grained runners/actions-policies
  read token was supplied.

### Outcome and remaining action

- **Current capture status:** accessible repository workflow definitions show hosted
  `ubuntu-latest` only and no diagnostic-capture references; org-managed runner/workflow state
  remains **UNKNOWN**.
- **Historical capture status:** org runner registration/assignment history, organization policy
  history, and workflow-run/job history at org level remain **UNKNOWN** — no organization audit or
  runner/group API access.
- **Classification / disposition:** `UNKNOWN — treat as potentially tenant-bearing`; no clean
  determination or cleanup decision can be recorded.
- **Owner:** `@andreminin` (org admin) with co-admin `@lucentrix`. **Reviewer:** `TBD`.
- **Remaining action:** one of the org admins must either (a) confirm in GitHub Organization
  Settings → Actions → Runners / Runner groups (and organization Actions policies/required
  workflows) that no organization-managed runners, runner groups, or org CI policy exist, recording
  an explicit dated attestation as reviewer in this matrix, or (b) authorize a narrow read token
  with `admin:org` or fine-grained runners/actions-policies permission and record the resulting
  authoritative API outputs. If runners/groups exist, identify owner, host, workspace/storage,
  inspect current and historical capture configuration/artifacts, and classify/disposition them;
  if empty, update E-04b to **VERIFIED-NO-CAPTURE** with the authoritative evidence and reviewer/date.
  Until then E-04b stays **UNKNOWN — ACCESS / EVIDENCE GAP**, #830 remains open, and the #1109 gate
  is unchanged.

## Acceptance gate for #830

The inventory is **not complete** and downstream controls must not be designed/started until:

1. Every known or expected environment and storage location in this matrix has an owner, reviewer,
   evidence source/date, access limitations, data classification and artifact disposition.
2. Every unreadable, inaccessible or historically unlogged location has an explicit remediation
   action or risk-acceptance decision proportionate to the research context and potential
   tenant/sensitive data, with an owner and date.
3. Historical capture capability and residual artifacts are accounted for relative to synthetic/
   research data versus real tenant/sensitive data (verified absent, located/dispositioned, or
   explicitly unknown with owner/action).
4. Only then are encryption, durable read/export/replay/disposition audit, retention-exception
   decisions, and retention controls designed and implemented proportionately to the actual data
   and research scope. Do not import an enterprise production deployment/release model.

**Scope boundary:** this matrix governs diagnostic capture and potentially sensitive artifacts
across research environments. It does not imply that Synanton has a production deployment,
production operations, or a staging-to-production release pipeline. The #1109 structural gate
remains unchanged. This matrix does not authorize enabling capture in any unknown scope or in a
scope containing real tenant or sensitive data.

## Change-control / re-inventory

- Update this matrix and #830 on every new environment, extraction deployment, capture-related
  configuration change, or quarterly review.
- A row cannot move from **UNKNOWN — ACCESS / EVIDENCE GAP** to **VERIFIED-NO-CAPTURE** without
  evidence and reviewer record; an inaccessible row stays unknown until remediation or explicit
  risk acceptance is recorded.
- A **NOT-APPLICABLE** row requires recorded confirmation that the environment/class does not
  exist; if such an environment is discovered, convert it to **UNKNOWN — ACCESS / EVIDENCE GAP**
  and inspect.
- Owners may delegate evidence collection, but accountability remains with the named row owner and
  the #830 inventory owner (`@andreminin`).
