package org.synanton.synquest.api;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.synanton.common.tenant.TenantContext;
import org.synanton.storage.contract.TenantScope;
import org.synanton.synquest.service.KnowledgeSearchBackend;
import org.synanton.synquest.search.EntitySearchDocument;
import org.synanton.synquest.service.SearchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * The public search query path over canonical knowledge (frozen search-model,
 * Gen-A): POST /v1/search with {"query"}; results carry stable canonical
 * references (chunk object_id, source_version_ids) and provenance_ref.
 *
 * <p>Tenant and principal context are never read from the body — they come only
 * from the verified identity context (TenantContextFilter). Gen-A returns a
 * single server-bounded page and emits no next_page_token. Backend types and
 * topology do not leak: results carry only the frozen fields plus the additive
 * source-version references.
 */
@RestController
public class KnowledgeSearchController {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeSearchController.class);
    private static final int DEFAULT_PAGE_LIMIT = 20;

    private final KnowledgeSearchBackend backend;
    private final SearchService searchService;

    public KnowledgeSearchController(KnowledgeSearchBackend backend, SearchService searchService) {
        this.backend = backend;
        this.searchService = searchService;
    }

    @PostMapping("/v1/search")
    public ResponseEntity<?> search(
            @RequestBody SearchQueryRequest request,
            @RequestHeader(name = "X-Tenant-ID", required = false) String tenantHeader) {
        if (tenantHeader != null && !tenantHeader.isBlank()) {
            return tenantError("TENANT_HEADER_NOT_SUPPORTED",
                    "X-Tenant-ID is not supported; the tenant comes from the verified identity context");
        }
        if (request.hasTenant()) {
            return tenantError("TENANT_IN_REQUEST_BODY",
                    "tenant_id is not accepted in the request body; the tenant comes from the verified identity context");
        }
        TenantScope tenant = verifiedScope();
        if (!backend.hasCanonicalData(tenant.tenantId())) {
            // Unknown/absent tenant: permanent, not a retry signal.
            return ResponseEntity.notFound().build();
        }
        if (!backend.isReady(tenant.tenantId())) {
            // Known tenant with canonical data, projection still building.
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .header(HttpHeaders.RETRY_AFTER, "5")
                    .build();
        }
        try {
            List<SearchHitResource> results = backend
                    .candidates(tenant.tenantId(), request.query(), DEFAULT_PAGE_LIMIT)
                    .stream()
                    .map(candidate -> new SearchHitResource(
                            candidate.objectId(),
                            candidate.score(),
                            candidate.title(),
                            candidate.snippet(),
                            candidate.provenanceRef(),
                            List.copyOf(candidate.sourceVersionIds()),
                            candidate.pageStart(),
                            candidate.pageEnd(),
                            candidate.section(),
                            candidate.sectionPath(),
                            candidate.documentId(),
                            candidate.generationId(),
                            candidate.promotionState()))
                    .toList();
            return ResponseEntity.ok(new SearchPage(results, new SearchPageMetadata(
                    backend.strategy(), searchService.stats(tenant.tenantId()).indexGeneration())));
        } catch (IllegalStateException notReady) {
            log.warn("Search projection not ready for tenant '{}'", tenant.tenantId());
            return ResponseEntity.status(503).build();
        } catch (Exception failure) {
            log.error("Search failed for tenant '{}'", tenant.tenantId(), failure);
            return ResponseEntity.internalServerError().build();
        }
    }

    /**
     * Rebuilds the verified tenant's projection from canonical knowledge.
     * Idempotent: re-projecting the same canonical state yields the same
     * projection (duplicate and out-of-order projection triggers converge).
     */
    @PostMapping("/v1/search-projection/rebuild")
    public ResponseEntity<ProjectionRebuildResult> rebuild() {
        TenantScope tenant = verifiedScope();
        try {
            int chunkCount = backend.project(tenant.tenantId());
            return ResponseEntity.ok(new ProjectionRebuildResult(
                    "done", tenant.tenantId(), chunkCount, backend.strategy()));
        } catch (Exception failure) {
            log.error("Projection rebuild failed for tenant '{}'", tenant.tenantId(), failure);
            return ResponseEntity.internalServerError().build();
        }
    }

    /**
     * Manual/automated canonical-entity projection (RAKG PR #4b.1). The payload
     * carries only entity documents; the verified tenant is authoritative and
     * Neo4j remains the source of truth (the resolver re-checks it).
     */
    @PostMapping("/v1/search-projection/entities")
    public ResponseEntity<EntityProjectionResult> projectEntities(
            @RequestBody EntityProjectionRequest request) {
        TenantScope tenant = verifiedScope();
        try {
            int count = searchService.upsertEntities(tenant.tenantId(), request.entities());
            return ResponseEntity.ok(new EntityProjectionResult("done", tenant.tenantId(), count));
        } catch (IOException failure) {
            log.error("Entity projection failed for tenant '{}'", tenant.tenantId(), failure);
            return ResponseEntity.internalServerError().build();
        }
    }

    public record EntityProjectionRequest(List<EntitySearchDocument> entities) {}

    public record EntityProjectionResult(String status, String tenant, int entities) {}

    /** Projection observability: readiness and the last build's chunk count. */
    @GetMapping("/v1/search-projection")
    public ResponseEntity<ProjectionStats> projection() {
        TenantScope tenant = verifiedScope();
        try {
            var stats = searchService.stats(tenant.tenantId());
            return ResponseEntity.ok(new ProjectionStats(
                    backend.isReady(tenant.tenantId()), tenant.tenantId(), stats.docCount(), backend.strategy()));
        } catch (IOException failure) {
            log.error("Projection stats failed for tenant '{}'", tenant.tenantId(), failure);
            return ResponseEntity.internalServerError().build();
        }
    }

    private static ResponseEntity<ProblemDetail> tenantError(String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, detail);
        problem.setProperty("code", code);
        return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    private static TenantScope verifiedScope() {
        TenantContext context = TenantContext.get();
        if (context == null) {
            throw new IllegalStateException("Verified tenant context is required");
        }
        return TenantScope.of(context.requireTenantId());
    }

    public record ProjectionStats(
            @JsonProperty("ready") boolean ready,
            @JsonProperty("tenant_id") String tenantId,
            @JsonProperty("chunk_count") int chunkCount,
            @JsonProperty("strategy") String strategy) {}

    public record ProjectionRebuildResult(
            @JsonProperty("status") String status,
            @JsonProperty("tenant_id") String tenantId,
            @JsonProperty("chunk_count") int chunkCount,
            @JsonProperty("strategy") String strategy) {}

    public record SearchPageMetadata(
            @JsonProperty("strategy") String strategy,
            @JsonProperty("configuration_generation") long configurationGeneration) {}

    public record SearchHitResource(
            @JsonProperty("object_id") String objectId,
            double score,
            @JsonProperty("title") String title,
            @JsonProperty("snippet") String snippet,
            @JsonProperty("provenance_ref") String provenanceRef,
            @JsonProperty("source_version_ids") List<UUID> sourceVersionIds,
            @JsonProperty("page_start") Integer pageStart,
            @JsonProperty("page_end") Integer pageEnd,
            @JsonProperty("section") String section,
            @JsonProperty("section_path") List<String> sectionPath,
            @JsonProperty("document_id")
            @JsonInclude(JsonInclude.Include.NON_NULL) UUID documentId,
            @JsonProperty("generation_id")
            @JsonInclude(JsonInclude.Include.NON_NULL) UUID generationId,
            @JsonProperty("promotion_state")
            @JsonInclude(JsonInclude.Include.NON_NULL) String promotionState) {
        public SearchHitResource(
                String objectId, double score, String title, String snippet, String provenanceRef,
                List<UUID> sourceVersionIds, Integer pageStart, Integer pageEnd,
                String section, List<String> sectionPath) {
            this(objectId, score, title, snippet, provenanceRef, sourceVersionIds,
                    pageStart, pageEnd, section, sectionPath, null, null, null);
        }
    }

    public record SearchPage(
            @JsonProperty("results") List<SearchHitResource> results,
            @JsonProperty("metadata") SearchPageMetadata metadata) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SearchQueryRequest(
            @JsonProperty("query") String query,
            @JsonProperty("tenant_id") String tenantId,
            @JsonProperty("tenant") String tenant) {
        public SearchQueryRequest {
            if (query == null || query.isBlank()) {
                throw new IllegalArgumentException("query is required");
            }
        }

        boolean hasTenant() {
            return (tenantId != null && !tenantId.isBlank())
                    || (tenant != null && !tenant.isBlank());
        }
    }
}
