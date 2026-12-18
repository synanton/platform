# Phase 6 — Search/Chat integration evidence

Status: implemented for #886 on main baseline `63fd3c5e`. Narrow scope only; MCP (#887) and ranking/F1 work remain out of scope.

## Contract additions

Public `POST /v1/search` hits add optional `document_id`, `generation_id`, and `promotion_state`:

- `document_id` follows the Phase 4 identity rule: the immutable supporting source-version id.
- `generation_id` is the latest extraction generation linked to the same `object_id` chunk and a live supporting document.
- `promotion_state` is `ACTIVE` when that generation is the source version's authoritative current generation, otherwise `STAGED`; it is null when no extraction generation exists.

The fields are resolved during candidate visibility filtering from existing extraction results and current-generation pointers. Ranking, RRF/rerank, filters, section expansion, pagination, backend selection, and tombstones are unchanged. Null fields are omitted so frozen fixtures and legacy consumers keep their existing shapes.

## Search/Chat ingress and auth

- Packaged `Chat.tsx` posts `{query}` with the session Bearer to canonical `/synquest/v1/search`, consuming `results` (not a synthetic `answer`).
- Vite and deployed nginx proxy `/synquest/` to Synquest while clearing `X-Tenant-ID`.
- Canonical `/v1/search` derives tenant only from verified identity and rejects body/header tenant overrides.
- Legacy `/search`, `/reindex`, and `/index/stats` preserve explicit tenant parameters but require them to match the verified JWT tenant.
- Chat renders additive document/generation/promotion context.

## Evidence

- Frozen fixture preservation and extended context shape: `PublicResponseFixtureTest`.
- Additive fields and auth/ranking preservation: `KnowledgeSearchControllerTest`, `LuceneKnowledgeSearchBackendTest`, `LegacySearchTenantRequiredTest`.
- UI request/response and context rendering: `Chat.test.tsx`.
- Actual packaged-SPA live path: `test/e2e/tests/search-chat.live.spec.ts` (run with `BASE_URL`, `SYNANTON_JWT_SECRET`, and `SEARCH_CHAT_TENANT` against the packaged stack; `npm run test:search-chat-live` in `test/e2e`). It uploads a unique document through `/synflux`, waits for it through `/synquest/v1/search`, then drives the packaged Chat UI and asserts the real `/synquest/v1/search` browser request, JWT header, and rendered document/generation/promotion context.
- Recorded regression result: full Synquest module 201 passed, 0 failed, 3 existing benchmark/profile skips; UI lint/build plus 11 UI tests passed; focused Cassandra extraction-provenance tests 6 passed; full `compileJava` 65 tasks succeeded.

## Deferred boundary

MCP ingress (#887), F1/search-quality experiments, ranking changes, new search backends, and UI search expansion remain out of scope.
