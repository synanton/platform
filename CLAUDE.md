# Synanton Platform — Development Guide

## Build & Test

```bash
./gradlew compileJava                    # compile before changes; stop if it fails
./gradlew test                           # run all tests
./gradlew :java:<module>:test            # run tests for a specific module
./gradlew :java:<module>:test --tests '*'  # run a single test class
./gradlew buildAll                       # full build (compile + test + package)
```

- Java 21, Spring Boot 3.x, Gradle with Kotlin DSL
- Pre-change safety: run `./gradlew compileJava` before applying changes; stop if it fails
- After changing `gradle/libs.versions.toml` (or any dependency), run with `--refresh-dependencies` — Gradle's configuration cache can otherwise serve a stale classpath and fail compilation with "cannot find symbol" for a dependency that resolves in `dependencies`. Add `--no-configuration-cache` when a compile/test discrepancy appears.

## Docker Base Images

- **Native dependencies require glibc.** Do not use `eclipse-temurin:*-jre-alpine`
  for a service with gRPC/Netty, `netty-tcnative`, epoll, JNI/JNA, or a native
  JDBC driver. Alpine uses musl libc; the native libraries are glibc-linked and
  fail at runtime with `UnsatisfiedLinkError`, `SIGSEGV`, or a missing epoll group.
- **Use `eclipse-temurin:21-jre-jammy`** for the affected gRPC services:
  `synflux`, `synquest`, `gateway`, and `extraction-gateway` (plus the externally
  built `gpu-gateway`). Alpine is allowed only for services with zero native
  dependencies.
- **When generating or reviewing a Dockerfile**, check the module's
  `build.gradle.kts` for `grpc-netty*`, `netty-tcnative`, JNI/JNA, or native JDBC.
  If any are present, the runtime base must be glibc-based; if the service set
  changes, update `scripts/ci/check-base-images.sh`.
- `./gradlew checkBaseImages` (also part of `buildAll`) is the enforcement gate.
  See [ADR-024](docs/architecture/decisions/adr-024-glibc-runtime-images.md).

## Docker Lifecycle Policy

Local Docker resources created for development or testing must not outlive the
operation that created them. This policy governs **labeled** resources created
under it; unlabeled resources are outside its scope and need human review.
"Docker-clean" under this policy means no labeled resources remain; unlabeled
resources may still be present.

### Scope and labels

- Every test/dev container, network, and volume MUST carry `ogce.dev=true` and
  an invocation-scoped `ogce.run` label.
- `ogce.run` MUST be constant across every resource created by one invocation
  and different between invocations (UUID, `$(date +%s)-$$`, or
  `$GITHUB_RUN_ID-$GITHUB_JOB`). It is an invocation label, not a per-resource
  identifier.
- Label resources so cleanup can target `label=ogce.run=$INVOCATION_ID` and
  recover the whole run, including partial failures.

### Mandatory patterns

1. **`docker run`:** use `--rm`, apply `ogce.dev=true`/`ogce.run`, and label and
   remove any auxiliary networks and volumes.
2. **Docker Compose:** set `restart: "no"` on every test/dev service, use a
   deterministic project name, label services and explicitly created
   networks/volumes, and run `docker compose -p <project> down -v` from
   teardown that executes on success and failure.
3. **Testcontainers:** keep Ryuk enabled on development machines and verify
   teardown. Do not rely on Ryuk after forced JVM termination: Testcontainers
   fixtures MUST also carry `ogce.dev=true`/`ogce.run` so the labeled sweep can
   recover leftovers if Ryuk fails or is disabled.
4. **Ports:** bind ephemeral/host-random ports (`--publish 127.0.0.1::5432` or an
   allocation registry keyed by `ogce.run`). Never publish a fixed well-known
   port from a fixture (for example `0.0.0.0:5432:5432`); this both collides with
   shared services and exposes test data. Port collisions are functional defects
   and a possible contributor to flaky CI (#836).

### Running leftovers and cleanup

- Every containerized fixture MUST enforce an outer timeout (JUnit `@Timeout`,
  pytest timeout, `timeout 600`, etc.) that stops the container even if the test
  body hangs. The timeout is the primary defense; the sweep is the backstop for
  exited resources.
- A running container left by a hung run may be removed manually only after
  confirming via `ogce.run` and the parent process tree that the test is no
  longer alive. Automated removal of running containers requires an explicit
  human-invoked force flag; never kill running containers by status filter.
- Automated cleanup targets only the run/project labels. Never use global
  `docker system prune`; never remove unlabeled resources automatically.
- Grace periods: pre-commit sweep = 0 minutes for labeled leftovers; CI
  post-test sweep = `ogce.run=$GITHUB_RUN_ID` with no grace (fail with names);
  daily developer sweep = `ogce.dev=true` older than 1 hour.
- Keep cleanup and verification separate: cleanup removes owned leftovers;
  CI verification reports and fails on remaining resources without deleting the
  evidence first.
- Audit existing resources before one-time cleanup. Present unlabeled resources
  for human review; do not infer that an unlabeled stopped container is an
  orphan, and never remove shared services/volumes without explicit verification.

### Required verification

- Teardown MUST run even when setup or tests fail.
- CI MUST fail with resource names/identifiers if resources belonging to the run
  remain after teardown.
- A synthetic leak test MUST demonstrate that the cleanup detects a deliberately
  leaked labeled resource.
- PRs adding or changing containerized test/dev fixtures MUST document their
  lifecycle policy and teardown behavior; use the PR template checklist.

## Git Hooks

Runtime-data guard is checked in: run once per clone
\`git config core.hooksPath .githooks\`. It rejects staged artifacts that
belong to containers, not source (.sst/.wal, .minio.sys/, data-cg/,
slice-* fixture roots) — \`git commit --no-verify\` is the deliberate escape.

## Running Services

```bash
# Full demo via Docker Compose
./scripts/run-demo.sh

# Individual service
./gradlew :java:<module>:bootRun
```

## Project Structure

- `java/<module>/` — Spring Boot services; see `settings.gradle.kts` for the active module list
- `java/synanton-mcp/` — MCP protocol bridge
- `java/shared/common/` — shared utilities (TenantContext, etc.)
- `docs/architecture/decisions/` — ADRs (see ADRs section below for shape)
- `docs/implementation/platform-api-plane/` — Platform API implementation plan and M0 gate (single source of truth for blocker status)
- `docs/api/` — API reference (error model, OpenAPI specs)
- `deployments/docker/` — Docker Compose files per service
- `scripts/` — run and benchmark scripts
- `tests/integration/` — integration test scripts

## Code Style

- Hexagonal architecture (`adapter/in/`, `adapter/out/`, `domain/`, `config/`) applies to the larger services (gateway, synapt, relix). Smaller modules like `synanton-mcp` use flat packages (`api/`, `tool/`, `filter/`) — match the module you're working in.
- Lombok `@RequiredArgsConstructor` for DI; `final` fields
- Max line length: 120 characters
- No single-char variable names
- JSON parsing: Jackson `ObjectMapper` only — never `indexOf`/`substring`/regex
- `@Nullable` (`org.jspecify.annotations.Nullable`) on nullable fields/parameters; skip protobuf fields and test code
- No `@Value("${key:DEFAULT}")` — put defaults in `application.yml`, inject resolved values only
- Method/member order: static → fields → constructors → methods (public → protected → package → private)
- Multi-line builder patterns over one-liners

## Synthetic fixture methodology

- For controlled synthetic benchmarks, prefer **reverse-generated fixtures**: define the expected semantic result first, then distribute it into a document and render the source (Markdown first where practical). Keep the semantic specification/gold projector outside the runtime inference path; extraction and downstream stages receive only the rendered source and ordinary request context.
- Derive expected evidence coordinates from the rendered source, not from intended offsets in the semantic specification. Record generator version/seed and keep source, gold, ontology, configuration, and run artifacts independently versioned and immutable.
- Include negative cases (ambiguous, unresolved, contradictory, missing, and unsupported facts), and preserve the distinction between extraction correctness and downstream resolution/acceptance.
- Treat Markdown as a convenient initial renderer, not as a privileged production format. Test PDF and other adapters with format-specific evidence semantics and independent acceptance criteria.
- Do not rewrite frozen fixtures, gold, scoring, or historical runs. A reverse-generated successor must have a distinct fixture/version.
- Method: [Reverse-Generated Synthetic Fixtures](docs/research/reverse-generated-synthetic-fixtures.md).

## Testing

- Unit tests: `{ClassName}Test.java`, no Spring context, Mockito for isolation
- Integration tests: Spring context, `integration/` package, black-box via API calls
- Assertions: whole-object comparison (`isEqualTo`, `containsExactly`), not field-by-field
- Test inputs must be shapes production code actually receives. A test that
  builds a synthetic shape the real path never produces passes while the
  production path has a hole (seen with filters, guards, and fixture residue) —
  ask "would this input reach this code in a real request?" in review.
- Test naming: descriptive `method_condition_expected` (e.g. `toolsCall_emptyScopeSet_denied`, `allowlistMatchesExpectedSetExactly`)
- Use `Instant.now(clock)` not `Instant.now()`; `clock` must be a `Clock.fixed(...)` bean
- Static imports for Mockito: `import static org.mockito.Mockito.*`

## Security Invariants

- **No tenant fallback.** Missing/blank tenant → reject. Never default to a tenant. See ADR-016 and the propagation contract.
- **Tenant only from verified context.** Never read an inbound `X-Tenant*` header; never forward one downstream.
- **Fail closed on verification failure** — reject, don't degrade.
- Error responses conform to `docs/api/error-model.md`; `request_id` always present.
- MCP capabilities bypass is `GET /mcp` only; `POST /mcp` is business traffic.

## ADRs

Location: `docs/architecture/decisions/adr-NNN-title.md`

Shape (shared by ADR-014 through ADR-019 — the live precedent):

```
# ADR-NNN: [Decision] — [Outcome]

**Status:** Proposed | Accepted | Superseded | Deprecated
**Basis:** [what motivates the decision]

## Decision
1. [decision]
Consequences:
- **[label]:** [effect]

## Context
[why this decision, what it replaces]
```

- Title carries the decision; `**Status:**` and `**Basis:**` are inline fields (no frontmatter, no Owner)
- `## Decision` with `Consequences:` as flat bullets inside the same section
- `## Context` comes last (after Decision, not before)
- No Alternatives table, no Follow-ups table, no References section
- Proposed → Architecture sign-off → Accepted; dated inline corrections for Accepted ADRs

## Branch Discipline

After `git checkout -b <branch> origin/main`, assert the base before
committing: `git log --oneline origin/main..HEAD` must show nothing. Extra
commits mean the checkout started from the wrong base (a stale ref or a
previous branch's tip) — rebuilding is cheap before the first push, expensive
after (force-push invalidates anyone who pulled, and dragged-in history
surfaces unrelated files in CI diffs).

## Trust bar vs done

A slice is **done** when its acceptance criteria pass. It is **trustworthy**
when someone who was not involved can verify it works, understand what it does
not do, and diagnose it when it breaks.

Before declaring any milestone complete, ask the five questions in
`docs/implementation/vertical-slice/trust-bar.md`. A milestone that passes its
criteria but fails one of the five is done, not trustworthy — say which.

When a test passes, ask: could this pass while the production code is broken?
Four tests in the slice's development passed against shapes production never
produces. That question found all four.

## Status Discipline

- A gate row and the artifact it approves carry the same status. When a row
  closes, flip its artifact in the same PR (`Draft` → `Frozen`, or
  `Draft` → `Approved`). A row reading `Closed` beside an artifact reading
  "subject of that row" is a contradiction, not a nuance — it happened with
  W2 after gate row 5.
- Conversely, a code PR closes code; a docs PR closes rows. Keep the window
  between them short — rows went stale three times (2f, row 3, 4b) because
  the docs flip trailed the merge.

## Review discipline — solo project

This repository is maintained by a single author. GitHub prevents authors from
formally approving their own pull requests. This is a resourcing constraint,
not a defect to route around.

**Resolution:** self-review is accepted as documented risk. Record it in each
PR body so the review record reflects what happened.

For every PR, the author states:

- Whether the change is docs-only, code, or both.
- What was verified (tests run, links checked, diffs read).
- The line: *"Reviewed by author; single-reviewer control accepted as
  resourcing constraint (see CLAUDE.md §Review discipline — solo project)."*

**This does not weaken the substantive review standard.** The controls that
catch defects in a solo project are:

- Named test per fix, failing before and passing after.
- Verify against branch state — never assert a figure, line number, or status
  from memory or a summary.
- Same-window correction for artifacts a consumer reads next; deferred for
  everything else.
- The gap register: every known gap has a trigger, an owner, and a resolution
  criterion.

A second reviewer would add a social control on top of those. Without one, the
four controls above are the control. If the project gains a second maintainer,
revisit this section; the resolution is tied to the one-person constraint, not
to a preference.

**Existing record:** [Platform PR #373](https://github.com/synanton/platform/pull/373)
records this accepted risk for the documentation-alignment follow-up. Future
PRs should reference this section rather than re-describing it.

## Key Paths

| Path | Purpose |
|------|---------|
| `docs/implementation/platform-api-plane/INDEX.md` | M0 gate blockers (single source of truth) |
| `docs/implementation/platform-api-plane/M0-contract-freeze-declaration.md` | M0 freeze criteria and evidence |
| `java/synanton-mcp/MCP-COMPLIANCE.md` | MCP protocol compliance declaration |
| `docs/api/error-model.md` | Canonical RFC 9457 error model |
| `docs/api/rest/openapi-auth.yaml` | Authentication API spec (W4) |
| `docs/architecture/synanton-design-1.32.md` | Platform API design (Appendices A-H) |
